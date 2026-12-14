package com.example.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.R
import com.example.data.AudioRmsAnalyzer
import com.example.data.AuraHttpClientProvider
import com.example.data.AuraTrackRef
import com.example.data.DownloadedMediaItem
import com.example.data.UriSchemeMode
import com.example.data.YouTubeTrackResult
import com.example.data.toTrackRef
import com.example.tile.AuraQuickSettingsTileService
import com.example.widget.AuraWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Aktif ses oynatımının nereden başlatıldığını belirtir.
 */
enum class PlaybackSourceType {
    NONE,
    PREVIEW,
    LIBRARY,
    FAVORITES,
    PLAYLIST,
    TEST_TONE
}

/**
 * Arama ekranındaki anlık ses önizleme durumunu temsil eder.
 */
data class PreviewPlayerState(
    val activeTrack: YouTubeTrackResult? = null,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false
)

/**
 * Kütüphane ses oynatıcısının durumunu temsil eder.
 */
data class LibraryPlayerState(
    val activeItem: DownloadedMediaItem? = null,
    val isPlaying: Boolean = false,
    val isTestTonePlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * Mini oynatıcı ve Tam Ekran Şimdi Çalıyor ekranı için birleşik oynatma, kuyruk, karıştırma ve tekrar durumu.
 */
data class NowPlayingState(
    val activeTrack: AuraTrackRef? = null,
    val queue: List<AuraTrackRef> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val sourceType: PlaybackSourceType = PlaybackSourceType.NONE,
    val isTestTone: Boolean = false,
    val isRestoredSession: Boolean = false
)

/**
 * Önizleme ExoPlayer (OkHttp akış) ve Kütüphane ExoPlayer (tam kuyruk, yerel ses/video, shuffle/repeat ve test tonu) yöneticisi.
 */
class AuraPlayerController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    companion object {
        private const val TAG = "AuraPlayerController"
    }

    private val _previewState = MutableStateFlow(PreviewPlayerState())
    val previewState: StateFlow<PreviewPlayerState> = _previewState.asStateFlow()

    private val _libraryState = MutableStateFlow(LibraryPlayerState())
    val libraryState: StateFlow<LibraryPlayerState> = _libraryState.asStateFlow()

    private val _nowPlayingState = MutableStateFlow(NowPlayingState())
    val nowPlayingState: StateFlow<NowPlayingState> = _nowPlayingState.asStateFlow()

    private val _errorMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val errorMessages: SharedFlow<String> = _errorMessages.asSharedFlow()

    private var positionTickerJob: Job? = null
    private var usingPreviewPlayer: Boolean = false
    private var activeLibraryQueueItems: List<DownloadedMediaItem> = emptyList()
    private val unplayedRemoteIndices = mutableListOf<Int>()
    private val previewStreamUrls = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var pendingPreviewInitialPositionMs: Long = 0L

    val equalizerManager = AuraEqualizerManager()
    val volumeNormalizer = AuraVolumeNormalizer()

    /**
     * Önizlenen veya dinlenen parçanın çalışan doğrudan akış bağlantısını döndürür.
     */
    fun getCurrentPreviewStreamUrl(watchUrl: String): String? {
        val direct = previewStreamUrls[watchUrl]
        if (!direct.isNullOrBlank()) return direct
        val videoId = com.example.data.YouTubeRepository.extractYouTubeVideoId(watchUrl) ?: return null
        return previewStreamUrls[videoId]
    }

    /**
     * Uzak akış veya karma kuyrukta sıradaki parçaya geçilmesi gerektiğinde ViewModel tarafından atanır.
     */
    var onQueueTrackSwitchRequested: ((track: AuraTrackRef, index: Int, queue: List<AuraTrackRef>, sourceType: PlaybackSourceType) -> Unit)? = null

    /**
     * Uygulama yeniden açıldığında geri yüklenen son çalan parçada Oynat tuşuna basıldığında ViewModel tarafından atanır.
     */
    var onResumeRestoredTrackRequested: ((NowPlayingState) -> Unit)? = null

    init {
        AuraPlaybackBridge.attachController(this)
    }

    /**
     * Şu anda aktif olan ExoPlayer örneğini (önizleme veya kütüphane) döndürür.
     */
    fun currentActivePlayer(): ExoPlayer = if (usingPreviewPlayer) previewPlayer else libraryPlayer

    /**
     * Aktif oynatıcının veya geri yüklenen oturumun milisaniye cinsinden kesin konumunu döndürür.
     */
    fun currentExactPositionMs(): Long {
        val currentState = _nowPlayingState.value
        if (currentState.isRestoredSession) {
            return currentState.positionMs.coerceAtLeast(0L)
        }
        val activePlayer = currentActivePlayer()
        val state = activePlayer.playbackState
        return if (state != Player.STATE_IDLE && state != Player.STATE_ENDED) {
            activePlayer.currentPosition.coerceAtLeast(0L)
        } else {
            currentState.positionMs.coerceAtLeast(0L)
        }
    }

    /**
     * Ana ekran widget'ını mevcut oynatma durumuyla senkronize eder.
     */
    private fun syncWidgetState() {
        runCatching {
            AuraWidgetProvider.updateFromState(context, _nowPlayingState.value)
        }
        AuraQuickSettingsTileService.requestTileUpdate(context)
    }

    private val musicAudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    /**
     * YouTube başlıklarına uyumlu OkHttpDataSource ile yapılandırılmış Önizleme ExoPlayer örneği.
     */
    @OptIn(UnstableApi::class)
    val previewPlayer: ExoPlayer by lazy {
        val dataSourceFactory = OkHttpDataSource.Factory(AuraHttpClientProvider.mediaStreamClient)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(musicAudioAttributes, true)
            .build().apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val buffering = playbackState == Player.STATE_BUFFERING
                        if (playbackState == Player.STATE_ENDED) {
                            handlePreviewTrackEnded()
                        } else {
                            if (playbackState == Player.STATE_READY && pendingPreviewInitialPositionMs > 0L) {
                                val targetSeek = pendingPreviewInitialPositionMs
                                pendingPreviewInitialPositionMs = 0L
                                seekTo(targetSeek)
                            }
                            val dur = if (playbackState == Player.STATE_READY) {
                                duration.coerceAtLeast(_nowPlayingState.value.durationMs)
                            } else {
                                _nowPlayingState.value.durationMs
                            }
                            _previewState.value = _previewState.value.copy(
                                isBuffering = buffering,
                                isPlaying = isPlaying
                            )
                            if (usingPreviewPlayer) {
                                _nowPlayingState.value = _nowPlayingState.value.copy(
                                    isBuffering = buffering,
                                    isPlaying = isPlaying,
                                    durationMs = dur
                                )
                            }
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _previewState.value = _previewState.value.copy(isPlaying = isPlaying)
                        if (usingPreviewPlayer) {
                            val exactPos = if (!isPlaying && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED) {
                                currentPosition.coerceAtLeast(0L)
                            } else {
                                _nowPlayingState.value.positionMs
                            }
                            _nowPlayingState.value = _nowPlayingState.value.copy(
                                isPlaying = isPlaying,
                                positionMs = exactPos
                            )
                            syncWidgetState()
                            if (isPlaying) {
                                equalizerManager.attachToAudioSession(audioSessionId)
                                volumeNormalizer.updateGainForTrackRms(null)
                                volumeNormalizer.attachToAudioSession(audioSessionId)
                                startPositionTicker()
                            } else {
                                stopPositionTicker()
                            }
                        }
                    }

                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        if (usingPreviewPlayer) {
                            equalizerManager.attachToAudioSession(audioSessionId)
                            volumeNormalizer.updateGainForTrackRms(null)
                            volumeNormalizer.attachToAudioSession(audioSessionId)
                        }
                    }

                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        Log.i(TAG, "previewPlayer onShuffleModeEnabledChanged: shuffleModeEnabled=$shuffleModeEnabled, repeatMode=$repeatMode")
                    }

                    override fun onRepeatModeChanged(repeatMode: Int) {
                        Log.i(TAG, "previewPlayer onRepeatModeChanged: shuffleModeEnabled=$shuffleModeEnabled, repeatMode=$repeatMode")
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.e(TAG, "Önizleme ExoPlayer hatası: ${error.errorCodeName} - ${error.message}", error)
                        _previewState.value = PreviewPlayerState()
                        if (usingPreviewPlayer) {
                            stopPositionTicker()
                            _nowPlayingState.value = _nowPlayingState.value.copy(
                                isPlaying = false,
                                isBuffering = false
                            )
                        }
                        val msg = "Önizleme oynatma hatası: ${error.localizedMessage ?: error.errorCodeName}"
                        _errorMessages.tryEmit(msg)
                    }
                })
            }
    }

    /**
     * Kütüphane medya dosyaları (MP3/MP4), çalma listesi kuyrukları ve 440Hz test tonu için Media3 ExoPlayer örneği.
     */
    val libraryPlayer: ExoPlayer by lazy {
        ExoPlayer.Builder(context)
            .setAudioAttributes(musicAudioAttributes, true)
            .build().apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        val buffering = playbackState == Player.STATE_BUFFERING
                        if (playbackState == Player.STATE_ENDED) {
                            _libraryState.value = _libraryState.value.copy(
                                isPlaying = false,
                                isTestTonePlaying = false,
                                positionMs = 0L
                            )
                            if (!usingPreviewPlayer) {
                                stopPositionTicker()
                                _nowPlayingState.value = _nowPlayingState.value.copy(
                                    isPlaying = false,
                                    isBuffering = false,
                                    positionMs = 0L
                                )
                            }
                        } else if (playbackState == Player.STATE_READY) {
                            val dur = duration.coerceAtLeast(_nowPlayingState.value.durationMs)
                            _libraryState.value = _libraryState.value.copy(
                                durationMs = duration.coerceAtLeast(0L)
                            )
                            if (!usingPreviewPlayer) {
                                _nowPlayingState.value = _nowPlayingState.value.copy(
                                    isBuffering = false,
                                    durationMs = dur
                                )
                            }
                        } else if (!usingPreviewPlayer) {
                            _nowPlayingState.value = _nowPlayingState.value.copy(isBuffering = buffering)
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (usingPreviewPlayer) return
                        val idx = currentMediaItemIndex
                        val queue = _nowPlayingState.value.queue
                        val newTrack = queue.getOrNull(idx)
                        if (newTrack != null) {
                            val matchedItem = activeLibraryQueueItems.firstOrNull {
                                it.filePath == newTrack.localFilePath || it.id == newTrack.key
                            }
                            _libraryState.value = _libraryState.value.copy(
                                activeItem = matchedItem ?: _libraryState.value.activeItem,
                                positionMs = 0L,
                                durationMs = duration.coerceAtLeast(newTrack.durationMs)
                            )
                            volumeNormalizer.updateGainForTrackRms(matchedItem?.rmsAmplitude)
                            _nowPlayingState.value = _nowPlayingState.value.copy(
                                activeTrack = newTrack,
                                currentIndex = idx,
                                positionMs = 0L,
                                durationMs = duration.coerceAtLeast(newTrack.durationMs)
                            )
                            Log.i(TAG, "Kuyruk geçişi -> index=$idx, track=${newTrack.title}, shuffle=$shuffleModeEnabled, repeat=$repeatMode")
                            syncWidgetState()
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        val exactPos = if (!isPlaying && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED) {
                            currentPosition.coerceAtLeast(0L)
                        } else {
                            _nowPlayingState.value.positionMs
                        }
                        _libraryState.value = _libraryState.value.copy(
                            isPlaying = isPlaying,
                            positionMs = if (!isPlaying && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED) exactPos else _libraryState.value.positionMs
                        )
                        if (!usingPreviewPlayer) {
                            _nowPlayingState.value = _nowPlayingState.value.copy(
                                isPlaying = isPlaying,
                                positionMs = exactPos
                            )
                            syncWidgetState()
                            if (isPlaying) {
                                equalizerManager.attachToAudioSession(audioSessionId)
                                volumeNormalizer.updateGainForTrackRms(_libraryState.value.activeItem?.rmsAmplitude)
                                volumeNormalizer.attachToAudioSession(audioSessionId)
                                startPositionTicker()
                            } else {
                                stopPositionTicker()
                            }
                        }
                    }

                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        if (!usingPreviewPlayer) {
                            equalizerManager.attachToAudioSession(audioSessionId)
                            volumeNormalizer.updateGainForTrackRms(_libraryState.value.activeItem?.rmsAmplitude)
                            volumeNormalizer.attachToAudioSession(audioSessionId)
                        }
                    }

                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        Log.i(TAG, "libraryPlayer onShuffleModeEnabledChanged: shuffleModeEnabled=$shuffleModeEnabled, repeatMode=$repeatMode")
                    }

                    override fun onRepeatModeChanged(repeatMode: Int) {
                        Log.i(TAG, "libraryPlayer onRepeatModeChanged: shuffleModeEnabled=$shuffleModeEnabled, repeatMode=$repeatMode")
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.e(TAG, "Kütüphane ExoPlayer hatası: ${error.errorCodeName} - ${error.message}", error)
                        stopPositionTicker()
                        if (!usingPreviewPlayer) {
                            _nowPlayingState.value = _nowPlayingState.value.copy(
                                isPlaying = false,
                                isBuffering = false
                            )
                        }
                        val msg = context.getString(
                            R.string.player_error,
                            error.localizedMessage ?: error.errorCodeName
                        )
                        _errorMessages.tryEmit(msg)
                    }
                })
            }
    }

    /**
     * Arama veya uzak kuyruktan gelen ses akışı URL'sini indirip kaydetmeden önizler / oynatır.
     */
    fun startPreviewStream(
        track: YouTubeTrackResult,
        directStreamUrl: String?,
        queue: List<AuraTrackRef>? = null,
        queueIndex: Int = 0,
        sourceType: PlaybackSourceType = PlaybackSourceType.PREVIEW,
        initialPositionMs: Long = 0L
    ) {
        if (directStreamUrl.isNullOrBlank()) {
            val errMsg = "Akış URL'si boş veya geçersiz olduğu için oynatılamıyor."
            Log.e(TAG, errMsg)
            _previewState.value = PreviewPlayerState()
            _errorMessages.tryEmit(errMsg)
            return
        }

        Log.i(TAG, "ExoPlayer'a gönderilen akış URL (ilk 100 karakter): ${directStreamUrl.take(100)}")

        // İndirme işleminde tekrar kullanabilmek için çalışan önizleme akış URL'sini kaydet
        previewStreamUrls[track.videoWatchUrl] = directStreamUrl
        val videoId = com.example.data.YouTubeRepository.extractYouTubeVideoId(track.videoWatchUrl)
        if (videoId != null) {
            previewStreamUrls[videoId] = directStreamUrl
        }

        stopLibraryPlayback(clearNowPlaying = false)
        usingPreviewPlayer = true
        pendingPreviewInitialPositionMs = initialPositionMs.coerceAtLeast(0L)

        previewPlayer.stop()
        previewPlayer.clearMediaItems()

        val currentShuffle = _nowPlayingState.value.shuffleEnabled
        val currentRepeat = _nowPlayingState.value.repeatMode
        previewPlayer.shuffleModeEnabled = currentShuffle
        previewPlayer.repeatMode = currentRepeat

        val activeRef = track.toTrackRef()
        val resolvedQueue = queue?.takeIf { it.isNotEmpty() } ?: listOf(activeRef)
        val resolvedIndex = queueIndex.coerceIn(0, resolvedQueue.lastIndex)
        refreshRemoteUnplayedPool(resolvedQueue.size, resolvedIndex)

        _previewState.value = PreviewPlayerState(
            activeTrack = track,
            isBuffering = true,
            isPlaying = false
        )
        _nowPlayingState.value = _nowPlayingState.value.copy(
            activeTrack = activeRef,
            queue = resolvedQueue,
            currentIndex = resolvedIndex,
            isPlaying = false,
            isBuffering = true,
            positionMs = pendingPreviewInitialPositionMs,
            durationMs = (track.durationSeconds * 1000L).coerceAtLeast(0L),
            sourceType = sourceType,
            isTestTone = false,
            isRestoredSession = false
        )

        val artworkUri = track.thumbnailUrl.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val previewMediaItem = MediaItem.Builder()
            .setMediaId(track.videoWatchUrl)
            .setUri(directStreamUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.channelName)
                    .apply { if (artworkUri != null) setArtworkUri(artworkUri) }
                    .build()
            )
            .build()

        AuraPlaybackBridge.ensureSessionConnected(context)
        AuraPlaybackBridge.notifyActivePlayerChanged(previewPlayer)
        syncWidgetState()

        previewPlayer.setMediaItem(previewMediaItem)
        previewPlayer.volume = 1.0f
        previewPlayer.prepare()
        previewPlayer.playWhenReady = true
    }

    /**
     * Uzak ses akışı yüklenirken bekleme durumunu gösterir.
     */
    fun setPreviewLoading(
        track: YouTubeTrackResult,
        queue: List<AuraTrackRef>? = null,
        queueIndex: Int = 0,
        sourceType: PlaybackSourceType = PlaybackSourceType.PREVIEW,
        initialPositionMs: Long = 0L
    ) {
        stopLibraryPlayback(clearNowPlaying = false)
        usingPreviewPlayer = true
        previewPlayer.stop()

        val activeRef = track.toTrackRef()
        val resolvedQueue = queue?.takeIf { it.isNotEmpty() } ?: listOf(activeRef)
        val resolvedIndex = queueIndex.coerceIn(0, resolvedQueue.lastIndex)

        _previewState.value = PreviewPlayerState(
            activeTrack = track,
            isBuffering = true,
            isPlaying = false
        )
        _nowPlayingState.value = _nowPlayingState.value.copy(
            activeTrack = activeRef,
            queue = resolvedQueue,
            currentIndex = resolvedIndex,
            isPlaying = false,
            isBuffering = true,
            positionMs = initialPositionMs.coerceAtLeast(0L),
            durationMs = (track.durationSeconds * 1000L).coerceAtLeast(0L),
            sourceType = sourceType,
            isTestTone = false,
            isRestoredSession = false
        )
    }

    /**
     * Önizleme çözümleme hatasını tam yığın iziyle loglar, Türkçe snackbar bildirir ve durumu temizler.
     */
    fun reportPreviewError(message: String, throwable: Throwable? = null) {
        if (message.startsWith("YouTube bu cihazın")) {
            Log.w(TAG, "Önizleme engellendi: $message")
        } else if (throwable != null) {
            Log.e(TAG, "Önizleme hatası: $message", throwable)
        } else {
            Log.e(TAG, "Önizleme hatası: $message")
        }
        _previewState.value = PreviewPlayerState()
        if (usingPreviewPlayer) {
            stopPositionTicker()
            _nowPlayingState.value = NowPlayingState(
                shuffleEnabled = _nowPlayingState.value.shuffleEnabled,
                repeatMode = _nowPlayingState.value.repeatMode
            )
            usingPreviewPlayer = false
        }
        val displayMsg = if (message.startsWith("YouTube bu cihazın")) {
            message
        } else {
            "Önizleme başlatılamadı: $message"
        }
        _errorMessages.tryEmit(displayMsg)
    }

    /**
     * Aktif önizlemeyi oynat/duraklat arasında değiştirir.
     */
    fun togglePreviewPlayPause() {
        if (previewPlayer.isPlaying) {
            previewPlayer.pause()
        } else {
            if (previewPlayer.playbackState == Player.STATE_ENDED) {
                previewPlayer.seekTo(0L)
            }
            previewPlayer.volume = 1.0f
            previewPlayer.playWhenReady = true
            previewPlayer.play()
        }
    }

    /**
     * Aktif ses önizlemesini tamamen durdurur.
     */
    fun stopPreview(clearNowPlaying: Boolean = true) {
        runCatching {
            previewPlayer.stop()
            previewPlayer.clearMediaItems()
        }
        _previewState.value = PreviewPlayerState()
        if (clearNowPlaying && usingPreviewPlayer) {
            stopPositionTicker()
            usingPreviewPlayer = false
            _nowPlayingState.value = NowPlayingState(
                shuffleEnabled = _nowPlayingState.value.shuffleEnabled,
                repeatMode = _nowPlayingState.value.repeatMode
            )
        }
    }

    /**
     * Yerel ses kuyruğunu (Kütüphane, Favoriler veya Çalma Listesi) ExoPlayer MediaItem listesiyle başlatır.
     * Karıştırma (shuffleModeEnabled) ve tekrar (repeatMode) doğrudan ExoPlayer'a yüklenir.
     */
    fun playLocalAudioQueue(
        queue: List<AuraTrackRef>,
        libraryItems: List<DownloadedMediaItem>,
        startIndex: Int,
        uriSchemeMode: UriSchemeMode,
        sourceType: PlaybackSourceType,
        forceShuffle: Boolean? = null,
        initialPositionMs: Long = 0L
    ) {
        if (queue.isEmpty()) return
        val clampedStart = startIndex.coerceIn(0, queue.lastIndex)
        val matchedPairs = queue.mapNotNull { ref ->
            val item = libraryItems.firstOrNull {
                it.filePath == ref.localFilePath || it.id == ref.key
            } ?: return@mapNotNull null
            val uri = resolvePlayableUri(item, uriSchemeMode) ?: return@mapNotNull null
            val artUri = ref.thumbnailUrl.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val mediaItem = MediaItem.Builder()
                .setMediaId(ref.key)
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(ref.title)
                        .setArtist(ref.channelName)
                        .apply { if (artUri != null) setArtworkUri(artUri) }
                        .build()
                )
                .build()
            Triple(ref, item, mediaItem)
        }

        if (matchedPairs.isEmpty()) {
            _errorMessages.tryEmit(context.getString(R.string.player_error, "URI not available"))
            return
        }

        stopPreview(clearNowPlaying = false)
        usingPreviewPlayer = false
        activeLibraryQueueItems = matchedPairs.map { it.second }

        val targetRef = queue[clampedStart]
        val startMediaIdx = matchedPairs.indexOfFirst { it.first.key == targetRef.key }
            .takeIf { it >= 0 } ?: 0

        val effectiveShuffle = forceShuffle ?: _nowPlayingState.value.shuffleEnabled
        val effectiveRepeat = _nowPlayingState.value.repeatMode
        val safeInitialPos = initialPositionMs.coerceAtLeast(0L)

        libraryPlayer.stop()
        libraryPlayer.clearMediaItems()
        libraryPlayer.setMediaItems(matchedPairs.map { it.third }, startMediaIdx, safeInitialPos)
        libraryPlayer.shuffleModeEnabled = effectiveShuffle
        libraryPlayer.repeatMode = effectiveRepeat

        Log.i(
            TAG,
            "ExoPlayer yerel kuyruk yüklendi -> count=${matchedPairs.size}, start=$startMediaIdx, pos=$safeInitialPos, shuffleModeEnabled=$effectiveShuffle, repeatMode=$effectiveRepeat"
        )

        val activeItem = matchedPairs[startMediaIdx].second
        val activeRef = matchedPairs[startMediaIdx].first
        _libraryState.value = LibraryPlayerState(
            activeItem = activeItem,
            isPlaying = false,
            isTestTonePlaying = false,
            positionMs = safeInitialPos,
            durationMs = activeItem.durationMs
        )
        _nowPlayingState.value = NowPlayingState(
            activeTrack = activeRef,
            queue = matchedPairs.map { it.first },
            currentIndex = startMediaIdx,
            isPlaying = false,
            isBuffering = true,
            positionMs = safeInitialPos,
            durationMs = activeRef.durationMs.coerceAtLeast(activeItem.durationMs),
            shuffleEnabled = effectiveShuffle,
            repeatMode = effectiveRepeat,
            sourceType = sourceType,
            isTestTone = false,
            isRestoredSession = false
        )

        AuraPlaybackBridge.ensureSessionConnected(context)
        AuraPlaybackBridge.notifyActivePlayerChanged(libraryPlayer)
        syncWidgetState()

        libraryPlayer.volume = 1.0f
        libraryPlayer.prepare()
        libraryPlayer.playWhenReady = true
    }

    /**
     * Kütüphaneden tekil video veya ses dosyasını oynatır.
     */
    fun playLibraryItem(
        item: DownloadedMediaItem,
        uriSchemeMode: UriSchemeMode,
        initialPositionMs: Long = 0L
    ) {
        stopPreview(clearNowPlaying = false)
        usingPreviewPlayer = false
        val uri = resolvePlayableUri(item, uriSchemeMode)
        if (uri == null) {
            _errorMessages.tryEmit(context.getString(R.string.player_error, "URI not available"))
            return
        }

        val effectiveShuffle = _nowPlayingState.value.shuffleEnabled
        val effectiveRepeat = _nowPlayingState.value.repeatMode
        val safeInitialPos = initialPositionMs.coerceAtLeast(0L)
        activeLibraryQueueItems = listOf(item)
        val ref = item.toTrackRef(context.getString(R.string.library_channel_local))

        libraryPlayer.stop()
        libraryPlayer.clearMediaItems()
        val artUri = ref.thumbnailUrl.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val mediaItem = MediaItem.Builder()
            .setMediaId(ref.key)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(ref.title)
                    .setArtist(ref.channelName)
                    .apply { if (artUri != null) setArtworkUri(artUri) }
                    .build()
            )
            .build()
        libraryPlayer.setMediaItem(mediaItem, safeInitialPos)
        libraryPlayer.shuffleModeEnabled = effectiveShuffle
        libraryPlayer.repeatMode = effectiveRepeat

        _libraryState.value = LibraryPlayerState(
            activeItem = item,
            isPlaying = false,
            isTestTonePlaying = false,
            positionMs = safeInitialPos,
            durationMs = item.durationMs
        )
        _nowPlayingState.value = NowPlayingState(
            activeTrack = ref,
            queue = listOf(ref),
            currentIndex = 0,
            isPlaying = false,
            isBuffering = true,
            positionMs = safeInitialPos,
            durationMs = item.durationMs,
            shuffleEnabled = effectiveShuffle,
            repeatMode = effectiveRepeat,
            sourceType = PlaybackSourceType.LIBRARY,
            isTestTone = false,
            isRestoredSession = false
        )

        AuraPlaybackBridge.ensureSessionConnected(context)
        AuraPlaybackBridge.notifyActivePlayerChanged(libraryPlayer)
        syncWidgetState()

        libraryPlayer.volume = 1.0f
        libraryPlayer.prepare()
        libraryPlayer.playWhenReady = true
    }

    /**
     * Kütüphane ExoPlayer üzerinden 440Hz · 2s test tonu çalar (hata ayıklama).
     */
    fun playTestTone(uriSchemeMode: UriSchemeMode) {
        stopPreview(clearNowPlaying = false)
        usingPreviewPlayer = false
        scope.launch(Dispatchers.IO) {
            val wavFile = AudioRmsAnalyzer.generateTestToneWav(context.cacheDir)
            val uri = if (uriSchemeMode == UriSchemeMode.FILE) {
                Uri.fromFile(wavFile)
            } else {
                runCatching {
                    androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        wavFile
                    )
                }.getOrElse { Uri.fromFile(wavFile) }
            }

            launch(Dispatchers.Main) {
                val effectiveShuffle = _nowPlayingState.value.shuffleEnabled
                val effectiveRepeat = _nowPlayingState.value.repeatMode
                val testRef = AuraTrackRef(
                    key = "debug_test_tone",
                    title = context.getString(R.string.settings_test_tone),
                    channelName = context.getString(R.string.app_name),
                    durationMs = 2000L
                )

                libraryPlayer.stop()
                libraryPlayer.clearMediaItems()
                libraryPlayer.shuffleModeEnabled = effectiveShuffle
                libraryPlayer.repeatMode = effectiveRepeat

                _libraryState.value = LibraryPlayerState(
                    activeItem = null,
                    isPlaying = false,
                    isTestTonePlaying = true,
                    positionMs = 0L,
                    durationMs = 2000L
                )
                _nowPlayingState.value = NowPlayingState(
                    activeTrack = testRef,
                    queue = listOf(testRef),
                    currentIndex = 0,
                    isPlaying = false,
                    isBuffering = true,
                    positionMs = 0L,
                    durationMs = 2000L,
                    shuffleEnabled = effectiveShuffle,
                    repeatMode = effectiveRepeat,
                    sourceType = PlaybackSourceType.TEST_TONE,
                    isTestTone = true
                )

                val testMediaItem = MediaItem.Builder()
                    .setMediaId("debug_test_tone")
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(testRef.title)
                            .setArtist(testRef.channelName)
                            .build()
                    )
                    .build()
                AuraPlaybackBridge.ensureSessionConnected(context)
                AuraPlaybackBridge.notifyActivePlayerChanged(libraryPlayer)
                syncWidgetState()

                libraryPlayer.setMediaItem(testMediaItem)
                libraryPlayer.volume = 1.0f
                libraryPlayer.prepare()
                libraryPlayer.playWhenReady = true
            }
        }
    }

    /**
     * Uygulama yeniden açıldığında DataStore'dan okunan son çalan parçayı otomatik başlatmadan "Şimdi" sekmesine yükler.
     */
    fun restoreLastPlayedTrack(
        track: AuraTrackRef,
        positionMs: Long,
        durationMs: Long,
        sourceType: PlaybackSourceType,
        queue: List<AuraTrackRef>? = null,
        currentIndex: Int = 0
    ) {
        // Halihazırda aktif oynatım varsa üzerine yazma
        if (_nowPlayingState.value.activeTrack != null && !_nowPlayingState.value.isRestoredSession) return
        val safeDuration = durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(0L)
        val safePosition = positionMs.coerceIn(0L, safeDuration.coerceAtLeast(positionMs))
        val resolvedQueue = queue?.takeIf { it.isNotEmpty() } ?: listOf(track)
        val resolvedIndex = currentIndex.coerceIn(0, resolvedQueue.lastIndex)
        usingPreviewPlayer = false
        _nowPlayingState.value = NowPlayingState(
            activeTrack = track,
            queue = resolvedQueue,
            currentIndex = resolvedIndex,
            isPlaying = false,
            isBuffering = false,
            positionMs = safePosition,
            durationMs = safeDuration,
            shuffleEnabled = _nowPlayingState.value.shuffleEnabled,
            repeatMode = _nowPlayingState.value.repeatMode,
            sourceType = sourceType,
            isTestTone = false,
            isRestoredSession = true
        )
        syncWidgetState()
    }

    /**
     * Birleşik Mini Oynatıcı veya Tam Ekran oynatıcıda oynat/duraklat geçişi yapar.
     */
    fun toggleNowPlayingPlayPause() {
        val current = _nowPlayingState.value
        if (current.isRestoredSession) {
            onResumeRestoredTrackRequested?.invoke(current)
            return
        }
        if (usingPreviewPlayer) {
            togglePreviewPlayPause()
        } else {
            toggleLibraryPlayPause()
        }
    }

    /**
     * Aktif oynatımı parça bilgisini koruyarak duraklatır (ör. uyku zamanlayıcısı bitişinde).
     */
    fun pausePlayback() {
        val exactPos = currentExactPositionMs()
        val activePlayer = if (usingPreviewPlayer) previewPlayer else libraryPlayer
        runCatching {
            activePlayer.playWhenReady = false
            activePlayer.pause()
        }
        _previewState.value = _previewState.value.copy(isPlaying = false)
        _libraryState.value = _libraryState.value.copy(isPlaying = false, positionMs = exactPos)
        _nowPlayingState.value = _nowPlayingState.value.copy(isPlaying = false, positionMs = exactPos)
        stopPositionTicker()
        syncWidgetState()
    }

    /**
     * Kütüphane oynatıcısında oynat/duraklat geçişi yapar.
     */
    fun toggleLibraryPlayPause() {
        if (libraryPlayer.isPlaying) {
            libraryPlayer.pause()
        } else {
            if (libraryPlayer.playbackState == Player.STATE_ENDED) {
                if (libraryPlayer.mediaItemCount > 1) {
                    libraryPlayer.seekToDefaultPosition(0)
                } else {
                    libraryPlayer.seekTo(0L)
                }
            }
            libraryPlayer.volume = 1.0f
            libraryPlayer.playWhenReady = true
            libraryPlayer.play()
        }
    }

    /**
     * Birleşik oynatıcıda belirtilen konuma sarar.
     */
    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        if (_nowPlayingState.value.isRestoredSession) {
            _nowPlayingState.value = _nowPlayingState.value.copy(positionMs = target)
            return
        }
        if (usingPreviewPlayer) {
            previewPlayer.seekTo(target)
        } else {
            libraryPlayer.seekTo(target)
            _libraryState.value = _libraryState.value.copy(positionMs = target)
        }
        _nowPlayingState.value = _nowPlayingState.value.copy(positionMs = target)
    }

    /**
     * Kütüphane oynatıcısında belirli konuma sarar.
     */
    fun seekLibraryTo(positionMs: Long) {
        seekTo(positionMs)
    }

    /**
     * Karıştırma (Shuffle) modunu açıp kapatır, her iki oynatıcıya uygular ve Logcat'e kaydeder.
     */
    fun toggleShuffle() {
        setShuffleEnabled(!_nowPlayingState.value.shuffleEnabled)
    }

    /**
     * Karıştırma modunu doğrudan belirtilen değere ayarlar ve ExoPlayer üzerinde uygular.
     */
    fun setShuffleEnabled(enabled: Boolean) {
        val current = _nowPlayingState.value
        libraryPlayer.shuffleModeEnabled = enabled
        previewPlayer.shuffleModeEnabled = enabled
        if (enabled && current.queue.isNotEmpty()) {
            refreshRemoteUnplayedPool(current.queue.size, current.currentIndex)
        }
        _nowPlayingState.value = current.copy(shuffleEnabled = enabled)
        Log.i(TAG, "Shuffle ayarlandı: shuffleModeEnabled=$enabled, repeatMode=${current.repeatMode}")
    }

    /**
     * Tekrar (Repeat) modunu OFF -> ALL -> ONE sırasıyla döngüye sokar ve Logcat'e kaydeder.
     */
    fun cycleRepeatMode() {
        val current = _nowPlayingState.value
        val nextMode = when (current.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        libraryPlayer.repeatMode = nextMode
        previewPlayer.repeatMode = nextMode
        _nowPlayingState.value = current.copy(repeatMode = nextMode)
        Log.i(TAG, "Repeat ayarlandı: shuffleModeEnabled=${current.shuffleEnabled}, repeatMode=$nextMode")
    }

    /**
     * Kuyruktaki bir sonraki parçaya geçer (ExoPlayer yerel kuyruğu veya uzak kuyruk).
     */
    fun skipToNext() {
        val current = _nowPlayingState.value
        val queue = current.queue
        if (queue.isEmpty()) return

        if (!usingPreviewPlayer && libraryPlayer.mediaItemCount > 0) {
            when {
                libraryPlayer.hasNextMediaItem() -> {
                    libraryPlayer.seekToNextMediaItem()
                    libraryPlayer.playWhenReady = true
                }
                current.repeatMode == Player.REPEAT_MODE_ALL -> {
                    libraryPlayer.seekToDefaultPosition(0)
                    libraryPlayer.playWhenReady = true
                }
            }
            return
        }

        val nextIdx = resolveNextRemoteIndex(current)
        if (nextIdx != null && nextIdx in queue.indices) {
            onQueueTrackSwitchRequested?.invoke(queue[nextIdx], nextIdx, queue, current.sourceType)
        }
    }

    /**
     * Önceki parçaya döner veya 3 saniyeden ilerideyse başa sarar.
     */
    fun skipToPrevious() {
        val current = _nowPlayingState.value
        val activePlayer = if (usingPreviewPlayer) previewPlayer else libraryPlayer
        if (activePlayer.currentPosition > 3000L) {
            seekTo(0L)
            return
        }

        val queue = current.queue
        if (queue.isEmpty()) return

        if (!usingPreviewPlayer && libraryPlayer.mediaItemCount > 0) {
            if (libraryPlayer.hasPreviousMediaItem()) {
                libraryPlayer.seekToPreviousMediaItem()
                libraryPlayer.playWhenReady = true
            } else if (current.repeatMode == Player.REPEAT_MODE_ALL && libraryPlayer.mediaItemCount > 1) {
                libraryPlayer.seekToDefaultPosition(libraryPlayer.mediaItemCount - 1)
                libraryPlayer.playWhenReady = true
            } else {
                seekTo(0L)
            }
            return
        }

        val prevIdx = when {
            current.currentIndex > 0 -> current.currentIndex - 1
            current.repeatMode == Player.REPEAT_MODE_ALL && queue.size > 1 -> queue.lastIndex
            else -> 0
        }
        if (prevIdx == current.currentIndex) {
            seekTo(0L)
        } else {
            onQueueTrackSwitchRequested?.invoke(queue[prevIdx], prevIdx, queue, current.sourceType)
        }
    }

    /**
     * Kütüphane oynatımını durdurur.
     */
    fun stopLibraryPlayback(clearNowPlaying: Boolean = true) {
        stopPositionTicker()
        runCatching {
            libraryPlayer.stop()
            libraryPlayer.clearMediaItems()
        }
        _libraryState.value = LibraryPlayerState()
        if (clearNowPlaying && !usingPreviewPlayer) {
            _nowPlayingState.value = NowPlayingState(
                shuffleEnabled = _nowPlayingState.value.shuffleEnabled,
                repeatMode = _nowPlayingState.value.repeatMode
            )
        }
    }

    /**
     * Tüm oynatımı (önizleme ve kütüphane) durdurur, medya öğelerini temizler ve şimdi çalıyor durumunu sıfırlar.
     */
    fun stopAndClearPlayback() {
        stopPositionTicker()
        usingPreviewPlayer = false
        runCatching {
            previewPlayer.stop()
            previewPlayer.clearMediaItems()
        }
        runCatching {
            libraryPlayer.stop()
            libraryPlayer.clearMediaItems()
        }
        _previewState.value = PreviewPlayerState()
        _libraryState.value = LibraryPlayerState()
        _nowPlayingState.value = NowPlayingState(
            shuffleEnabled = _nowPlayingState.value.shuffleEnabled,
            repeatMode = _nowPlayingState.value.repeatMode
        )
        AuraPlaybackBridge.dismissMediaNotification(context)
        syncWidgetState()
        Log.i(TAG, "Oynatım tamamen durduruldu ve temizlendi.")
    }

    /**
     * Önizleme veya uzak kuyruktaki parça bittiğinde tekrar/karıştırma kurallarına göre sonraki parçaya geçer.
     */
    private fun handlePreviewTrackEnded() {
        val current = _nowPlayingState.value
        if (current.repeatMode == Player.REPEAT_MODE_ONE) {
            return
        }
        val nextIdx = if (current.queue.size > 1) resolveNextRemoteIndex(current) else null
        if (nextIdx != null && nextIdx in current.queue.indices) {
            onQueueTrackSwitchRequested?.invoke(current.queue[nextIdx], nextIdx, current.queue, current.sourceType)
        } else {
            stopPositionTicker()
            _previewState.value = PreviewPlayerState()
            if (usingPreviewPlayer) {
                _nowPlayingState.value = current.copy(
                    isPlaying = false,
                    isBuffering = false,
                    positionMs = 0L
                )
            }
        }
    }

    /**
     * Uzak/karma kuyrukta karıştırma ve tekrar moduna göre sıradaki indeksi hesaplar.
     */
    private fun resolveNextRemoteIndex(current: NowPlayingState): Int? {
        val size = current.queue.size
        if (size <= 0) return null
        if (size == 1) {
            return if (current.repeatMode == Player.REPEAT_MODE_ALL) 0 else null
        }

        if (current.shuffleEnabled) {
            unplayedRemoteIndices.remove(current.currentIndex)
            if (unplayedRemoteIndices.isEmpty()) {
                if (current.repeatMode == Player.REPEAT_MODE_ALL) {
                    refreshRemoteUnplayedPool(size, current.currentIndex)
                } else {
                    return null
                }
            }
            return unplayedRemoteIndices.removeAt(0)
        }

        return when {
            current.currentIndex + 1 < size -> current.currentIndex + 1
            current.repeatMode == Player.REPEAT_MODE_ALL -> 0
            else -> null
        }
    }

    /**
     * Karıştırma modu için çalınmamış parça indekslerini rastgele sırayla yeniler.
     */
    private fun refreshRemoteUnplayedPool(queueSize: Int, currentIndex: Int) {
        unplayedRemoteIndices.clear()
        val remaining = (0 until queueSize).filter { it != currentIndex }.shuffled()
        unplayedRemoteIndices.addAll(remaining)
    }

    /**
     * Ayarlardaki URI şeması tercihine göre FileProvider content:// veya file:// URI döner.
     */
    private fun resolvePlayableUri(item: DownloadedMediaItem, mode: UriSchemeMode): Uri? {
        return when (mode) {
            UriSchemeMode.FILE -> item.fileUri ?: item.contentUri
            UriSchemeMode.CONTENT -> item.contentUri ?: item.fileUri
        }
    }

    /**
     * Oynatma konumunu akıcı güncellemek için zamanlayıcı başlatır.
     */
    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val activePlayer = if (usingPreviewPlayer) previewPlayer else libraryPlayer
                val pos = activePlayer.currentPosition.coerceAtLeast(0L)
                val dur = activePlayer.duration.coerceAtLeast(
                    _nowPlayingState.value.activeTrack?.durationMs ?: 0L
                )
                if (!usingPreviewPlayer) {
                    _libraryState.value = _libraryState.value.copy(
                        positionMs = pos,
                        durationMs = dur
                    )
                }
                _nowPlayingState.value = _nowPlayingState.value.copy(
                    positionMs = pos,
                    durationMs = dur
                )
                delay(250L)
            }
        }
    }

    /**
     * Konum zamanlayıcısını durdurur.
     */
    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    /**
     * Uygulama kapanırken tüm ExoPlayer kaynaklarını serbest bırakır.
     */
    fun release() {
        stopPositionTicker()
        equalizerManager.release()
        volumeNormalizer.release()
        runCatching { previewPlayer.release() }
        runCatching { libraryPlayer.release() }
    }
}
