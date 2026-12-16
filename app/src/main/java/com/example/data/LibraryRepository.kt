package com.example.data

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hem MediaStore hem de doğrudan klasör taraması (FileProvider content:// veya file://) ile kütüphaneyi okuyan depo.
 */
class LibraryRepository(private val context: Context) {

    companion object {
        private const val TAG = "LibraryRepository"
        private const val RMS_PREFS = "aura_rms_cache"
    }

    private val rmsPrefs = context.getSharedPreferences(RMS_PREFS, Context.MODE_PRIVATE)

    /**
     * İndirilen ses ve video dosyalarını MediaStore ve doğrudan Aura klasörlerinden tarar.
     */
    suspend fun loadLibraryMedia(): List<DownloadedMediaItem> = withContext(Dispatchers.IO) {
        val itemsByKey = linkedMapOf<String, DownloadedMediaItem>()

        // 1. MediaStore Audio sorgusu
        queryMediaStoreAudio(itemsByKey)
        // 2. MediaStore Video sorgusu
        queryMediaStoreVideo(itemsByKey)

        // 3. Doğrudan klasör taraması (Music/Aura, Movies/Aura, Download/Aura ve uygulama dizinleri)
        val audioDirs = listOfNotNull(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Aura"),
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, "Aura") }
        )
        audioDirs.forEach { dir ->
            scanDirectory(dir, MediaType.AUDIO, itemsByKey)
        }

        val videoDirs = listOfNotNull(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Aura"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Aura"),
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let { File(it, "Aura") }
        )
        videoDirs.forEach { dir ->
            scanDirectory(dir, MediaType.VIDEO, itemsByKey)
        }

        itemsByKey.values.sortedByDescending { item ->
            File(item.filePath).takeIf { it.exists() }?.lastModified() ?: 0L
        }
    }

    /**
     * İndirilen bir parça için ilk 5 saniyelik RMS genliğini önbelleğe kaydeder.
     */
    fun cacheRmsAmplitude(key: String, rms: Double) {
        rmsPrefs.edit().putFloat(key, rms.toFloat()).apply()
    }

    /**
     * Önbellekte varsa kayıtlı RMS genliğini döner; yoksa ses dosyasının ilk 5 saniyesinden hesaplar.
     */
    suspend fun getOrComputeRms(item: DownloadedMediaItem): Double? = withContext(Dispatchers.IO) {
        if (item.mediaType != MediaType.AUDIO) return@withContext null

        val cachedByPath = if (rmsPrefs.contains(item.filePath)) {
            rmsPrefs.getFloat(item.filePath, -1f).takeIf { it >= 0f }?.toDouble()
        } else null
        if (cachedByPath != null) return@withContext cachedByPath

        val cachedByName = if (rmsPrefs.contains(item.displayName)) {
            rmsPrefs.getFloat(item.displayName, -1f).takeIf { it >= 0f }?.toDouble()
        } else null
        if (cachedByName != null) return@withContext cachedByName

        val computed = AudioRmsAnalyzer.calculateFirst5SecondsRms(
            context = context,
            filePath = item.filePath,
            contentUri = item.contentUri
        )
        cacheRmsAmplitude(item.filePath, computed)
        cacheRmsAmplitude(item.displayName, computed)
        computed
    }

    /**
     * İndirilen MP3/MP4 dosyasını cihaz depolamasından (Music/Aura/ veya Movies/Aura/) siler,
     * varsa eşlik eden kapak/RMS önbelleğini ve MediaStore kaydını temizler,
     * ardından MediaStore'u güncellemek için MediaScannerConnection.scanFile() çağırır.
     */
    suspend fun deleteMediaItem(item: DownloadedMediaItem): Boolean = withContext(Dispatchers.IO) {
        val rawPath = item.filePath.trim()
        val hasLocalPath = rawPath.isNotBlank() && !rawPath.startsWith("content://")
        var deleted = false

        // 1. Doğrudan dosya sisteminden MP3/MP4 dosyasını ve yan kapak görselini sil
        if (hasLocalPath) {
            val targetFile = File(rawPath)
            if (targetFile.exists()) {
                deleted = runCatching { targetFile.delete() }.getOrDefault(false)
            }
            val baseName = targetFile.nameWithoutExtension.trim()
            if (baseName.isNotBlank()) {
                targetFile.parentFile?.let { parent ->
                    val siblingArt = File(parent, "$baseName.jpg")
                    if (siblingArt.exists()) {
                        runCatching { siblingArt.delete() }
                    }
                }
                val internalArt = File(File(context.filesDir, "aura_artwork"), "$baseName.jpg")
                if (internalArt.exists()) {
                    runCatching { internalArt.delete() }
                }
            }
        }

        // 2. RMS önbellek kayıtlarını temizle
        runCatching {
            rmsPrefs.edit()
                .remove(item.filePath)
                .remove(item.displayName)
                .apply()
        }

        // 3. MediaStore kaydını sil (Android 10+ MediaStore sahip dosyalar dahil)
        val mediaStoreUri: Uri? = when {
            item.id.startsWith("ms_a_") -> item.id.removePrefix("ms_a_").toLongOrNull()?.let { idLong ->
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, idLong)
            }
            item.id.startsWith("ms_v_") -> item.id.removePrefix("ms_v_").toLongOrNull()?.let { idLong ->
                ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, idLong)
            }
            rawPath.startsWith("content://") -> runCatching { Uri.parse(rawPath) }.getOrNull()
            else -> null
        }

        if (mediaStoreUri != null) {
            val rowsDeleted = runCatching {
                context.contentResolver.delete(mediaStoreUri, null, null)
            }.getOrDefault(0)
            if (rowsDeleted > 0) deleted = true
        } else if (hasLocalPath) {
            val tableUri = if (item.mediaType == MediaType.VIDEO) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            @Suppress("DEPRECATION")
            val rowsDeleted = runCatching {
                context.contentResolver.delete(
                    tableUri,
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(rawPath)
                )
            }.getOrDefault(0)
            if (rowsDeleted > 0) deleted = true
        }

        // 4. MediaStore indeksini güncellemek için MediaScannerConnection.scanFile() çağır
        if (hasLocalPath) {
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(rawPath),
                    null,
                    null
                )
            }
            deleted || !File(rawPath).exists()
        } else {
            deleted
        }
    }

    /**
     * Cihazdaki TÜM ses dosyalarını MediaStore.Audio.Media.EXTERNAL_CONTENT_URI üzerinden tarar
     * (başka uygulamalarla indirilen müzikler dahil) ve albüm kapağı URI'sini çözümler.
     */
    @Suppress("DEPRECATION")
    private fun queryMediaStoreAudio(target: MutableMap<String, DownloadedMediaItem>) {
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.Audio.Media.RELATIVE_PATH)
        }

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection.toTypedArray(),
                "${MediaStore.Audio.Media.SIZE} > 0",
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val dateAddedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val id = cursor.getLong(idCol)
                    val rawDisplayName = cursor.getString(nameCol).orEmpty()
                    val titleVal = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else ""
                    val name = rawDisplayName.ifBlank { titleVal.ifBlank { "audio_$id" } }
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty().trim() else ""
                    val artist = rawArtist.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else -1L
                    val size = cursor.getLong(sizeCol)
                    val dur = cursor.getLong(durCol)
                    val mime = cursor.getString(mimeCol) ?: "audio/mpeg"
                    val mediaUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val fileObj = path.takeIf { it.isNotBlank() }?.let { File(it) }
                    val fileUri = fileObj?.takeIf { it.exists() }?.let { Uri.fromFile(it) }
                    val providerUri = fileObj?.takeIf { it.exists() }?.let { toFileProviderUri(it) }
                    val modMs = fileObj?.takeIf { it.exists() }?.lastModified()
                        ?: if (dateAddedCol >= 0) cursor.getLong(dateAddedCol) * 1000L else 0L

                    val artwork = resolveArtworkUri(
                        mediaFile = fileObj,
                        displayName = name,
                        albumId = albumId
                    )

                    val key = path.ifBlank { "ms_a_$id" }
                    target[key] = DownloadedMediaItem(
                        id = "ms_a_$id",
                        displayName = name,
                        filePath = path.ifBlank { mediaUri.toString() },
                        sizeBytes = size,
                        durationMs = dur,
                        mediaType = MediaType.AUDIO,
                        mimeType = mime,
                        contentUri = providerUri ?: mediaUri,
                        fileUri = fileUri,
                        rmsAmplitude = rmsPrefs.getFloat(key, -1f).takeIf { it >= 0f }?.toDouble(),
                        lastModifiedMs = modMs,
                        artistName = artist,
                        artworkUri = artwork
                    )
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "MediaStore audio sorgusu başarısız: ${err.message}")
        }
    }

    /**
     * MediaStore video tablosundan Aura klasöründeki videoları sorgular.
     */
    @Suppress("DEPRECATION")
    private fun queryMediaStoreVideo(target: MutableMap<String, DownloadedMediaItem>) {
        val projection = mutableListOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.Video.Media.RELATIVE_PATH)
        }

        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection.toTypedArray(),
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val dateAddedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                    if (!path.contains("/Aura/") && !rel.contains("Aura", ignoreCase = true)) continue

                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol).orEmpty()
                    val size = cursor.getLong(sizeCol)
                    val dur = cursor.getLong(durCol)
                    val mime = cursor.getString(mimeCol) ?: "video/mp4"
                    val mediaUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val fileObj = path.takeIf { it.isNotBlank() }?.let { File(it) }
                    val fileUri = fileObj?.takeIf { it.exists() }?.let { Uri.fromFile(it) }
                    val providerUri = fileObj?.takeIf { it.exists() }?.let { toFileProviderUri(it) }
                    val modMs = fileObj?.takeIf { it.exists() }?.lastModified()
                        ?: if (dateAddedCol >= 0) cursor.getLong(dateAddedCol) * 1000L else 0L

                    val key = path.ifBlank { "ms_v_$id" }
                    target[key] = DownloadedMediaItem(
                        id = "ms_v_$id",
                        displayName = name,
                        filePath = path.ifBlank { mediaUri.toString() },
                        sizeBytes = size,
                        durationMs = dur,
                        mediaType = MediaType.VIDEO,
                        mimeType = mime,
                        contentUri = providerUri ?: mediaUri,
                        fileUri = fileUri,
                        lastModifiedMs = modMs,
                        artworkUri = resolveArtworkUri(fileObj, name, -1L)
                    )
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "MediaStore video sorgusu başarısız: ${err.message}")
        }
    }

    /**
     * Doğrudan dosya sistemindeki klasörü tarar ve FileProvider content:// + Uri.fromFile() URIs üretir.
     */
    private fun scanDirectory(
        dir: File,
        defaultType: MediaType,
        target: MutableMap<String, DownloadedMediaItem>
    ) {
        if (!dir.exists() || !dir.isDirectory) return
        val files = dir.listFiles() ?: return

        for (file in files) {
            if (!file.isFile || file.length() == 0L) continue
            val ext = file.extension.lowercase()
            val mediaType = when (ext) {
                "mp3", "m4a", "webm", "ogg", "aac", "wav", "flac" -> MediaType.AUDIO
                "mp4", "mkv", "mov" -> MediaType.VIDEO
                else -> continue
            }
            if (mediaType != defaultType && defaultType == MediaType.AUDIO && ext == "mp4") continue

            val key = file.absolutePath
            if (target.containsKey(key)) continue

            val durationMs = readDurationMs(file.absolutePath)
            val mime = when (ext) {
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "webm" -> "audio/webm"
                "wav" -> "audio/wav"
                "flac" -> "audio/flac"
                "mp4" -> "video/mp4"
                else -> if (mediaType == MediaType.AUDIO) "audio/*" else "video/*"
            }

            target[key] = DownloadedMediaItem(
                id = "dir_${file.absolutePath.hashCode()}",
                displayName = file.name,
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                durationMs = durationMs,
                mediaType = mediaType,
                mimeType = mime,
                contentUri = toFileProviderUri(file),
                fileUri = Uri.fromFile(file),
                rmsAmplitude = if (mediaType == MediaType.AUDIO) {
                    rmsPrefs.getFloat(key, -1f).takeIf { it >= 0f }?.toDouble()
                } else null,
                lastModifiedMs = file.lastModified(),
                artworkUri = resolveArtworkUri(file, file.name, -1L)
            )
        }
    }

    /**
     * Yerel albüm kapağını önce yan [dosya].jpg, ardından uygulama içi aura_artwork/[dosya].jpg,
     * son olarak MediaStore albumart URI üzerinden çözümler.
     */
    private fun resolveArtworkUri(
        mediaFile: File?,
        displayName: String,
        albumId: Long
    ): String? {
        val baseName = (mediaFile?.nameWithoutExtension ?: displayName.substringBeforeLast('.')).trim()
        if (baseName.isNotBlank()) {
            val sibling = mediaFile?.parentFile?.let { File(it, "$baseName.jpg") }
            if (sibling != null && sibling.exists() && sibling.length() > 0L) {
                return Uri.fromFile(sibling).toString()
            }
            val internalArt = File(File(context.filesDir, "aura_artwork"), "$baseName.jpg")
            if (internalArt.exists() && internalArt.length() > 0L) {
                return Uri.fromFile(internalArt).toString()
            }
        }
        if (albumId > 0L) {
            return ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"),
                albumId
            ).toString()
        }
        return null
    }

    /**
     * Dosya için FileProvider content:// URI üretir; başarısız olursa Uri.fromFile() döner.
     */
    private fun toFileProviderUri(file: File): Uri {
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrElse {
            Uri.fromFile(file)
        }
    }

    /**
     * MediaMetadataRetriever ile yerel medya dosyasının süresini milisaniye cinsinden okur.
     */
    private fun readDurationMs(filePath: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
