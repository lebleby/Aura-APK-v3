package com.example.player

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Uyku zamanlayıcısı UI durumunu temsil eder.
 */
data class SleepTimerUiState(
    val isActive: Boolean = false,
    val remainingSeconds: Long = 0L,
    val selectedMinutes: Int = 0
)

/**
 * Uyku zamanlayıcısı geri sayım metinlerini biçimlendiren saf yardımcı nesne.
 */
object AuraSleepTimerFormatter {
    /**
     * Kalan saniyeyi "29:59" veya 1+ saat varsa "1:59:59" biçiminde döndürür.
     */
    fun formatCountdown(remainingSeconds: Long): String {
        val safe = remainingSeconds.coerceAtLeast(0L)
        if (safe <= 0L) return "00:00"
        val hrs = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}

/**
 * Ekran kilitliyken dahi AlarmManager (ELAPSED_REALTIME_WAKEUP) ile uyku zamanlayıcısını
 * tetikleyen alıcı (BroadcastReceiver).
 */
class SleepTimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == AuraSleepTimerManager.ACTION_SLEEP_TIMER_EXPIRED) {
            Log.i("SleepTimerAlarmReceiver", "Uyku zamanlayıcısı alarmı tetiklendi (ekran kilitli/arka plan uyumlu).")
            AuraSleepTimerManager.finishTimer(context.applicationContext)
        }
    }
}

/**
 * Uyku zamanlayıcısını AlarmManager + SystemClock.elapsedRealtime() ile yöneten merkezi yönetici.
 * Ekran kapalıyken/kilitliyken dahi doğru zamanda oynatmayı duraklatır ve bildirimi kapatır.
 */
object AuraSleepTimerManager {
    private const val TAG = "AuraSleepTimerManager"
    const val ACTION_SLEEP_TIMER_EXPIRED = "com.example.player.ACTION_SLEEP_TIMER_EXPIRED"
    private const val ALARM_REQUEST_CODE = 4401

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(SleepTimerUiState())
    val state: StateFlow<SleepTimerUiState> = _state.asStateFlow()

    private val _timerFinishedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val timerFinishedEvents: SharedFlow<Unit> = _timerFinishedEvents.asSharedFlow()

    @Volatile
    private var targetElapsedRealtimeMs: Long = 0L

    private var tickerJob: Job? = null

    /**
     * Belirtilen dakika süresi için uyku zamanlayıcısını başlatır (15, 30, 60, 120 dk).
     */
    fun startTimer(context: Context, minutes: Int) {
        if (minutes <= 0) {
            cancelTimer(context)
            return
        }
        val appCtx = context.applicationContext
        tickerJob?.cancel()
        cancelAlarm(appCtx)

        val durationMs = minutes * 60_000L
        val targetMs = SystemClock.elapsedRealtime() + durationMs
        targetElapsedRealtimeMs = targetMs

        scheduleAlarm(appCtx, targetMs)

        _state.value = SleepTimerUiState(
            isActive = true,
            remainingSeconds = minutes * 60L,
            selectedMinutes = minutes
        )

        tickerJob = scope.launch {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val remainingMs = targetElapsedRealtimeMs - now
                if (remainingMs <= 0L || targetElapsedRealtimeMs <= 0L) {
                    finishTimer(appCtx)
                    break
                }
                val remainingSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
                if (_state.value.remainingSeconds != remainingSec || !_state.value.isActive) {
                    _state.value = _state.value.copy(
                        isActive = true,
                        remainingSeconds = remainingSec
                    )
                }
                delay(500L)
            }
        }
        Log.i(TAG, "Uyku zamanlayıcısı başlatıldı: $minutes dakika")
    }

    /**
     * Aktif uyku zamanlayıcısını iptal eder ve sayacı sıfırlar.
     */
    fun cancelTimer(context: Context) {
        val appCtx = context.applicationContext
        synchronized(this) {
            targetElapsedRealtimeMs = 0L
        }
        tickerJob?.cancel()
        tickerJob = null
        cancelAlarm(appCtx)
        _state.value = SleepTimerUiState()
        Log.i(TAG, "Uyku zamanlayıcısı kapatıldı.")
    }

    /**
     * Süre dolduğunda oynatmayı duraklatır, medya bildirimini kapatır ve ViewModel'e olay bildirir.
     */
    fun finishTimer(context: Context) {
        val appCtx = context.applicationContext
        val shouldTrigger = synchronized(this) {
            if (targetElapsedRealtimeMs <= 0L) {
                false
            } else {
                targetElapsedRealtimeMs = 0L
                true
            }
        }
        if (!shouldTrigger) return

        tickerJob?.cancel()
        tickerJob = null
        cancelAlarm(appCtx)
        _state.value = SleepTimerUiState()

        mainHandler.post {
            AuraPlaybackBridge.pauseAndDismissNotification(appCtx)
            _timerFinishedEvents.tryEmit(Unit)
            Log.i(TAG, "Uyku zamanlayıcısı bitti: oynatma duraklatıldı ve bildirim kapatıldı.")
        }
    }

    private fun scheduleAlarm(context: Context, triggerAtElapsedMs: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent(context)
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsedMs,
                pendingIntent
            )
        }.onFailure { err ->
            Log.w(TAG, "AlarmManager zamanlama hatası: ${err.message}")
        }
    }

    private fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            alarmManager.cancel(buildAlarmPendingIntent(context))
        }
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, SleepTimerAlarmReceiver::class.java).apply {
            action = ACTION_SLEEP_TIMER_EXPIRED
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
