package com.example.player

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Arka plan ses oynatımı, bildirim medya kontrolleri, kilit ekranı metadata/sarma ve kulaklık çoklu tıklama
 * desteğini yöneten Media3 MediaSessionService servisi.
 */
@OptIn(UnstableApi::class)
class AuraPlaybackService : MediaSessionService() {

    companion object {
        private const val TAG = "AuraPlaybackService"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var fallbackPlayer: ExoPlayer? = null

    @Volatile
    private var suppressNotificationOnSleepPause: Boolean = false

    private val headphoneDetector = HeadphoneClickDetector(
        scope = serviceScope,
        onSingleClick = {
            if (!AuraPlaybackBridge.togglePlayPause()) {
                mediaSession?.player?.let { p ->
                    if (p.isPlaying) p.pause() else p.play()
                }
            }
        },
        onDoubleClick = {
            if (!AuraPlaybackBridge.skipNext()) {
                mediaSession?.player?.seekToNextMediaItem()
            }
        },
        onTripleClick = {
            if (!AuraPlaybackBridge.skipPrevious()) {
                mediaSession?.player?.seekToPreviousMediaItem()
            }
        }
    )

    /**
     * Bildirim ve MediaSession oluşturur; varsayılan MediaNotificationProvider ile kilit ekranı ve bildirim kontrollerini etkinleştirir.
     */
    override fun onCreate() {
        super.onCreate()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(com.example.R.drawable.ic_stat_notification)
            }
        )

        val initialTarget = AuraPlaybackBridge.controller?.currentActivePlayer()
            ?: ExoPlayer.Builder(this)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true
                )
                .build()
                .also { fallbackPlayer = it }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            1001,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, wrapPlayer(initialTarget))
            .setSessionActivity(sessionActivity)
            .setCallback(object : MediaSession.Callback {
                /**
                 * Kulaklık ve kablolu/Bluetooth medya düğmesi olaylarını (1x oynat/duraklat, 2x ileri, 3x geri) işler.
                 */
                override fun onMediaButtonEvent(
                    session: MediaSession,
                    controllerInfo: MediaSession.ControllerInfo,
                    intent: Intent
                ): Boolean {
                    if (intent.action == Intent.ACTION_MEDIA_BUTTON) {
                        val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        }
                        if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                            when (keyEvent.keyCode) {
                                KeyEvent.KEYCODE_HEADSETHOOK,
                                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                    Log.d(TAG, "Kulaklık çoklu tıklama olayı alındı: keyCode=${keyEvent.keyCode}")
                                    headphoneDetector.registerClick()
                                    return true
                                }
                                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                    AuraPlaybackBridge.skipNext()
                                    return true
                                }
                                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                    AuraPlaybackBridge.skipPrevious()
                                    return true
                                }
                            }
                        }
                    }
                    return super.onMediaButtonEvent(session, controllerInfo, intent)
                }
            })
            .build()

        AuraPlaybackBridge.attachService(this)
    }

    /**
     * Aktif oynatıcıyı (önizleme vs kütüphane) MediaSession üzerinde günceller.
     */
    fun syncActivePlayer(player: Player) {
        val session = mediaSession ?: return
        val wrapped = wrapPlayer(player)
        if (session.player !== wrapped) {
            runCatching { session.setPlayer(wrapped) }
                .onFailure { err -> Log.w(TAG, "MediaSession setPlayer hatası: ${err.message}") }
        }
    }

    /**
     * Uyku zamanlayıcısı bittiğinde oynatmayı duraklatır ve kilit ekranı/bildirim tepsisi medya bildirimini kaldırır.
     */
    fun pauseAndDismissNotification() {
        suppressNotificationOnSleepPause = true
        mediaSession?.player?.let { player ->
            runCatching {
                player.playWhenReady = false
                player.pause()
            }
        }
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
            nm?.activeNotifications
                ?.filter { it.notification.channelId == DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID }
                ?.forEach { nm.cancel(it.id) }
        }
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (session.player.isPlaying) {
            suppressNotificationOnSleepPause = false
        }
        if (suppressNotificationOnSleepPause && !session.player.isPlaying) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            return
        }
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    /**
     * İleri/geri atlama komutlarını kuyruk mantığıyla uyumlu çalışan ForwardingPlayer ile sarar.
     */
    private fun wrapPlayer(delegate: Player): Player {
        return object : ForwardingPlayer(delegate) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .addAll(
                        Player.COMMAND_PLAY_PAUSE,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    )
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun seekToNext() {
                if (!AuraPlaybackBridge.skipNext()) super.seekToNext()
            }

            override fun seekToNextMediaItem() {
                if (!AuraPlaybackBridge.skipNext()) super.seekToNextMediaItem()
            }

            override fun seekToPrevious() {
                if (!AuraPlaybackBridge.skipPrevious()) super.seekToPrevious()
            }

            override fun seekToPreviousMediaItem() {
                if (!AuraPlaybackBridge.skipPrevious()) super.seekToPreviousMediaItem()
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        headphoneDetector.reset()
        AuraPlaybackBridge.detachService(this)
        mediaSession?.run {
            release()
            mediaSession = null
        }
        fallbackPlayer?.release()
        fallbackPlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
