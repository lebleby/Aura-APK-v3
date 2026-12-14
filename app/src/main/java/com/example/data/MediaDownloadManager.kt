package com.example.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MP3 ve MP4 indirmelerini (aynı anda en fazla 3 eşzamanlı görev), LAME dönüşümünü,
 * RMS kontrolünü ve görev bazlı bildirimleri yöneten sınıf.
 */
class MediaDownloadManager(
    private val context: Context,
    private val youTubeRepository: YouTubeRepository,
    private val libraryRepository: LibraryRepository
) {
    companion object {
        private const val TAG = "MediaDownloadManager"
        private const val CHANNEL_PROGRESS_ID = "aura_downloads_progress"
        private const val CHANNEL_COMPLETE_ID = "aura_downloads_complete"
        private const val NOTIFICATION_ID_BASE = 1001
        private const val MAX_CONCURRENT_DOWNLOADS = 3
        private const val SILENT_RMS_THRESHOLD = 0.0005
        private const val CONVERSION_SLOW_HINT_DELAY_MS = 5000L
        const val ACTION_CANCEL_DOWNLOAD = "com.example.data.ACTION_CANCEL_DOWNLOAD"
        const val EXTRA_TASK_ID = "extra_task_id"

        @Volatile
        private var activeInstance: MediaDownloadManager? = null

        private val _globalCancelledEvents = MutableSharedFlow<String?>(extraBufferCapacity = 8)
        val globalCancelledEvents: SharedFlow<String?> = _globalCancelledEvents.asSharedFlow()

        /**
         * 128 kbps için "Hızlı" etiketli rozet, diğer bit hızları için standart kalite rozeti üretir.
         */
        fun formatQualityBadge(context: Context, quality: Mp3Quality): String {
            return if (quality == Mp3Quality.Q128) {
                context.getString(R.string.smart_mp3_quality_fast_badge)
            } else {
                context.getString(R.string.smart_mp3_quality_badge, quality.kbps)
            }
        }

        /**
         * Mevcut dönüşüm hızına göre kalan tahmini süreyi (saniye cinsinden) hesaplar.
         * İlk %3 veya ilk 500 ms tamamlanmadan gürültülü tahmin üretmemek için null döner.
         */
        internal fun estimateRemainingSeconds(elapsedMs: Long, progressPercent: Int): Int? {
            if (progressPercent < 3 || progressPercent >= 100 || elapsedMs < 500L) return null
            val estimatedTotalMs = (elapsedMs.toDouble() * 100.0) / progressPercent.toDouble()
            val remainingMs = (estimatedTotalMs - elapsedMs.toDouble()).coerceAtLeast(0.0)
            return kotlin.math.ceil(remainingMs / 1000.0).toInt().coerceAtLeast(1)
        }

        /**
         * Kalan süreyi kullanıcı dostu biçimde ("~15 saniye kaldı" vb.) yerelleştirir.
         */
        fun formatRemainingTime(context: Context, remainingSeconds: Int?): String? {
            if (remainingSeconds == null || remainingSeconds <= 0) return null
            return if (remainingSeconds < 60) {
                context.getString(R.string.download_converting_eta_seconds, remainingSeconds)
            } else {
                val mins = remainingSeconds / 60
                val secs = remainingSeconds % 60
                if (secs == 0) {
                    context.getString(R.string.download_converting_eta_minutes, mins)
                } else {
                    context.getString(R.string.download_converting_eta_minutes_seconds, mins, secs)
                }
            }
        }

        /**
         * Bildirimdeki İptal düğmesine basıldığında ilgili görevi (veya tümünü) durdurur ve ViewModel'e haber verir.
         */
        fun requestGlobalCancel(context: Context, taskId: String? = null) {
            val instance = activeInstance
            if (taskId != null && instance != null) {
                instance.cancelDownload(taskId)
            } else {
                instance?.cancelActiveDownload()
                runCatching {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(NOTIFICATION_ID_BASE)
                }
            }
            _globalCancelledEvents.tryEmit(taskId)
        }
    }

    private class TaskExecutionContext(
        val taskId: String,
        val notificationId: Int,
        val cancelRequested: AtomicBoolean = AtomicBoolean(false),
        val activeCalls: MutableSet<Call> = ConcurrentHashMap.newKeySet()
    ) {
        fun checkCancelled() {
            if (cancelRequested.get()) {
                throw CancellationException("Download cancelled by user")
            }
        }
    }

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val downloadSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val taskContexts = ConcurrentHashMap<String, TaskExecutionContext>()
    private val tasksLock = Any()

    private val _activeDownloads = MutableStateFlow<List<DownloadTaskItem>>(emptyList())
    val activeDownloads: StateFlow<List<DownloadTaskItem>> = _activeDownloads.asStateFlow()

    private val _downloadState = MutableStateFlow<DownloadProgressState>(DownloadProgressState.Idle)
    val downloadState: StateFlow<DownloadProgressState> = _downloadState.asStateFlow()

    init {
        activeInstance = this
        createNotificationChannels()
    }

    /**
     * Belirtilen video ve biçim etiketi halihazırda aktif indirme/dönüştürme aşamasındaysa true döner.
     */
    fun isTrackDownloading(videoWatchUrl: String, mediaLabel: String): Boolean {
        return _activeDownloads.value.any { item ->
            item.track.videoWatchUrl == videoWatchUrl &&
                item.mediaLabel == mediaLabel &&
                (item.state is DownloadProgressState.Preparing ||
                    item.state is DownloadProgressState.Downloading ||
                    item.state is DownloadProgressState.Converting)
        }
    }

    private fun notificationIdForTask(taskId: String): Int {
        return NOTIFICATION_ID_BASE + ((taskId.hashCode() and 0x7FFF) % 5000) + 1
    }

    private fun upsertTask(task: DownloadTaskItem) {
        synchronized(tasksLock) {
            val current = _activeDownloads.value.toMutableList()
            val idx = current.indexOfFirst { it.taskId == task.taskId }
            if (idx >= 0) {
                current[idx] = task
            } else {
                current.add(task)
            }
            _activeDownloads.value = current
            _downloadState.value = task.state
        }
    }

    private fun updateTaskState(taskId: String, state: DownloadProgressState) {
        synchronized(tasksLock) {
            val current = _activeDownloads.value.toMutableList()
            val idx = current.indexOfFirst { it.taskId == taskId }
            if (idx >= 0) {
                current[idx] = current[idx].copy(state = state)
                _activeDownloads.value = current
            }
            _downloadState.value = state
        }
    }

    fun removeTask(taskId: String) {
        synchronized(tasksLock) {
            val updated = _activeDownloads.value.filterNot { it.taskId == taskId }
            _activeDownloads.value = updated
            _downloadState.value = updated.lastOrNull()?.state ?: DownloadProgressState.Idle
        }
        taskContexts.remove(taskId)?.let { ctx ->
            cancelNotification(ctx.notificationId)
        }
    }

    /**
     * Android 8+ için indirme bildirim kanallarını oluşturur.
     * İlerleme kanalı IMPORTANCE_LOW, Tamamlama kanalı IMPORTANCE_DEFAULT olarak ayarlanır.
     * Her iki kanal da kilit ekranında (VISIBILITY_PUBLIC) görünür.
     */
    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                context.getString(R.string.notification_channel_progress_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }

            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE_ID,
                context.getString(R.string.notification_channel_complete_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
            }

            notificationManager.createNotificationChannels(listOf(progressChannel, completeChannel))
        }
    }

    /**
     * Seçilen kalitede MP3 indirir, LAME ile dönüştürür, RMS denetler ve Music/Aura klasörüne kaydeder.
     * Aynı anda en fazla 3 indirme eşzamanlı çalışır; fazlası sırada bekler.
     */
    suspend fun downloadAudioAsMp3(
        track: YouTubeTrackResult,
        quality: Mp3Quality,
        fastDownload: Boolean = true,
        reuseStreamUrl: String? = null,
        serverMode: DownloadServerMode = DownloadServerMode.AUTO,
        taskId: String = "mp3_${track.videoWatchUrl.hashCode()}_${quality.kbps}_${UUID.randomUUID().toString().take(8)}"
    ): DownloadProgressState = withContext(Dispatchers.IO) {
        activeInstance = this@MediaDownloadManager
        val ctx = TaskExecutionContext(
            taskId = taskId,
            notificationId = notificationIdForTask(taskId)
        )
        taskContexts[taskId] = ctx

        val safeTitle = sanitizeFileName(track.title)
        val initialQualityNote = formatQualityBadge(context, quality)
        val pipedStatusText = context.getString(R.string.download_piped_fallback_status)
        val queuedText = context.getString(R.string.downloads_queued_waiting)
        var activeServerStatus: String? = if (serverMode == DownloadServerMode.PROXY_FALLBACK) {
            pipedStatusText
        } else if (downloadSemaphore.availablePermits == 0) {
            queuedText
        } else {
            null
        }

        val initialState = DownloadProgressState.Preparing(
            title = track.title,
            qualityNote = initialQualityNote,
            serverStatusText = activeServerStatus
        )
        upsertTask(
            DownloadTaskItem(
                taskId = taskId,
                track = track,
                mediaLabel = initialQualityNote,
                state = initialState,
                isAudio = true,
                mp3Quality = quality
            )
        )

        val tempDir = File(context.cacheDir, "aura_dl_tmp").apply { mkdirs() }
        var tempSourceFile: File? = null
        var tempMp3File: File? = null

        try {
            downloadSemaphore.withPermit {
                ctx.checkCancelled()
                activeServerStatus = if (serverMode == DownloadServerMode.PROXY_FALLBACK) pipedStatusText else null
                updateTaskState(
                    taskId,
                    DownloadProgressState.Preparing(
                        title = track.title,
                        qualityNote = initialQualityNote,
                        serverStatusText = activeServerStatus
                    )
                )
                showProgressNotification(
                    ctx = ctx,
                    title = track.title,
                    progress = 0,
                    indeterminate = true,
                    statusText = activeServerStatus ?: context.getString(R.string.download_starting)
                )

                val notifyPipedFallback: (String) -> Unit = {
                    activeServerStatus = pipedStatusText
                    updateTaskState(
                        taskId,
                        DownloadProgressState.Preparing(
                            title = track.title,
                            qualityNote = initialQualityNote,
                            serverStatusText = pipedStatusText
                        )
                    )
                    showProgressNotification(
                        ctx = ctx,
                        title = track.title,
                        progress = 0,
                        indeterminate = true,
                        statusText = pipedStatusText
                    )
                }

                var directStream = if (serverMode != DownloadServerMode.PROXY_FALLBACK && !reuseStreamUrl.isNullOrBlank()) {
                    Log.i(TAG, "Önizleme ses akışı indirme için yeniden kullanılıyor: ${reuseStreamUrl.take(100)}")
                    val stream = DirectAudioStream(
                        url = reuseStreamUrl,
                        averageBitrateKbps = quality.kbps,
                        fileExtension = "m4a",
                        mimeType = "audio/mp4"
                    )
                    YouTubeRepository.cacheAudioStream(track.videoWatchUrl, stream)
                    stream
                } else {
                    youTubeRepository.extractDirectAudioStream(
                        videoWatchUrl = track.videoWatchUrl,
                        targetBitrateKbps = quality.kbps,
                        fastMode = fastDownload,
                        serverMode = serverMode,
                        onProxyFallback = notifyPipedFallback
                    )
                }
                if (directStream.isProxyStream) {
                    activeServerStatus = pipedStatusText
                }
                ctx.checkCancelled()

                val sourceKbps = directStream.averageBitrateKbps
                val smartInitialQuality = if (sourceKbps > 0 && sourceKbps < quality.kbps) {
                    Mp3Quality.entries.filter { it.kbps <= quality.kbps }
                        .sortedByDescending { it.kbps }
                        .firstOrNull { it.kbps <= sourceKbps || it == Mp3Quality.Q128 }
                        ?: quality
                } else {
                    quality
                }
                var activeQualityNote = if (smartInitialQuality != quality) {
                    context.getString(R.string.smart_mp3_auto_adjusted, smartInitialQuality.kbps)
                } else {
                    initialQualityNote
                }

                val uniqueSuffix = "${System.currentTimeMillis()}_${ctx.notificationId}"
                tempSourceFile = File(tempDir, "${safeTitle}_$uniqueSuffix.${directStream.fileExtension}")
                val progressCallback: (Int, String) -> Unit = { percent, speedText ->
                    updateTaskState(
                        taskId,
                        DownloadProgressState.Downloading(
                            title = track.title,
                            progressPercent = percent,
                            speedText = speedText,
                            qualityNote = activeQualityNote,
                            serverStatusText = activeServerStatus
                        )
                    )
                    val statusText = if (speedText.isNotBlank()) {
                        context.getString(R.string.download_song_downloading) + " (%$percent · $speedText)"
                    } else {
                        context.getString(R.string.download_song_downloading) + " (%$percent)"
                    }
                    showProgressNotification(
                        ctx = ctx,
                        title = track.title,
                        progress = percent,
                        indeterminate = false,
                        statusText = statusText
                    )
                }

                try {
                    downloadUrlToFile(ctx, directStream.url, tempSourceFile!!, progressCallback)
                } catch (dlError: Exception) {
                    ctx.checkCancelled()
                    val msg = dlError.message.orEmpty()
                    val isBlocked = msg.contains("403") || msg.contains("Forbidden", ignoreCase = true)
                    if (isBlocked && serverMode == DownloadServerMode.AUTO) {
                        Log.w(TAG, "Doğrudan akış indirmede 403 verdi; Piped/Invidious ile yeniden deneniyor...")
                        YouTubeRepository.invalidateCachedStreams(track.videoWatchUrl)
                        runCatching { tempSourceFile?.delete() }
                        activeServerStatus = pipedStatusText
                        updateTaskState(
                            taskId,
                            DownloadProgressState.Preparing(
                                title = track.title,
                                qualityNote = activeQualityNote,
                                serverStatusText = pipedStatusText
                            )
                        )
                        showProgressNotification(
                            ctx = ctx,
                            title = track.title,
                            progress = 0,
                            indeterminate = true,
                            statusText = pipedStatusText
                        )
                        directStream = youTubeRepository.extractDirectAudioStream(
                            videoWatchUrl = track.videoWatchUrl,
                            targetBitrateKbps = quality.kbps,
                            fastMode = false,
                            serverMode = DownloadServerMode.PROXY_FALLBACK,
                            onProxyFallback = notifyPipedFallback
                        )
                        tempSourceFile = File(tempDir, "${safeTitle}_${System.currentTimeMillis()}_${ctx.notificationId}.${directStream.fileExtension}")
                        downloadUrlToFile(ctx, directStream.url, tempSourceFile!!, progressCallback)
                    } else {
                        throw dlError
                    }
                }

                val candidateQualities = buildList {
                    add(smartInitialQuality)
                    Mp3Quality.entries
                        .filter { it.kbps < smartInitialQuality.kbps }
                        .sortedByDescending { it.kbps }
                        .forEach { add(it) }
                }.distinct()

                var resolvedQuality = smartInitialQuality
                var mp3SizeValid = false
                var rmsAmplitude = 0.0
                tempMp3File = File(tempDir, "${safeTitle}_$uniqueSuffix.mp3")

                for (candidateQuality in candidateQualities) {
                    ctx.checkCancelled()
                    activeQualityNote = if (candidateQuality != quality) {
                        context.getString(R.string.smart_mp3_auto_adjusted, candidateQuality.kbps)
                    } else {
                        formatQualityBadge(context, candidateQuality)
                    }
                    val convertStartMs = System.currentTimeMillis()
                    var slowHintShown = false
                    var lastNotifiedPercent = -1
                    var lastNotifyTimeMs = 0L
                    updateTaskState(
                        taskId,
                        DownloadProgressState.Converting(
                            title = track.title,
                            bitrateKbps = candidateQuality.kbps,
                            qualityNote = activeQualityNote,
                            progressPercent = 0,
                            showSlowHint = false,
                            estimatedRemainingText = null
                        )
                    )
                    showConversionNotification(
                        ctx = ctx,
                        title = track.title,
                        progress = 0,
                        estimatedRemainingText = null
                    )

                    runCatching { tempMp3File!!.delete() }
                    val lameSuccess = coroutineScope {
                        val slowHintWatcher = launch(Dispatchers.Default) {
                            delay(CONVERSION_SLOW_HINT_DELAY_MS)
                            if (isActive && !ctx.cancelRequested.get()) {
                                slowHintShown = true
                                val existing = _activeDownloads.value.firstOrNull { it.taskId == taskId }?.state
                                if (existing is DownloadProgressState.Converting) {
                                    updateTaskState(taskId, existing.copy(showSlowHint = true))
                                }
                            }
                        }
                        try {
                            LameMp3Encoder.convertToMp3Async(
                                inputFile = tempSourceFile!!,
                                outputMp3File = tempMp3File!!,
                                targetBitrateKbps = candidateQuality.kbps,
                                isCancelled = { ctx.cancelRequested.get() || !isActive },
                                onProgress = { percent ->
                                    if (ctx.cancelRequested.get()) return@convertToMp3Async
                                    val nowMs = System.currentTimeMillis()
                                    val elapsed = nowMs - convertStartMs
                                    if (elapsed >= CONVERSION_SLOW_HINT_DELAY_MS) {
                                        slowHintShown = true
                                    }
                                    val etaSeconds = estimateRemainingSeconds(elapsed, percent)
                                    val etaText = formatRemainingTime(context, etaSeconds)
                                    updateTaskState(
                                        taskId,
                                        DownloadProgressState.Converting(
                                            title = track.title,
                                            bitrateKbps = candidateQuality.kbps,
                                            qualityNote = activeQualityNote,
                                            progressPercent = percent,
                                            showSlowHint = slowHintShown,
                                            estimatedRemainingText = etaText
                                        )
                                    )
                                    if (percent == 100 ||
                                        percent - lastNotifiedPercent >= 5 ||
                                        nowMs - lastNotifyTimeMs >= 800L
                                    ) {
                                        lastNotifiedPercent = percent
                                        lastNotifyTimeMs = nowMs
                                        showConversionNotification(
                                            ctx = ctx,
                                            title = track.title,
                                            progress = percent,
                                            estimatedRemainingText = etaText
                                        )
                                    }
                                }
                            )
                        } finally {
                            slowHintWatcher.cancel()
                        }
                    }
                    ctx.checkCancelled()
                    val sizeOk = lameSuccess && tempMp3File!!.exists() && tempMp3File!!.length() > 0L
                    val rms = if (sizeOk) {
                        AudioRmsAnalyzer.calculateFirst5SecondsRms(
                            context = context,
                            filePath = tempMp3File!!.absolutePath
                        )
                    } else {
                        0.0
                    }
                    if (sizeOk && rms >= SILENT_RMS_THRESHOLD) {
                        resolvedQuality = candidateQuality
                        mp3SizeValid = true
                        rmsAmplitude = rms
                        break
                    }
                }

                val finalFile: File
                val finalName: String
                val finalMime: String
                val finalRms: Double
                var warningMsg: String? = null

                if (mp3SizeValid && rmsAmplitude >= SILENT_RMS_THRESHOLD) {
                    finalFile = tempMp3File!!
                    finalName = "$safeTitle.mp3"
                    finalMime = "audio/mpeg"
                    finalRms = rmsAmplitude
                    activeQualityNote = if (resolvedQuality != quality) {
                        context.getString(R.string.smart_mp3_auto_adjusted, resolvedQuality.kbps)
                    } else {
                        formatQualityBadge(context, resolvedQuality)
                    }
                } else {
                    Log.e(TAG, "MP3 appears silent — LAME may have failed")
                    warningMsg = context.getString(R.string.lame_failed_fallback)
                    finalFile = tempSourceFile!!
                    finalName = "$safeTitle.${directStream.fileExtension}"
                    finalMime = directStream.mimeType
                    finalRms = AudioRmsAnalyzer.calculateFirst5SecondsRms(
                        context = context,
                        filePath = tempSourceFile!!.absolutePath
                    )
                }

                val savedPath = persistAudioToMusicAura(finalFile, finalName, finalMime)
                val baseName = File(savedPath ?: finalName).nameWithoutExtension
                downloadAlbumArtJpg(
                    thumbnailUrl = track.thumbnailUrl,
                    baseFileName = baseName,
                    publicSiblingDir = savedPath?.let { File(it).parentFile }
                )
                if (savedPath != null) {
                    libraryRepository.cacheRmsAmplitude(savedPath, finalRms)
                }
                libraryRepository.cacheRmsAmplitude(finalName, finalRms)

                showCompletedNotification(ctx.notificationId, finalName)
                val result = DownloadProgressState.Completed(
                    title = track.title,
                    warningMessage = warningMsg,
                    qualityNote = activeQualityNote
                )
                removeTask(taskId)
                _downloadState.value = result
                result
            }
        } catch (ce: CancellationException) {
            Log.i(TAG, "MP3 indirme kullanıcı tarafından iptal edildi [$taskId].")
            removeTask(taskId)
            DownloadProgressState.Idle
        } catch (e: Exception) {
            if (ctx.cancelRequested.get()) {
                Log.i(TAG, "MP3 indirme iptal edildi (ağ akışı kapatıldı) [$taskId].")
                removeTask(taskId)
                return@withContext DownloadProgressState.Idle
            }
            val rawMessage = e.localizedMessage ?: e.message ?: "Error"
            val folderError = context.getString(R.string.download_folder_creation_failed)
            val isFolderError = rawMessage.contains("klasörü oluşturulamadı", ignoreCase = true)
            val is403 = !isFolderError && (
                    rawMessage.contains("403", ignoreCase = true) ||
                    rawMessage.contains("Forbidden", ignoreCase = true) ||
                    rawMessage.contains("IP") ||
                    rawMessage == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
                )
            if (is403) {
                Log.w(TAG, "MP3 indirme IP engeli [$taskId]: $rawMessage")
            } else {
                Log.e(TAG, "MP3 indirme hatası [$taskId]: $rawMessage", e)
            }
            val errorText = when {
                isFolderError -> folderError
                is403 -> YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
                else -> context.getString(R.string.download_failed, rawMessage)
            }
            showFailedNotification(ctx.notificationId, track.title, errorText)
            val failed = DownloadProgressState.Failed(track.title, errorText)
            updateTaskState(taskId, failed)
            taskContexts.remove(taskId)
            failed
        } finally {
            taskContexts.remove(taskId)
            runCatching { tempSourceFile?.delete() }
            runCatching { tempMp3File?.delete() }
        }
    }

    /**
     * Seçilen çözünürlükteki MP4 videoyu Movies/Aura (yedek Download/Aura) klasörüne indirir.
     * Aynı anda en fazla 3 eşzamanlı görev çalışır; fazlası sırada bekler.
     */
    suspend fun downloadVideoAsMp4(
        track: YouTubeTrackResult,
        option: VideoResolutionOption,
        fastDownload: Boolean = true,
        serverMode: DownloadServerMode = DownloadServerMode.AUTO,
        forceProxyResolve: Boolean = false,
        taskId: String = "mp4_${track.videoWatchUrl.hashCode()}_${option.resolutionLabel}_${UUID.randomUUID().toString().take(8)}"
    ): DownloadProgressState = withContext(Dispatchers.IO) {
        activeInstance = this@MediaDownloadManager
        val ctx = TaskExecutionContext(
            taskId = taskId,
            notificationId = notificationIdForTask(taskId)
        )
        taskContexts[taskId] = ctx

        val safeTitle = sanitizeFileName(track.title)
        val pipedStatusText = context.getString(R.string.download_piped_fallback_status)
        val queuedText = context.getString(R.string.downloads_queued_waiting)
        var activeServerStatus: String? = if (
            forceProxyResolve ||
            serverMode == DownloadServerMode.PROXY_FALLBACK ||
            option.isProxyStream
        ) {
            pipedStatusText
        } else if (downloadSemaphore.availablePermits == 0) {
            queuedText
        } else {
            null
        }
        upsertTask(
            DownloadTaskItem(
                taskId = taskId,
                track = track,
                mediaLabel = "${option.resolutionLabel} MP4",
                state = DownloadProgressState.Preparing(
                    title = track.title,
                    qualityNote = "${option.resolutionLabel} MP4",
                    serverStatusText = activeServerStatus
                ),
                isAudio = false,
                videoOption = option
            )
        )

        val tempDir = File(context.cacheDir, "aura_dl_tmp").apply { mkdirs() }
        var activeOption = option
        val uniqueSuffix = "${System.currentTimeMillis()}_${ctx.notificationId}"
        var tempVideo = File(tempDir, "${safeTitle}_${activeOption.resolutionLabel}_$uniqueSuffix.${activeOption.fileExtension}")

        try {
            downloadSemaphore.withPermit {
                ctx.checkCancelled()
                if (!forceProxyResolve && serverMode != DownloadServerMode.PROXY_FALLBACK && !option.isProxyStream) {
                    activeServerStatus = null
                } else {
                    activeServerStatus = pipedStatusText
                }
                updateTaskState(
                    taskId,
                    DownloadProgressState.Preparing(
                        title = track.title,
                        qualityNote = "${activeOption.resolutionLabel} MP4",
                        serverStatusText = activeServerStatus
                    )
                )
                showProgressNotification(
                    ctx = ctx,
                    title = track.title,
                    progress = 0,
                    indeterminate = true,
                    statusText = activeServerStatus ?: context.getString(R.string.download_starting)
                )

                if (forceProxyResolve || serverMode == DownloadServerMode.PROXY_FALLBACK) {
                    activeServerStatus = pipedStatusText
                    updateTaskState(
                        taskId,
                        DownloadProgressState.Preparing(
                            title = track.title,
                            qualityNote = "${activeOption.resolutionLabel} MP4",
                            serverStatusText = pipedStatusText
                        )
                    )
                    val proxyOptions = youTubeRepository.extractAvailableVideoStreams(
                        videoWatchUrl = track.videoWatchUrl,
                        fastMode = false,
                        serverMode = DownloadServerMode.PROXY_FALLBACK,
                        onProxyFallback = {
                            activeServerStatus = pipedStatusText
                            updateTaskState(
                                taskId,
                                DownloadProgressState.Preparing(
                                    title = track.title,
                                    qualityNote = "${activeOption.resolutionLabel} MP4",
                                    serverStatusText = pipedStatusText
                                )
                            )
                        }
                    )
                    activeOption = proxyOptions.firstOrNull { it.heightPx == option.heightPx }
                        ?: proxyOptions.firstOrNull()
                        ?: throw IllegalStateException(YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE)
                    tempVideo = File(tempDir, "${safeTitle}_${activeOption.resolutionLabel}_$uniqueSuffix.${activeOption.fileExtension}")
                }

                val videoProgressCallback: (Int, String) -> Unit = { percent, speedText ->
                    updateTaskState(
                        taskId,
                        DownloadProgressState.Downloading(
                            title = track.title,
                            progressPercent = percent,
                            speedText = speedText,
                            qualityNote = "${activeOption.resolutionLabel} MP4",
                            serverStatusText = activeServerStatus
                        )
                    )
                    val statusText = if (speedText.isNotBlank()) {
                        "${activeOption.resolutionLabel} (%$percent · $speedText)"
                    } else {
                        "${activeOption.resolutionLabel} (%$percent)"
                    }
                    showProgressNotification(
                        ctx = ctx,
                        title = track.title,
                        progress = percent,
                        indeterminate = false,
                        statusText = statusText
                    )
                }
                try {
                    downloadUrlToFile(ctx, activeOption.url, tempVideo, videoProgressCallback)
                } catch (dlError: Exception) {
                    ctx.checkCancelled()
                    val msg = dlError.message.orEmpty()
                    val isBlocked = msg.contains("403") || msg.contains("Forbidden", ignoreCase = true)
                    if (isBlocked && serverMode == DownloadServerMode.AUTO) {
                        Log.w(TAG, "Video indirmede 403 verdi; Piped/Invidious ile yeniden deneniyor...")
                        YouTubeRepository.invalidateCachedStreams(track.videoWatchUrl)
                        runCatching { tempVideo.delete() }
                        activeServerStatus = pipedStatusText
                        updateTaskState(
                            taskId,
                            DownloadProgressState.Preparing(
                                title = track.title,
                                qualityNote = "${activeOption.resolutionLabel} MP4",
                                serverStatusText = pipedStatusText
                            )
                        )
                        showProgressNotification(
                            ctx = ctx,
                            title = track.title,
                            progress = 0,
                            indeterminate = true,
                            statusText = pipedStatusText
                        )
                        val proxyOptions = youTubeRepository.extractAvailableVideoStreams(
                            videoWatchUrl = track.videoWatchUrl,
                            fastMode = false,
                            serverMode = DownloadServerMode.PROXY_FALLBACK
                        )
                        activeOption = proxyOptions.firstOrNull { it.heightPx == option.heightPx }
                            ?: proxyOptions.firstOrNull()
                            ?: throw dlError
                        tempVideo = File(tempDir, "${safeTitle}_${activeOption.resolutionLabel}_$uniqueSuffix.${activeOption.fileExtension}")
                        downloadUrlToFile(ctx, activeOption.url, tempVideo, videoProgressCallback)
                    } else {
                        throw dlError
                    }
                }

                if (!tempVideo.exists() || tempVideo.length() == 0L) {
                    throw IllegalStateException("Boş video dosyası indirildi.")
                }

                val finalName = "${safeTitle}_${activeOption.resolutionLabel}.${activeOption.fileExtension}"
                val savedPath = persistVideoToMoviesAura(tempVideo, finalName, activeOption.mimeType)
                val baseName = File(savedPath ?: finalName).nameWithoutExtension
                downloadAlbumArtJpg(
                    thumbnailUrl = track.thumbnailUrl,
                    baseFileName = baseName,
                    publicSiblingDir = savedPath?.let { File(it).parentFile }
                )

                showCompletedNotification(ctx.notificationId, finalName)
                val result = DownloadProgressState.Completed(track.title)
                removeTask(taskId)
                _downloadState.value = result
                result
            }
        } catch (ce: CancellationException) {
            Log.i(TAG, "MP4 indirme kullanıcı tarafından iptal edildi [$taskId].")
            removeTask(taskId)
            DownloadProgressState.Idle
        } catch (e: Exception) {
            if (ctx.cancelRequested.get()) {
                Log.i(TAG, "MP4 indirme iptal edildi (ağ akışı kapatıldı) [$taskId].")
                removeTask(taskId)
                return@withContext DownloadProgressState.Idle
            }
            Log.e(TAG, "MP4 indirme hatası [$taskId]: ${e.message}", e)
            val rawMessage = e.localizedMessage ?: e.message ?: "Error"
            val folderError = context.getString(R.string.download_folder_creation_failed)
            val isFolderError = rawMessage.contains("klasörü oluşturulamadı", ignoreCase = true)
            val is403 = !isFolderError && (
                    rawMessage.contains("403", ignoreCase = true) ||
                    rawMessage.contains("Forbidden", ignoreCase = true) ||
                    rawMessage.contains("IP") ||
                    rawMessage == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
                )
            val errorText = when {
                isFolderError -> folderError
                is403 -> YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
                else -> context.getString(R.string.download_failed, rawMessage)
            }
            showFailedNotification(ctx.notificationId, track.title, errorText)
            val failed = DownloadProgressState.Failed(track.title, errorText)
            updateTaskState(taskId, failed)
            taskContexts.remove(taskId)
            failed
        } finally {
            taskContexts.remove(taskId)
            runCatching { tempVideo.delete() }
        }
    }

    /**
     * Belirtilen indirme görevini hemen iptal eder, açık ağ çağrılarını keser ve bildirimi kapatır.
     */
    fun cancelDownload(taskId: String) {
        val ctx = taskContexts[taskId]
        if (ctx != null) {
            ctx.cancelRequested.set(true)
            val snapshot = ctx.activeCalls.toList()
            ctx.activeCalls.clear()
            snapshot.forEach { call -> runCatching { call.cancel() } }
            cancelNotification(ctx.notificationId)
        }
        removeTask(taskId)
    }

    /**
     * Devam eden tüm indirme ve dönüştürme işlemlerini iptal eder, açık ağ bağlantılarını keser ve bildirimleri kapatır.
     */
    fun cancelActiveDownload() {
        val allIds = (taskContexts.keys + _activeDownloads.value.map { it.taskId }).distinct()
        allIds.forEach { id -> cancelDownload(id) }
        _downloadState.value = DownloadProgressState.Idle
    }

    /**
     * Tamamlanan veya başarısız olan indirme durumunu sıfırlar.
     */
    fun resetDownloadState() {
        synchronized(tasksLock) {
            _activeDownloads.value = _activeDownloads.value.filter {
                it.state is DownloadProgressState.Preparing ||
                    it.state is DownloadProgressState.Downloading ||
                    it.state is DownloadProgressState.Converting
            }
            _downloadState.value = _activeDownloads.value.lastOrNull()?.state ?: DownloadProgressState.Idle
        }
    }

    /**
     * OkHttp ile HTTP Range istekleri kullanarak 4 paralel parçada (chunk) veya tekli akışta
     * dosyayı indirir ve anlık indirme hızını (örn. 1.2 MB/s) hesaplayıp bildirir.
     */
    private suspend fun downloadUrlToFile(
        ctx: TaskExecutionContext,
        url: String,
        targetFile: File,
        onProgress: (percent: Int, speedText: String) -> Unit
    ) = withContext(Dispatchers.IO) {
        var totalBytes = -1L
        var acceptRanges = false

        // 1. Sunucu boyutu ve Range desteğini kontrol et
        ctx.checkCancelled()
        runCatching {
            val headRequest = Request.Builder().url(url).head().build()
            val call = AuraHttpClientProvider.mediaStreamClient.newCall(headRequest)
            ctx.activeCalls.add(call)
            try {
                call.execute().use { response ->
                    if (response.isSuccessful) {
                        val lenHeader = response.header("Content-Length")
                        totalBytes = lenHeader?.toLongOrNull() ?: response.body?.contentLength() ?: -1L
                        val rangesHeader = response.header("Accept-Ranges")
                        acceptRanges = rangesHeader?.contains("bytes", ignoreCase = true) == true || totalBytes > 0
                    }
                }
            } finally {
                ctx.activeCalls.remove(call)
            }
        }
        ctx.checkCancelled()

        // Eğer HEAD ile boyut alınamadıysa, Range: bytes=0-0 ile sorgula
        if (totalBytes <= 0) {
            runCatching {
                val rangeProbe = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=0-0")
                    .build()
                val call = AuraHttpClientProvider.mediaStreamClient.newCall(rangeProbe)
                ctx.activeCalls.add(call)
                try {
                    call.execute().use { probeResponse ->
                        if (probeResponse.code == 206) {
                            acceptRanges = true
                            val contentRange = probeResponse.header("Content-Range")
                            if (contentRange != null && contentRange.contains("/")) {
                                totalBytes = contentRange.substringAfterLast("/").trim().toLongOrNull() ?: -1L
                            }
                        } else if (probeResponse.isSuccessful) {
                            totalBytes = probeResponse.body?.contentLength() ?: -1L
                        }
                    }
                } finally {
                    ctx.activeCalls.remove(call)
                }
            }
        }
        ctx.checkCancelled()

        // 1 MB'tan büyük ve Range destekleyen içerikler için 4 paralel chunk indirme dene
        val canUseParallel = acceptRanges && totalBytes >= 1024 * 1024L
        val numChunks = if (canUseParallel) 4 else 1

        if (canUseParallel && numChunks > 1) {
            val parallelResult = runCatching {
                downloadParallelChunks(ctx, url, targetFile, totalBytes, numChunks, onProgress)
            }
            val err = parallelResult.exceptionOrNull()
            if (err is CancellationException || ctx.cancelRequested.get()) {
                throw CancellationException("Download cancelled by user")
            }
            if (err != null) {
                Log.w(TAG, "Paralel chunk indirme uyarısı, tekli akışa geçiliyor: ${err.message}")
            }

            if (parallelResult.isSuccess && targetFile.exists() && targetFile.length() > 0L) {
                return@withContext
            }
        }

        ctx.checkCancelled()
        // Yedek / Doğrudan: Tekil akış ile indirme
        downloadSingleStreamToFile(ctx, url, targetFile, totalBytes, onProgress)
    }

    /**
     * HTTP Range istekleri ile 4 paralel chunk indirir ve part dosyalarını birleştirir.
     */
    private suspend fun downloadParallelChunks(
        ctx: TaskExecutionContext,
        url: String,
        targetFile: File,
        totalBytes: Long,
        numChunks: Int,
        onProgress: (percent: Int, speedText: String) -> Unit
    ) = coroutineScope {
        val tempDir = targetFile.parentFile ?: context.cacheDir
        val partFiles = (0 until numChunks).map { i ->
            File(tempDir, "${targetFile.name}.part_$i")
        }

        val downloadedBytesAtomic = java.util.concurrent.atomic.AtomicLong(0L)
        val startTime = System.currentTimeMillis()
        var lastReportedPercent = -1
        var lastSpeedCalcTime = startTime
        var lastSpeedBytes = 0L
        var currentSpeedText = ""

        val chunkSize = totalBytes / numChunks
        val ranges = (0 until numChunks).map { i ->
            val start = i * chunkSize
            val end = if (i == numChunks - 1) totalBytes - 1 else (i + 1) * chunkSize - 1
            Pair(start, end)
        }

        try {
            val jobs = ranges.mapIndexed { index, (start, end) ->
                async(Dispatchers.IO) {
                    ctx.checkCancelled()
                    val request = Request.Builder()
                        .url(url)
                        .header("Range", "bytes=$start-$end")
                        .build()

                    val call = AuraHttpClientProvider.mediaStreamClient.newCall(request)
                    ctx.activeCalls.add(call)
                    try {
                        call.execute().use { response ->
                            if (response.code != 206) {
                                throw IllegalStateException("Range yanıtı 206 değil: ${response.code}")
                            }
                            val body = response.body ?: throw IllegalStateException("Boş chunk yanıtı")
                            body.byteStream().use { input ->
                                FileOutputStream(partFiles[index]).use { output ->
                                    val buffer = ByteArray(16 * 1024)
                                    while (true) {
                                        ctx.checkCancelled()
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        output.write(buffer, 0, read)
                                        val currentTotal = downloadedBytesAtomic.addAndGet(read.toLong())

                                        val now = System.currentTimeMillis()
                                        if (now - lastSpeedCalcTime >= 250) {
                                            synchronized(downloadedBytesAtomic) {
                                                if (now - lastSpeedCalcTime >= 250) {
                                                    val deltaBytes = currentTotal - lastSpeedBytes
                                                    val deltaTime = now - lastSpeedCalcTime
                                                    if (deltaTime > 0) {
                                                        val bytesPerSec = (deltaBytes * 1000.0) / deltaTime
                                                        currentSpeedText = formatSpeed(bytesPerSec)
                                                    }
                                                    lastSpeedCalcTime = now
                                                    lastSpeedBytes = currentTotal
                                                }
                                            }
                                        }

                                        if (totalBytes > 0 && !ctx.cancelRequested.get()) {
                                            val percent = ((currentTotal * 100) / totalBytes).toInt().coerceIn(0, 100)
                                            if (percent != lastReportedPercent) {
                                                lastReportedPercent = percent
                                                onProgress(percent, currentSpeedText)
                                            }
                                        }
                                    }
                                    output.flush()
                                }
                            }
                        }
                    } finally {
                        ctx.activeCalls.remove(call)
                    }
                }
            }

            jobs.awaitAll()
            ctx.checkCancelled()

            // Tüm parçalar indiğinde tek dosyada birleştir
            FileOutputStream(targetFile).use { output ->
                for (part in partFiles) {
                    ctx.checkCancelled()
                    part.inputStream().use { input ->
                        input.copyTo(output)
                    }
                }
                output.flush()
            }
            onProgress(100, currentSpeedText)
        } finally {
            for (part in partFiles) {
                runCatching { part.delete() }
            }
        }
    }

    /**
     * Tekil akış ile indirme ve anlık hız hesaplama.
     */
    private fun downloadSingleStreamToFile(
        ctx: TaskExecutionContext,
        url: String,
        targetFile: File,
        knownTotalBytes: Long,
        onProgress: (percent: Int, speedText: String) -> Unit
    ) {
        ctx.checkCancelled()
        val request = Request.Builder().url(url).build()
        val call = AuraHttpClientProvider.mediaStreamClient.newCall(request)
        ctx.activeCalls.add(call)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("HTTP ${response.code}: ${response.message}")
                }
                val body = response.body ?: throw IllegalStateException("Boş HTTP yanıtı")
                val totalBytes = if (knownTotalBytes > 0) knownTotalBytes else body.contentLength()
                var downloadedBytes = 0L
                var lastReported = -1
                var lastSpeedCalcTime = System.currentTimeMillis()
                var lastSpeedBytes = 0L
                var currentSpeedText = ""

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            ctx.checkCancelled()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastSpeedCalcTime >= 250) {
                                val deltaBytes = downloadedBytes - lastSpeedBytes
                                val deltaTime = now - lastSpeedCalcTime
                                if (deltaTime > 0) {
                                    val bytesPerSec = (deltaBytes * 1000.0) / deltaTime
                                    currentSpeedText = formatSpeed(bytesPerSec)
                                }
                                lastSpeedCalcTime = now
                                lastSpeedBytes = downloadedBytes
                            }

                            if (totalBytes > 0 && !ctx.cancelRequested.get()) {
                                val percent = ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                if (percent != lastReported) {
                                    lastReported = percent
                                    onProgress(percent, currentSpeedText)
                                }
                            }
                        }
                        output.flush()
                    }
                }
                if (!ctx.cancelRequested.get()) {
                    onProgress(100, currentSpeedText)
                }
            }
        } finally {
            ctx.activeCalls.remove(call)
        }
    }

    /**
     * Saniyedeki bayt miktarını okunabilir hız metnine (örn. 1.2 MB/s) dönüştürür.
     */
    private fun formatSpeed(bytesPerSec: Double): String {
        return when {
            bytesPerSec >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024 * 1024))
            bytesPerSec >= 1024 -> String.format(java.util.Locale.US, "%.0f KB/s", bytesPerSec / 1024)
            else -> String.format(java.util.Locale.US, "%.0f B/s", bytesPerSec)
        }
    }

    /**
     * YouTube video küçük resmini [baseFileName].jpg olarak yerel albüm kapağı deposuna (ve mümkünse yan klasöre) indirir.
     */
    private fun downloadAlbumArtJpg(
        thumbnailUrl: String,
        baseFileName: String,
        publicSiblingDir: File?
    ) {
        if (thumbnailUrl.isBlank() || baseFileName.isBlank()) return
        runCatching {
            val req = Request.Builder()
                .url(thumbnailUrl)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.mediaStreamClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val bytes = resp.body?.bytes() ?: return
                if (bytes.isEmpty()) return

                val artDir = File(context.filesDir, "aura_artwork").apply { mkdirs() }
                val localArtFile = File(artDir, "$baseFileName.jpg")
                FileOutputStream(localArtFile).use { out ->
                    out.write(bytes)
                    out.flush()
                }

                // İzin varsa doğrudan ses dosyasının yanına da [filename].jpg olarak kopyala
                if (publicSiblingDir != null && (publicSiblingDir.exists() || publicSiblingDir.mkdirs())) {
                    runCatching {
                        val siblingFile = File(publicSiblingDir, "$baseFileName.jpg")
                        FileOutputStream(siblingFile).use { out ->
                            out.write(bytes)
                            out.flush()
                        }
                    }
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Albüm kapağı indirilemedi ($baseFileName): ${err.message}")
        }
    }

    /**
     * Ses dosyasını herkese açık Music/Aura klasörüne kaydeder (uygulama silinse bile korunur)
     * ve diğer müzik çalarların görebilmesi için MediaScannerConnection.scanFile() çağırır.
     */
    private fun persistAudioToMusicAura(
        sourceFile: File,
        fileName: String,
        mimeType: String
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Aura")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = runCatching {
                resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()
            if (uri != null) {
                val copied = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    } != null
                }.getOrDefault(false)
                if (copied) {
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)

                    val resolvedPath = resolvePathFromMediaStore(uri)
                        ?: File(
                            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Aura"),
                            fileName
                        ).absolutePath
                    MediaScannerConnection.scanFile(context, arrayOf(resolvedPath), arrayOf(mimeType), null)
                    return resolvedPath
                } else {
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }

        // Herkese açık Music/Aura klasörünü oluştur ve doğrudan kaydet (özel dizine asla düşmez)
        val targetDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "Aura"
        )
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IllegalStateException(context.getString(R.string.download_folder_creation_failed))
        }
        if (!targetDir.canWrite()) {
            throw IllegalStateException(context.getString(R.string.download_folder_creation_failed))
        }

        val destFile = resolveUniqueFile(targetDir, fileName)
        try {
            sourceFile.copyTo(destFile, overwrite = true)
        } catch (e: Exception) {
            throw IllegalStateException(context.getString(R.string.download_folder_creation_failed), e)
        }
        MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf(mimeType), null)
        return destFile.absolutePath
    }

    /**
     * Video dosyasını herkese açık Movies/Aura (yedek Downloads/Aura) klasörüne kaydeder.
     * Uygulama kaldırılsa dahi kalıcı kalır ve MediaScannerConnection.scanFile() çağrılır.
     */
    private fun persistVideoToMoviesAura(
        sourceFile: File,
        fileName: String,
        mimeType: String
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val primaryValues = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Aura")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = runCatching {
                resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, primaryValues)
            }.getOrNull()

            if (uri != null) {
                val copied = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    } != null
                }.getOrDefault(false)
                if (copied) {
                    primaryValues.clear()
                    primaryValues.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, primaryValues, null, null)

                    val path = resolvePathFromMediaStore(uri)
                        ?: File(
                            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Aura"),
                            fileName
                        ).absolutePath
                    MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
                    return path
                } else {
                    runCatching { resolver.delete(uri, null, null) }
                }
            } else {
                // Yedek olarak herkesin erişebildiği Downloads/Aura konumuna yaz
                val downloadValues = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Aura")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val dlUri = runCatching {
                    resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, downloadValues)
                }.getOrNull()
                if (dlUri != null) {
                    val copied = runCatching {
                        resolver.openOutputStream(dlUri)?.use { out ->
                            sourceFile.inputStream().use { it.copyTo(out) }
                        } != null
                    }.getOrDefault(false)
                    if (copied) {
                        downloadValues.clear()
                        downloadValues.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(dlUri, downloadValues, null, null)
                        val path = resolvePathFromMediaStore(dlUri)
                            ?: File(
                                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Aura"),
                                fileName
                            ).absolutePath
                        MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
                        return path
                    } else {
                        runCatching { resolver.delete(dlUri, null, null) }
                    }
                }
            }
        }

        val moviesDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "Aura"
        ).takeIf { it.exists() || it.mkdirs() }
            ?: File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Aura"
            ).takeIf { it.exists() || it.mkdirs() }
            ?: throw IllegalStateException(context.getString(R.string.download_folder_creation_failed))

        if (!moviesDir.canWrite()) {
            throw IllegalStateException(context.getString(R.string.download_folder_creation_failed))
        }

        val destFile = resolveUniqueFile(moviesDir, fileName)
        try {
            sourceFile.copyTo(destFile, overwrite = true)
        } catch (e: Exception) {
            throw IllegalStateException(context.getString(R.string.download_folder_creation_failed), e)
        }
        MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf(mimeType), null)
        return destFile.absolutePath
    }

    /**
     * MediaStore URI'si için fiziksel dosya yolunu çözümler.
     */
    @Suppress("DEPRECATION")
    private fun resolvePathFromMediaStore(uri: android.net.Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }

    /**
     * Aynı isimde dosya varsa çakışmayı önlemek için benzersiz dosya adı üretir.
     */
    private fun resolveUniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val newName = if (ext.isNotEmpty()) "${base}_$index.$ext" else "${base}_$index"
            candidate = File(dir, newName)
            index++
        }
        return candidate
    }

    /**
     * Dosya sisteminde geçersiz karakterleri temizler.
     */
    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifBlank { "aura_track_${System.currentTimeMillis()}" }.take(90)
    }

    /**
     * Uygulama bildirimine dokunulduğunda MainActivity'yi açan PendingIntent oluşturur.
     */
    private fun createOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getActivity(context, 0, intent, flags)
    }

    /**
     * İndirme bildirimindeki İptal düğmesine basıldığında DownloadCancelReceiver'ı tetikleyen PendingIntent üretir.
     */
    private fun createCancelDownloadPendingIntent(taskId: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, DownloadCancelReceiver::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_TASK_ID, taskId)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    /**
     * İndirme ilerleme bildirimini sistem çekmecesinde ve kilit ekranında gösterir.
     */
    private fun showProgressNotification(
        ctx: TaskExecutionContext,
        title: String,
        progress: Int,
        indeterminate: Boolean,
        statusText: String? = null
    ) {
        if (!hasNotificationPermission() || ctx.cancelRequested.get()) return
        val content = statusText ?: if (indeterminate) {
            context.getString(R.string.download_starting)
        } else {
            context.getString(R.string.download_song_downloading) + " (%$progress)"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(createOpenAppPendingIntent())
            .addAction(
                R.drawable.ic_notification_cancel,
                context.getString(R.string.cancel),
                createCancelDownloadPendingIntent(ctx.taskId, ctx.notificationId)
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        runCatching {
            notificationManager.notify(ctx.notificationId, builder.build())
        }
    }

    /**
     * MP3 dönüştürme başladığında arka planda devam ettiğini bildiren ilerleme bildirimini gösterir.
     */
    private fun showConversionNotification(
        ctx: TaskExecutionContext,
        title: String,
        progress: Int,
        estimatedRemainingText: String?
    ) {
        if (!hasNotificationPermission() || ctx.cancelRequested.get()) return
        val safeProgress = progress.coerceIn(0, 100)
        val body = if (safeProgress <= 0) {
            context.getString(R.string.download_converting_background_notification)
        } else {
            val base = context.getString(
                R.string.download_converting_background_notification_progress,
                safeProgress
            )
            if (!estimatedRemainingText.isNullOrBlank()) "$base · $estimatedRemainingText" else base
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, safeProgress, safeProgress <= 0)
            .setContentIntent(createOpenAppPendingIntent())
            .addAction(
                R.drawable.ic_notification_cancel,
                context.getString(R.string.cancel),
                createCancelDownloadPendingIntent(ctx.taskId, ctx.notificationId)
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        runCatching {
            notificationManager.notify(ctx.notificationId, builder.build())
        }
    }

    /**
     * İndirme bittiğinde bildirimi 'İndirildi' başlığıyla günceller;
     * kaydırarak silinebilir (swipe-to-dismiss) ve 3 saniye sonra otomatik kapanır.
     */
    private fun showCompletedNotification(notificationId: Int, fileName: String) {
        if (!hasNotificationPermission()) return
        runCatching {
            notificationManager.cancel(notificationId)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(context.getString(R.string.download_complete_title))
            .setContentText(context.getString(R.string.download_complete_body, fileName))
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(3000L)
            .setContentIntent(createOpenAppPendingIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        runCatching {
            notificationManager.notify(notificationId, builder.build())
        }
    }

    /**
     * İndirme başarısız olduğunda bildirimi hata mesajıyla günceller.
     */
    private fun showFailedNotification(notificationId: Int, title: String, errorMessage: String) {
        if (!hasNotificationPermission()) return
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(context.getString(R.string.download_failed_title))
            .setContentText(errorMessage)
            .setStyle(NotificationCompat.BigTextStyle().bigText(errorMessage))
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(8000L)
            .setContentIntent(createOpenAppPendingIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        runCatching {
            notificationManager.notify(notificationId, builder.build())
        }
    }

    /**
     * Aktif indirme bildirimini kapatır.
     */
    fun cancelNotification(notificationId: Int = NOTIFICATION_ID_BASE) {
        runCatching {
            notificationManager.cancel(notificationId)
        }
    }

    /**
     * Android 13+ cihazlarda bildirim izninin verilip verilmediğini kontrol eder.
     */
    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "POST_NOTIFICATIONS izni henüz verilmedi; bildirim gösterilemiyor.")
            }
            return granted
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}
