package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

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
        private const val CHANNEL_ID = "aura_downloads"
        private const val NOTIFICATION_ID = 1001
        private const val SILENT_RMS_THRESHOLD = 0.0005
    }

    private val _downloadState = MutableStateFlow<DownloadProgressState>(DownloadProgressState.Idle)
    val downloadState: StateFlow<DownloadProgressState> = _downloadState.asStateFlow()

    init {
        createNotificationChannel()
    }

    /**
     * Android 8+ için indirme bildirim kanalını oluşturur.
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    /**
     * Seçilen kalitede MP3 indirir, LAME ile dönüştürür, RMS denetler ve Music/Aura klasörüne kaydeder.
     */
    suspend fun downloadAudioAsMp3(
        track: YouTubeTrackResult,
        quality: Mp3Quality
    ): DownloadProgressState = withContext(Dispatchers.IO) {
        val safeTitle = sanitizeFileName(track.title)
        _downloadState.value = DownloadProgressState.Preparing(track.title)
        showProgressNotification(track.title, 0, indeterminate = true)

        val tempDir = File(context.cacheDir, "aura_dl_tmp").apply { mkdirs() }
        var tempSourceFile: File? = null
        var tempMp3File: File? = null

        try {
            val directStream = youTubeRepository.extractDirectAudioStream(
                videoWatchUrl = track.videoWatchUrl,
                targetBitrateKbps = quality.kbps
            )

            tempSourceFile = File(tempDir, "${safeTitle}_${System.currentTimeMillis()}.${directStream.fileExtension}")
            downloadUrlToFile(directStream.url, tempSourceFile) { percent ->
                _downloadState.value = DownloadProgressState.Downloading(track.title, percent)
                showProgressNotification(track.title, percent, indeterminate = false)
            }

            _downloadState.value = DownloadProgressState.Converting(track.title, quality.kbps)
            showProgressNotification(
                context.getString(R.string.download_converting, quality.kbps),
                100,
                indeterminate = true
            )

            tempMp3File = File(tempDir, "$safeTitle.mp3")
            val lameSuccess = LameMp3Encoder.convertToMp3(
                inputFile = tempSourceFile,
                outputMp3File = tempMp3File,
                targetBitrateKbps = quality.kbps
            )

            val mp3SizeValid = lameSuccess && tempMp3File.exists() && tempMp3File.length() > 0L
            val rmsAmplitude = if (mp3SizeValid) {
                AudioRmsAnalyzer.calculateFirst5SecondsRms(
                    context = context,
                    filePath = tempMp3File.absolutePath
                )
            } else {
                0.0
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
            if (savedPath != null) {
                libraryRepository.cacheRmsAmplitude(savedPath, finalRms)
            }
            libraryRepository.cacheRmsAmplitude(finalName, finalRms)

            showCompletedNotification(finalName)
            val result = DownloadProgressState.Completed(track.title, warningMsg)
            _downloadState.value = result
            result
        } catch (e: Exception) {
            val rawMessage = e.localizedMessage ?: e.message ?: "Error"
            val is403 = rawMessage.contains("403", ignoreCase = true) ||
                    rawMessage.contains("Forbidden", ignoreCase = true) ||
                    rawMessage.contains("IP") ||
                    rawMessage == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
            if (is403) {
                Log.w(TAG, "MP3 indirme IP engeli: $rawMessage")
            } else {
                Log.e(TAG, "MP3 indirme hatası: $rawMessage", e)
            }
            val errorText = if (is403) {
                YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
            } else {
                context.getString(R.string.download_failed, rawMessage)
            }
            cancelNotification()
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
        option: VideoResolutionOption
    ): DownloadProgressState = withContext(Dispatchers.IO) {
        val safeTitle = sanitizeFileName(track.title)
        _downloadState.value = DownloadProgressState.Preparing(track.title)
        showProgressNotification(track.title, 0, indeterminate = true)

        val tempDir = File(context.cacheDir, "aura_dl_tmp").apply { mkdirs() }
        val tempVideo = File(tempDir, "${safeTitle}_${option.resolutionLabel}.${option.fileExtension}")

        try {
            downloadUrlToFile(option.url, tempVideo) { percent ->
                _downloadState.value = DownloadProgressState.Downloading(track.title, percent)
                showProgressNotification(track.title, percent, indeterminate = false)
            }

            if (!tempVideo.exists() || tempVideo.length() == 0L) {
                throw IllegalStateException("Boş video dosyası indirildi.")
            }

            val finalName = "${safeTitle}_${option.resolutionLabel}.${option.fileExtension}"
            persistVideoToMoviesAura(tempVideo, finalName, option.mimeType)

            showCompletedNotification(finalName)
            val result = DownloadProgressState.Completed(track.title)
            _downloadState.value = result
            result
        } catch (e: Exception) {
            Log.e(TAG, "MP4 indirme hatası: ${e.message}", e)
            val rawMessage = e.localizedMessage ?: e.message ?: "Error"
            val is403 = rawMessage.contains("403", ignoreCase = true) ||
                    rawMessage.contains("Forbidden", ignoreCase = true) ||
                    rawMessage.contains("IP") ||
                    rawMessage == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
            val errorText = if (is403) {
                YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
            } else {
                context.getString(R.string.download_failed, rawMessage)
            }
            cancelNotification()
            val failed = DownloadProgressState.Failed(track.title, errorText)
            _downloadState.value = failed
            failed
        } finally {
            runCatching { tempVideo.delete() }
        }
    }

    /**
     * Tamamlanan veya başarısız olan indirme durumunu sıfırlar.
     */
    fun resetDownloadState() {
        _downloadState.value = DownloadProgressState.Idle
    }

    /**
     * OkHttp ile URL içeriğini hedef dosyaya indirir ve yüzde ilerlemesini bildirir.
     */
    private fun downloadUrlToFile(
        url: String,
        targetFile: File,
        onProgress: (Int) -> Unit
    ) {
        val request = Request.Builder().url(url).build()
        AuraHttpClientProvider.mediaStreamClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${response.message}")
            }
            val body = response.body ?: throw IllegalStateException("Boş HTTP yanıtı")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            var lastReported = -1

            body.byteStream().use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0) {
                            val percent = ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                            if (percent != lastReported) {
                                lastReported = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.flush()
                }
            }
        }
    }

    /**
     * Ses dosyasını Music/Aura klasörüne kaydeder ve MediaScannerConnection.scanFile() çağırır.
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
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                val filePath = resolvePathFromMediaStore(uri)
                if (!filePath.isNullOrBlank()) {
                    MediaScannerConnection.scanFile(context, arrayOf(filePath), arrayOf(mimeType), null)
                    return filePath
                }
            }
        }

        // Eski Android sürümleri veya yedek doğrudan dosya kaydı
        val targetDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "Aura"
        ).takeIf { it.exists() || it.mkdirs() }
            ?: File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Aura").apply { mkdirs() }

        val destFile = resolveUniqueFile(targetDir, fileName)
        sourceFile.copyTo(destFile, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf(mimeType), null)
        return destFile.absolutePath
    }

    /**
     * Video dosyasını Movies/Aura (yedek Download/Aura) klasörüne kaydeder.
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
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                }
                primaryValues.clear()
                primaryValues.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, primaryValues, null, null)

                val path = resolvePathFromMediaStore(uri)
                if (!path.isNullOrBlank()) {
                    MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
                    return path
                }
            } else {
                // Yedek olarak Download/Aura konumuna yaz
                val downloadValues = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Aura")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val dlUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, downloadValues)
                if (dlUri != null) {
                    resolver.openOutputStream(dlUri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    downloadValues.clear()
                    downloadValues.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(dlUri, downloadValues, null, null)
                    val path = resolvePathFromMediaStore(dlUri)
                    if (!path.isNullOrBlank()) {
                        MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
                        return path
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
            ?: File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Aura").apply { mkdirs() }

        val destFile = resolveUniqueFile(moviesDir, fileName)
        sourceFile.copyTo(destFile, overwrite = true)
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
     * İndirme ilerleme bildirimini gösterir.
     */
    private fun showProgressNotification(title: String, progress: Int, indeterminate: Boolean) {
        if (!hasNotificationPermission()) return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
    }

    /**
     * İndirme bittiğinde "İndirildi" başlığıyla tamamlama bildirimini gösterir.
     */
    private fun showCompletedNotification(fileName: String) {
        if (!hasNotificationPermission()) return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.download_complete_title))
            .setContentText(context.getString(R.string.download_complete_body, fileName))
            .setAutoCancel(true)
            .setProgress(0, 0, false)
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID + 1, builder.build())
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /**
     * Aktif indirme bildirimini kapatır.
     */
    private fun cancelNotification() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /**
     * Android 13+ cihazlarda bildirim izninin verilip verilmediğini kontrol eder.
     */
    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
