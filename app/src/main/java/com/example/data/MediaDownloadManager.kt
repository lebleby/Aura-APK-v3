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
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MP3 ve MP4 indirmelerini, LAME dönüşümünü, RMS kontrolünü ve bildirimleri yöneten sınıf.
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
        private const val NOTIFICATION_ID = 1001
        private const val SILENT_RMS_THRESHOLD = 0.0005
        private const val CONVERSION_SLOW_HINT_DELAY_MS = 5000L
        const val ACTION_CANCEL_DOWNLOAD = "com.example.data.ACTION_CANCEL_DOWNLOAD"

        @Volatile
        private var activeInstance: MediaDownloadManager? = null

        private val _globalCancelledEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val globalCancelledEvents: SharedFlow<Unit> = _globalCancelledEvents.asSharedFlow()

        /**
         * Bildirimdeki İptal düğmesine basıldığında aktif indirmeyi durdurur ve ViewModel'e haber verir.
         */
        fun requestGlobalCancel(context: Context) {
            activeInstance?.cancelActiveDownload()
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIFICATION_ID)
            }
            _globalCancelledEvents.tryEmit(Unit)
        }
    }

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val _downloadState = MutableStateFlow<DownloadProgressState>(DownloadProgressState.Idle)
    val downloadState: StateFlow<DownloadProgressState> = _downloadState.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    init {
        activeInstance = this
        createNotificationChannels()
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
     */
    suspend fun downloadAudioAsMp3(
        track: YouTubeTrackResult,
        quality: Mp3Quality,
        fastDownload: Boolean = true,
        reuseStreamUrl: String? = null,
        serverMode: DownloadServerMode = DownloadServerMode.AUTO
    ): DownloadProgressState = withContext(Dispatchers.IO) {
        activeInstance = this@MediaDownloadManager
        cancelRequested.set(false)
        val safeTitle = sanitizeFileName(track.title)
        val initialQualityNote = context.getString(R.string.smart_mp3_quality_badge, quality.kbps)
        val pipedStatusText = context.getString(R.string.download_piped_fallback_status)
        var activeServerStatus: String? = if (serverMode == DownloadServerMode.PROXY_FALLBACK) {
            pipedStatusText
        } else {
            null
        }
        _downloadState.value = DownloadProgressState.Preparing(
            title = track.title,
            qualityNote = initialQualityNote,
            serverStatusText = activeServerStatus
        )
        showProgressNotification(
            title = track.title,
            progress = 0,
            indeterminate = true,
            statusText = activeServerStatus ?: context.getString(R.string.download_starting)
        )

        val tempDir = File(context.cacheDir, "aura_dl_tmp").apply { mkdirs() }
        var tempSourceFile: File? = null
        var tempMp3File: File? = null

        try {
            val notifyPipedFallback: (String) -> Unit = {
                activeServerStatus = pipedStatusText
                _downloadState.value = DownloadProgressState.Preparing(
                    title = track.title,
                    qualityNote = initialQualityNote,
                    serverStatusText = pipedStatusText
                )
                showProgressNotification(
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

            // Akışın kaynak bit hızı hedef MP3 kalitesinden belirgin şekilde düşükse mevcut en yüksek uyumlu kaliteyi seç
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

            tempSourceFile = File(tempDir, "${safeTitle}_${System.currentTimeMillis()}.${directStream.fileExtension}")
            val progressCallback: (Int, String) -> Unit = { percent, speedText ->
                _downloadState.value = DownloadProgressState.Downloading(
                    title = track.title,
                    progressPercent = percent,
                    speedText = speedText,
                    qualityNote = activeQualityNote,
                    serverStatusText = activeServerStatus
                )
                val statusText = if (speedText.isNotBlank()) {
                    context.getString(R.string.download_song_downloading) + " (%$percent · $speedText)"
                } else {
                    context.getString(R.string.download_song_downloading) + " (%$percent)"
                }
                showProgressNotification(
                    title = track.title,
                    progress = percent,
                    indeterminate = false,
                    statusText = statusText
                )
            }
            try {
                downloadUrlToFile(directStream.url, tempSourceFile, progressCallback)
            } catch (dlError: Exception) {
                val msg = dlError.message.orEmpty()
                val isBlocked = msg.contains("403") || msg.contains("Forbidden", ignoreCase = true)
                if (isBlocked && serverMode == DownloadServerMode.AUTO) {
                    Log.w(TAG, "Doğrudan akış indirmede 403 verdi; Piped/Invidious ile yeniden deneniyor...")
                    YouTubeRepository.invalidateCachedStreams(track.videoWatchUrl)
                    runCatching { tempSourceFile?.delete() }
                    activeServerStatus = pipedStatusText
                    _downloadState.value = DownloadProgressState.Preparing(
                        title = track.title,
                        qualityNote = activeQualityNote,
                        serverStatusText = pipedStatusText
                    )
                    showProgressNotification(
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
                    tempSourceFile = File(tempDir, "${safeTitle}_${System.currentTimeMillis()}.${directStream.fileExtension}")
                    downloadUrlToFile(directStream.url, tempSourceFile, progressCallback)
                } else {
                    throw dlError
                }
            }

            // İstenen kalite LAME ile kodlanamazsa otomatik olarak mevcut en yüksek yedek bit hızını dene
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
            tempMp3File = File(tempDir, "$safeTitle.mp3")

            for (candidateQuality in candidateQualities) {
                checkCancelled()
                activeQualityNote = if (candidateQuality != quality) {
                    context.getString(R.string.smart_mp3_auto_adjusted, candidateQuality.kbps)
                } else {
                    context.getString(R.string.smart_mp3_quality_badge, candidateQuality.kbps)
                }
                val convertStartMs = System.currentTimeMillis()
                var latestConvertPercent = 0
                var slowHintShown = false
                _downloadState.value = DownloadProgressState.Converting(
                    title = track.title,
                    bitrateKbps = candidateQuality.kbps,
                    qualityNote = activeQualityNote,
                    progressPercent = 0,
                    showSlowHint = false
                )
                showProgressNotification(
                    title = track.title,
                    progress = 0,
                    indeterminate = false,
                    statusText = context.getString(R.string.download_converting_progress, 0)
                )

                runCatching { tempMp3File.delete() }
                val lameSuccess = coroutineScope {
                    val slowHintWatcher = launch(Dispatchers.Default) {
                        delay(CONVERSION_SLOW_HINT_DELAY_MS)
                        if (isActive && !cancelRequested.get()) {
                            slowHintShown = true
                            val currentState = _downloadState.value
                            if (currentState is DownloadProgressState.Converting) {
                                _downloadState.value = currentState.copy(showSlowHint = true)
                            }
                        }
                    }
                    try {
                        LameMp3Encoder.convertToMp3(
                            inputFile = tempSourceFile,
                            outputMp3File = tempMp3File,
                            targetBitrateKbps = candidateQuality.kbps,
                            isCancelled = { cancelRequested.get() || !isActive },
                            onProgress = { percent ->
                                if (cancelRequested.get()) return@convertToMp3
                                latestConvertPercent = percent
                                val elapsed = System.currentTimeMillis() - convertStartMs
                                if (elapsed >= CONVERSION_SLOW_HINT_DELAY_MS) {
                                    slowHintShown = true
                                }
                                _downloadState.value = DownloadProgressState.Converting(
                                    title = track.title,
                                    bitrateKbps = candidateQuality.kbps,
                                    qualityNote = activeQualityNote,
                                    progressPercent = percent,
                                    showSlowHint = slowHintShown
                                )
                                showProgressNotification(
                                    title = track.title,
                                    progress = percent,
                                    indeterminate = false,
                                    statusText = context.getString(R.string.download_converting_progress, percent)
                                )
                            }
                        )
                    } finally {
                        slowHintWatcher.cancel()
                    }
                }
                checkCancelled()
                val sizeOk = lameSuccess && tempMp3File.exists() && tempMp3File.length() > 0L
                val rms = if (sizeOk) {
                    AudioRmsAnalyzer.calculateFirst5SecondsRms(
                        context = context,
                        filePath = tempMp3File.absolutePath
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
                finalFile = tempMp3File
                finalName = "$safeTitle.mp3"
                finalMime = "audio/mpeg"
                finalRms = rmsAmplitude
                activeQualityNote = if (resolvedQuality != quality) {
                    context.getString(R.string.smart_mp3_auto_adjusted, resolvedQuality.kbps)
                } else {
                    context.getString(R.string.smart_mp3_quality_badge, resolvedQuality.kbps)
                }
            } else {
                // LAME başarısız veya ses sessiz görünüyorsa orijinal .m4a/.webm dosyasını koru
                Log.e(TAG, "MP3 appears silent — LAME may have failed")
                warningMsg = context.getString(R.string.lame_failed_fallback)
                finalFile = tempSourceFile
                finalName = "$safeTitle.${directStream.fileExtension}"
                finalMime = directStream.mimeType
                finalRms = AudioRmsAnalyzer.calculateFirst5SecondsRms(
                    context = context,
                    filePath = tempSourceFile.absolutePath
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

            showCompletedNotification(finalName)
            val result = DownloadProgressState.Completed(
                title = track.title,
                warningMessage = warningMsg,
                qualityNote = activeQualityNote
            )
            _downloadState.value = result
            result
        } catch (ce: CancellationException) {
            Log.i(TAG, "MP3 indirme kullanıcı tarafından iptal edildi.")
            cancelNotification()
            _downloadState.value = DownloadProgressState.Idle
            DownloadProgressState.Idle
        } catch (e: Exception) {
            if (cancelRequested.get()) {
                Log.i(TAG, "MP3 indirme iptal edildi (ağ akışı kapatıldı).")
                cancelNotification()
                _downloadState.value = DownloadProgressState.Idle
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
                Log.w(TAG, "MP3 indirme IP engeli: $rawMessage")
            } else {
                Log.e(TAG, "MP3 indirme hatası: $rawMessage", e)
            }
            val errorText = when {
                isFolderError -> folderError
                is403 -> YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
                else -> context.getString(R.string.download_failed, rawMessage)
            }
            showFailedNotification(track.title, errorText)
            val failed = DownloadProgressState.Failed(track.title, errorText)
            _downloadState.value = failed
            failed
        } finally {
            runCatching { tempSourceFile?.delete() }
            runCatching { tempMp3File?.delete() }
        }
    }

    /**
     * Seçilen MP4 çözünürlüğünü Movies/Aura (yedek Download/Aura) klasörüne indirir.
     */
    suspend fun downloadVideoAsMp4(
        track: YouTubeTrackResult,
        option: VideoResolutionOption,
        fastDownload: Boolean = true,
        serverMode: DownloadServerMode = DownloadServerMode.AUTO,
        forceProxyResolve: Boolean = false
    ): DownloadProgressState = withContext(Dispatchers.IO) {
        activeInstance = this@MediaDownloadManager
        cancelRequested.set(false)
        val safeTitle = sanitizeFileName(track.title)
        val pipedStatusText = context.getString(R.string.download_piped_fallback_status)
        var activeServerStatus: String? = if (
            forceProxyResolve ||
            serverMode == DownloadServerMode.PROXY_FALLBACK ||
            option.isProxyStream
        ) {
            pipedStatusText
        } else {
            null
        }
        _downloadState.value = DownloadProgressState.Preparing(
            title = track.title,
            serverStatusText = activeServerStatus
        )
        showProgressNotification(
            title = track.title,
            progress = 0,
            indeterminate = true,
            statusText = activeServerStatus ?: context.getString(R.string.download_starting)
        )

        val tempDir = File(context.cacheDir, "aura_dl_tmp").apply { mkdirs() }
        var activeOption = option
        var tempVideo = File(tempDir, "${safeTitle}_${activeOption.resolutionLabel}.${activeOption.fileExtension}")

        try {
            if (forceProxyResolve || serverMode == DownloadServerMode.PROXY_FALLBACK) {
                activeServerStatus = pipedStatusText
                _downloadState.value = DownloadProgressState.Preparing(
                    title = track.title,
                    serverStatusText = pipedStatusText
                )
                val proxyOptions = youTubeRepository.extractAvailableVideoStreams(
                    videoWatchUrl = track.videoWatchUrl,
                    fastMode = false,
                    serverMode = DownloadServerMode.PROXY_FALLBACK,
                    onProxyFallback = {
                        activeServerStatus = pipedStatusText
                        _downloadState.value = DownloadProgressState.Preparing(
                            title = track.title,
                            serverStatusText = pipedStatusText
                        )
                    }
                )
                activeOption = proxyOptions.firstOrNull { it.heightPx == option.heightPx }
                    ?: proxyOptions.firstOrNull()
                    ?: throw IllegalStateException(YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE)
                tempVideo = File(tempDir, "${safeTitle}_${activeOption.resolutionLabel}.${activeOption.fileExtension}")
            }

            val videoProgressCallback: (Int, String) -> Unit = { percent, speedText ->
                _downloadState.value = DownloadProgressState.Downloading(
                    title = track.title,
                    progressPercent = percent,
                    speedText = speedText,
                    serverStatusText = activeServerStatus
                )
                val statusText = if (speedText.isNotBlank()) {
                    "${activeOption.resolutionLabel} (%$percent · $speedText)"
                } else {
                    "${activeOption.resolutionLabel} (%$percent)"
                }
                showProgressNotification(
                    title = track.title,
                    progress = percent,
                    indeterminate = false,
                    statusText = statusText
                )
            }
            try {
                downloadUrlToFile(activeOption.url, tempVideo, videoProgressCallback)
            } catch (dlError: Exception) {
                val msg = dlError.message.orEmpty()
                val isBlocked = msg.contains("403") || msg.contains("Forbidden", ignoreCase = true)
                if (isBlocked && serverMode == DownloadServerMode.AUTO) {
                    Log.w(TAG, "Video indirmede 403 verdi; Piped/Invidious ile yeniden deneniyor...")
                    YouTubeRepository.invalidateCachedStreams(track.videoWatchUrl)
                    runCatching { tempVideo.delete() }
                    activeServerStatus = pipedStatusText
                    _downloadState.value = DownloadProgressState.Preparing(
                        title = track.title,
                        serverStatusText = pipedStatusText
                    )
                    showProgressNotification(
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
                    tempVideo = File(tempDir, "${safeTitle}_${activeOption.resolutionLabel}.${activeOption.fileExtension}")
                    downloadUrlToFile(activeOption.url, tempVideo, videoProgressCallback)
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

            showCompletedNotification(finalName)
            val result = DownloadProgressState.Completed(track.title)
            _downloadState.value = result
            result
        } catch (ce: CancellationException) {
            Log.i(TAG, "MP4 indirme kullanıcı tarafından iptal edildi.")
            cancelNotification()
            _downloadState.value = DownloadProgressState.Idle
            DownloadProgressState.Idle
        } catch (e: Exception) {
            if (cancelRequested.get()) {
                Log.i(TAG, "MP4 indirme iptal edildi (ağ akışı kapatıldı).")
                cancelNotification()
                _downloadState.value = DownloadProgressState.Idle
                return@withContext DownloadProgressState.Idle
            }
            Log.e(TAG, "MP4 indirme hatası: ${e.message}", e)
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
            showFailedNotification(track.title, errorText)
            val failed = DownloadProgressState.Failed(track.title, errorText)
            _downloadState.value = failed
            failed
        } finally {
            runCatching { tempVideo.delete() }
        }
    }

    /**
     * Devam eden indirmeyi veya dönüştürmeyi anında iptal eder, açık ağ bağlantılarını keser ve bildirimi kapatır.
     */
    fun cancelActiveDownload() {
        cancelRequested.set(true)
        val snapshot = activeCalls.toList()
        activeCalls.clear()
        snapshot.forEach { call ->
            runCatching { call.cancel() }
        }
        cancelNotification()
        _downloadState.value = DownloadProgressState.Idle
    }

    private fun checkCancelled() {
        if (cancelRequested.get()) {
            throw CancellationException("Download cancelled by user")
        }
    }

    /**
     * Tamamlanan veya başarısız olan indirme durumunu sıfırlar.
     */
    fun resetDownloadState() {
        _downloadState.value = DownloadProgressState.Idle
    }

    /**
     * OkHttp ile HTTP Range istekleri kullanarak 4 paralel parçada (chunk) veya tekli akışta
     * dosyayı indirir ve anlık indirme hızını (örn. 1.2 MB/s) hesaplayıp bildirir.
     */
    private suspend fun downloadUrlToFile(
        url: String,
        targetFile: File,
        onProgress: (percent: Int, speedText: String) -> Unit
    ) = withContext(Dispatchers.IO) {
        var totalBytes = -1L
        var acceptRanges = false

        // 1. Sunucu boyutu ve Range desteğini kontrol et
        checkCancelled()
        runCatching {
            val headRequest = Request.Builder().url(url).head().build()
            val call = AuraHttpClientProvider.mediaStreamClient.newCall(headRequest)
            activeCalls.add(call)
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
                activeCalls.remove(call)
            }
        }
        checkCancelled()

        // Eğer HEAD ile boyut alınamadıysa, Range: bytes=0-0 ile sorgula
        if (totalBytes <= 0) {
            runCatching {
                val rangeProbe = Request.Builder()
                    .url(url)
                    .header("Range", "bytes=0-0")
                    .build()
                val call = AuraHttpClientProvider.mediaStreamClient.newCall(rangeProbe)
                activeCalls.add(call)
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
                    activeCalls.remove(call)
                }
            }
        }
        checkCancelled()

        // 1 MB'tan büyük ve Range destekleyen içerikler için 4 paralel chunk indirme dene
        val canUseParallel = acceptRanges && totalBytes >= 1024 * 1024L
        val numChunks = if (canUseParallel) 4 else 1

        if (canUseParallel && numChunks > 1) {
            val parallelResult = runCatching {
                downloadParallelChunks(url, targetFile, totalBytes, numChunks, onProgress)
            }
            val err = parallelResult.exceptionOrNull()
            if (err is CancellationException || cancelRequested.get()) {
                throw CancellationException("Download cancelled by user")
            }
            if (err != null) {
                Log.w(TAG, "Paralel chunk indirme uyarısı, tekli akışa geçiliyor: ${err.message}")
            }

            if (parallelResult.isSuccess && targetFile.exists() && targetFile.length() > 0L) {
                return@withContext
            }
        }

        checkCancelled()
        // Yedek / Doğrudan: Tekil akış ile indirme
        downloadSingleStreamToFile(url, targetFile, totalBytes, onProgress)
    }

    /**
     * HTTP Range istekleri ile 4 paralel chunk indirir ve part dosyalarını birleştirir.
     */
    private suspend fun downloadParallelChunks(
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
                    checkCancelled()
                    val request = Request.Builder()
                        .url(url)
                        .header("Range", "bytes=$start-$end")
                        .build()

                    val call = AuraHttpClientProvider.mediaStreamClient.newCall(request)
                    activeCalls.add(call)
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
                                        checkCancelled()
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

                                        if (totalBytes > 0 && !cancelRequested.get()) {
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
                        activeCalls.remove(call)
                    }
                }
            }

            jobs.awaitAll()
            checkCancelled()

            // Tüm parçalar indiğinde tek dosyada birleştir
            FileOutputStream(targetFile).use { output ->
                for (part in partFiles) {
                    checkCancelled()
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
        url: String,
        targetFile: File,
        knownTotalBytes: Long,
        onProgress: (percent: Int, speedText: String) -> Unit
    ) {
        checkCancelled()
        val request = Request.Builder().url(url).build()
        val call = AuraHttpClientProvider.mediaStreamClient.newCall(request)
        activeCalls.add(call)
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
                            checkCancelled()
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

                            if (totalBytes > 0 && !cancelRequested.get()) {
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
                if (!cancelRequested.get()) {
                    onProgress(100, currentSpeedText)
                }
            }
        } finally {
            activeCalls.remove(call)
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
    private fun createCancelDownloadPendingIntent(): PendingIntent {
        val intent = Intent(context, DownloadCancelReceiver::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, 1002, intent, flags)
    }

    /**
     * İndirme ilerleme bildirimini sistem çekmecesinde ve kilit ekranında gösterir.
     */
    private fun showProgressNotification(
        title: String,
        progress: Int,
        indeterminate: Boolean,
        statusText: String? = null
    ) {
        if (!hasNotificationPermission() || cancelRequested.get()) return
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
                createCancelDownloadPendingIntent()
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        runCatching {
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        }
    }

    /**
     * İndirme bittiğinde aynı bildirimi 'İndirildi' başlığıyla günceller;
     * kaydırarak silinebilir (swipe-to-dismiss) ve 3 saniye sonra otomatik kapanır.
     */
    private fun showCompletedNotification(fileName: String) {
        if (!hasNotificationPermission()) return
        runCatching {
            notificationManager.cancel(NOTIFICATION_ID)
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
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        }
    }

    /**
     * İndirme başarısız olduğunda aynı bildirimi hata mesajıyla günceller.
     * Kaydırarak silinebilir veya dokunulduğunda kapanır.
     */
    private fun showFailedNotification(title: String, errorMessage: String) {
        if (!hasNotificationPermission()) return
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(context.getString(R.string.download_failed_title))
            .setContentText(errorMessage)
            .setStyle(NotificationCompat.BigTextStyle().bigText(errorMessage))
            .setProgress(0, 0, false)
            .setOngoing(false) // Kaydırarak silinebilir
            .setAutoCancel(true)
            .setTimeoutAfter(8000L) // 8 saniye sonra otomatik kapanır veya kullanıcı kaydırarak kapatabilir
            .setContentIntent(createOpenAppPendingIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Kilit ekranında görünür
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        runCatching {
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        }
    }

    /**
     * Aktif indirme bildirimini kapatır.
     */
    fun cancelNotification() {
        runCatching {
            notificationManager.cancel(NOTIFICATION_ID)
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
