package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AuraPlaylist
import com.example.data.AuraThemeType
import com.example.data.AuraTrackRef
import com.example.data.CollectionsRepository
import com.example.data.DownloadProgressState
import com.example.data.DownloadServerMode
import com.example.data.DownloadTaskItem
import com.example.data.DownloadedMediaItem
import com.example.data.HomeFeedSectionType
import com.example.data.LastPlayedTrackState
import com.example.data.LibraryFilterTab
import com.example.data.LibraryRepository
import com.example.data.LibrarySortOption
import com.example.data.LibrarySorter
import com.example.data.MediaDownloadManager
import com.example.data.MediaType
import com.example.data.Mp3Quality
import com.example.data.SearchHistoryHelper
import com.example.data.UriSchemeMode
import com.example.data.VideoResolutionOption
import com.example.data.YouTubeRepository
import com.example.data.YouTubeTrackResult
import com.example.data.toTrackRef
import com.example.player.AuraPlayerController
import com.example.player.AuraSleepTimerManager
import com.example.player.EqualizerPreset
import com.example.player.EqualizerUiState
import com.example.player.NowPlayingState
import com.example.player.PlaybackSourceType
import com.example.player.SleepTimerUiState
import com.example.settings.AuraSettingsState
import com.example.settings.SettingsPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Ana Sayfa öneri akışının (Hızlı Seçimler, Senin İçin, Yeni Çıkanlar) ve sonsuz kaydırma durumunun UI modelini tutar.
 */
data class HomeFeedUiState(
    val quickPicks: List<YouTubeTrackResult> = emptyList(),
    val forYou: List<YouTubeTrackResult> = emptyList(),
    val newReleases: List<YouTubeTrackResult> = emptyList(),
    val similarArtists: List<YouTubeTrackResult> = emptyList(),
    val isLoadingQuickPicksMore: Boolean = false,
    val isLoadingForYouMore: Boolean = false,
    val isLoadingNewReleasesMore: Boolean = false,
    val isLoadingSimilarArtistsMore: Boolean = false,
    val canLoadMoreQuickPicks: Boolean = true,
    val canLoadMoreForYou: Boolean = true,
    val canLoadMoreNewReleases: Boolean = true,
    val canLoadMoreSimilarArtists: Boolean = true,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Arama sekmesinin UI durumunu tutar.
 */
data class SearchUiState(
    val query: String = "",
    val suggestions: List<String> = emptyList(),
    val results: List<YouTubeTrackResult> = emptyList(),
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val nextPage: Page? = null,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

/**
 * İndirme alt sayfaları, sıralama, ekolayzır ve çalma listesi diyalog durumlarını yöneten UI durumu.
 */
data class ActionSheetsUiState(
    val mp4TargetTrack: YouTubeTrackResult? = null,
    val mp4Resolutions: List<VideoResolutionOption> = emptyList(),
    val isLoadingMp4Resolutions: Boolean = false,
    val playlistTargetTrack: AuraTrackRef? = null,
    val showCreatePlaylistDialog: Boolean = false,
    val deleteConfirmPlaylist: AuraPlaylist? = null,
    val deleteConfirmLibraryItem: DownloadedMediaItem? = null,
    val showLibrarySortSheet: Boolean = false,
    val showEqualizerSheet: Boolean = false,
    val showSleepTimerSheet: Boolean = false,
    val showActiveDownloadsSheet: Boolean = false
)

/**
 * Kütüphane sekmesinin UI durumunu tutar.
 */
data class LibraryUiState(
    val items: List<DownloadedMediaItem> = emptyList(),
    val displayedItems: List<DownloadedMediaItem> = emptyList(),
    val searchQuery: String = "",
    val sortOption: LibrarySortOption = LibrarySortOption.DATE_NEWEST,
    val isLoading: Boolean = false,
    val selectedFilter: LibraryFilterTab = LibraryFilterTab.ALL,
    val infoDialogItem: DownloadedMediaItem? = null,
    val isComputingRms: Boolean = false
)

/**
 * Aura uygulamasının tüm ekranlar arası durumunu, arama, indirme, kütüphane, ekolayzır ve ayarları yöneten ViewModel.
 */
class AuraViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "AuraViewModel"
    }

    private val appContext = application.applicationContext
    private val settingsPrefs = SettingsPreferences(appContext)
    private val collectionsRepository = CollectionsRepository(appContext)
    private val youTubeRepository = YouTubeRepository(appContext)
    private val libraryRepository = LibraryRepository(appContext)
    private val downloadManager = MediaDownloadManager(appContext, youTubeRepository, libraryRepository)
    val playerController = AuraPlayerController(appContext, viewModelScope)

    private val _isInitialReady = MutableStateFlow(false)
    val isInitialReady: StateFlow<Boolean> = _isInitialReady.asStateFlow()

    private val _isThemeLoaded = MutableStateFlow(false)
    val isThemeLoaded: StateFlow<Boolean> = _isThemeLoaded.asStateFlow()

    private val _settingsState = MutableStateFlow(AuraSettingsState())
    val settingsState: StateFlow<AuraSettingsState> = _settingsState.asStateFlow()

    val searchHistoryState: StateFlow<List<String>> = settingsPrefs.searchHistoryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val recentlyPlayedState: StateFlow<List<AuraTrackRef>> = settingsPrefs.recentlyPlayedFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val favoritesState: StateFlow<List<AuraTrackRef>> = collectionsRepository.favoritesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val favoriteKeysState: StateFlow<Set<String>> = favoritesState
        .map { list -> list.map { it.key }.toSet() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptySet()
        )

    val playlistsState: StateFlow<List<AuraPlaylist>> = collectionsRepository.playlistsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val downloadState = downloadManager.downloadState
    val activeDownloadsState: StateFlow<List<DownloadTaskItem>> = downloadManager.activeDownloads
    val previewState = playerController.previewState
    val libraryPlayerState = playerController.libraryState
    val nowPlayingState: StateFlow<NowPlayingState> = playerController.nowPlayingState
    val equalizerState: StateFlow<EqualizerUiState> = playerController.equalizerManager.state
    val sleepTimerState: StateFlow<SleepTimerUiState> = AuraSleepTimerManager.state
    val lastStreamExtractionError: StateFlow<String?> = YouTubeRepository.lastStreamExtractionError

    private val _homeFeedState = MutableStateFlow(HomeFeedUiState(isLoading = true))
    val homeFeedState: StateFlow<HomeFeedUiState> = _homeFeedState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _sheetsState = MutableStateFlow(ActionSheetsUiState())
    val sheetsState: StateFlow<ActionSheetsUiState> = _sheetsState.asStateFlow()

    private val _isMiniPlayerDismissed = MutableStateFlow(false)
    val isMiniPlayerDismissed: StateFlow<Boolean> = _isMiniPlayerDismissed.asStateFlow()

    /**
     * Mini oynatıcıdaki "X" düğmesine basıldığında müzik oynatımını durdurur, aktif oynatıcı durumunu temizler
     * ve mini oynatıcıyı kapatır. YALNIZCA yerel/indirilmiş parçalar için "Şimdi Çalıyor" sekmesinde
     * tam duraklatılan zaman damgasıyla devam edebilmesi adına son çalan yerel oturumu saklar.
     */
    fun dismissMiniPlayer() {
        streamPlaybackJob?.cancel()
        val current = nowPlayingState.value
        val track = current.activeTrack
        val isLocalTrack = track != null && !track.localFilePath.isNullOrBlank() && !current.isTestTone
        val exactPosMs = playerController.currentExactPositionMs()
        val exactDurationMs = current.durationMs.coerceAtLeast(track?.durationMs ?: 0L)

        _isMiniPlayerDismissed.value = true
        playerController.stopAndClearPlayback()

        if (isLocalTrack && track != null) {
            lastPersistedTrackId = track.key
            lastPersistedPosMs = exactPosMs
            lastPersistedAtMs = System.currentTimeMillis()
            val restoredQueue = current.queue.takeIf { it.isNotEmpty() } ?: listOf(track)
            val restoredIndex = current.currentIndex.coerceIn(0, restoredQueue.lastIndex)
            playerController.restoreLastPlayedTrack(
                track = track,
                positionMs = exactPosMs,
                durationMs = exactDurationMs,
                sourceType = current.sourceType,
                queue = restoredQueue,
                currentIndex = restoredIndex
            )
            viewModelScope.launch {
                settingsPrefs.setLastPlayedTrack(
                    LastPlayedTrackState(
                        trackId = track.key,
                        title = track.title,
                        artist = track.channelName,
                        thumbnailUrl = track.thumbnailUrl,
                        positionMs = exactPosMs,
                        durationMs = exactDurationMs,
                        localFilePath = track.localFilePath,
                        videoWatchUrl = track.videoWatchUrl,
                        mediaTypeName = track.mediaTypeName,
                        sourceTypeName = current.sourceType.name
                    )
                )
            }
        } else {
            lastPersistedTrackId = null
            lastPersistedPosMs = -1L
        }
    }

    /**
     * Şimdi Çalıyor veya Mini Oynatıcı çubuğundan sarma konumunu günceller; yerel geri yüklenmiş oturumsa kaydeder.
     */
    fun seekNowPlayingTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        playerController.seekTo(target)
        val state = nowPlayingState.value
        val track = state.activeTrack
        if (state.isRestoredSession && track != null && !track.localFilePath.isNullOrBlank()) {
            lastPersistedTrackId = track.key
            lastPersistedPosMs = target
            lastPersistedAtMs = System.currentTimeMillis()
            viewModelScope.launch {
                settingsPrefs.setLastPlayedTrack(
                    LastPlayedTrackState(
                        trackId = track.key,
                        title = track.title,
                        artist = track.channelName,
                        thumbnailUrl = track.thumbnailUrl,
                        positionMs = target,
                        durationMs = state.durationMs.coerceAtLeast(track.durationMs),
                        localFilePath = track.localFilePath,
                        videoWatchUrl = track.videoWatchUrl,
                        mediaTypeName = track.mediaTypeName,
                        sourceTypeName = state.sourceType.name
                    )
                )
            }
        }
    }

    private val _rawLibraryItems = MutableStateFlow<List<DownloadedMediaItem>>(emptyList())
    private val _librarySearchQuery = MutableStateFlow("")
    private val _selectedLibraryFilter = MutableStateFlow(LibraryFilterTab.ALL)
    private val _isLibraryLoading = MutableStateFlow(false)
    private val _infoDialogItem = MutableStateFlow<DownloadedMediaItem?>(null)
    private val _isComputingRms = MutableStateFlow(false)

    /**
     * Kütüphane öğelerini arama sorgusu ve kalıcı sıralama ölçütüyle reaktif olarak birleştirir.
     */
    val libraryState: StateFlow<LibraryUiState> = combine(
        _rawLibraryItems,
        _librarySearchQuery,
        _selectedLibraryFilter,
        settingsState,
        combine(_isLibraryLoading, _infoDialogItem, _isComputingRms) { loading, info, rms ->
            Triple(loading, info, rms)
        }
    ) { items, query, filter, settings, flags ->
        val localChannel = appContext.getString(R.string.library_channel_local)
        val sorted = LibrarySorter.filterAndSortItems(
            items = items,
            query = query,
            sortOption = settings.librarySortOption,
            localChannelLabel = localChannel
        )
        LibraryUiState(
            items = items,
            displayedItems = sorted,
            searchQuery = query,
            sortOption = settings.librarySortOption,
            isLoading = flags.first,
            selectedFilter = filter,
            infoDialogItem = flags.second,
            isComputingRms = flags.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LibraryUiState()
    )

    /**
     * Favoriler sekmesi için arama sorgusu ve sıralama ölçütü uygulanmış liste.
     */
    val filteredFavoritesState: StateFlow<List<AuraTrackRef>> = combine(
        favoritesState,
        _librarySearchQuery,
        settingsState
    ) { favorites, query, settings ->
        LibrarySorter.filterAndSortFavorites(
            favorites = favorites,
            query = query,
            sortOption = settings.librarySortOption
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 10)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var paginationJob: Job? = null
    private var homeFeedJob: Job? = null
    private val homeSectionJobs = ConcurrentHashMap<HomeFeedSectionType, Job>()
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private var activeVideoItem: DownloadedMediaItem? = null
    private var streamPlaybackJob: Job? = null
    private var lastPersistedTrackId: String? = null
    private var lastPersistedPosMs: Long = -1L
    private var lastPersistedAtMs: Long = 0L

    init {
        viewModelScope.launch {
            // Ana UI çizilmeden önce DataStore'dan kayıtlı tema ve ayarları suspend olarak yükle (runBlocking yok)
            val initialSettings = settingsPrefs.settingsFlow.first()
            _settingsState.value = initialSettings
            _isThemeLoaded.value = true
            launch {
                settingsPrefs.settingsFlow.collect { latest ->
                    _settingsState.value = latest
                }
            }
            settingsPrefs.ensureInitialLocaleApplied()
            playerController.equalizerManager.syncFromPreferences(
                enabled = initialSettings.eqEnabled,
                presetIndex = initialSettings.eqPresetIndex,
                bandLevelsMb = initialSettings.eqBandLevelsMb
            )
            playerController.volumeNormalizer.setEnabled(initialSettings.volumeNormalizationEnabled)
            restoreLastPlayedTrackOnStartup()
            _isInitialReady.value = true
            loadHomeFeed()
        }
        viewModelScope.launch {
            playerController.errorMessages.collect { err ->
                _snackbarEvents.tryEmit(err)
            }
        }
        viewModelScope.launch {
            AuraSleepTimerManager.timerFinishedEvents.collect {
                _snackbarEvents.tryEmit(appContext.getString(R.string.sleep_timer_finished))
            }
        }
        viewModelScope.launch {
            MediaDownloadManager.globalCancelledEvents.collect { cancelledTaskId ->
                if (cancelledTaskId != null) {
                    downloadJobs.remove(cancelledTaskId)?.cancel()
                } else {
                    downloadJobs.values.forEach { it.cancel() }
                    downloadJobs.clear()
                }
                _snackbarEvents.tryEmit(appContext.getString(R.string.download_cancelled_toast))
            }
        }
        viewModelScope.launch {
            nowPlayingState.collect { state ->
                val track = state.activeTrack
                if (track == null || state.isTestTone || state.isRestoredSession || state.sourceType == PlaybackSourceType.NONE) {
                    return@collect
                }
                // Yalnızca yerel / indirilmiş dosyalar için son çalan parça ve konumu sakla
                if (track.localFilePath.isNullOrBlank()) {
                    return@collect
                }
                val nowMs = System.currentTimeMillis()
                val trackChanged = track.key != lastPersistedTrackId
                if (trackChanged) {
                    _isMiniPlayerDismissed.value = false
                }
                val jumped = kotlin.math.abs(state.positionMs - lastPersistedPosMs) >= 2000L
                val intervalElapsed = nowMs - lastPersistedAtMs >= 2000L
                if (trackChanged || !state.isPlaying || jumped || intervalElapsed) {
                    lastPersistedTrackId = track.key
                    lastPersistedPosMs = state.positionMs
                    lastPersistedAtMs = nowMs
                    settingsPrefs.setLastPlayedTrack(
                        LastPlayedTrackState(
                            trackId = track.key,
                            title = track.title,
                            artist = track.channelName,
                            thumbnailUrl = track.thumbnailUrl,
                            positionMs = state.positionMs,
                            durationMs = state.durationMs,
                            localFilePath = track.localFilePath,
                            videoWatchUrl = track.videoWatchUrl,
                            mediaTypeName = track.mediaTypeName,
                            sourceTypeName = state.sourceType.name
                        )
                    )
                }
            }
        }
        playerController.onQueueTrackSwitchRequested = { track, index, queue, sourceType ->
            playQueueTrackRef(track = track, index = index, queue = queue, sourceType = sourceType)
        }
        playerController.onResumeRestoredTrackRequested = { restoredState ->
            resumeRestoredTrack(restoredState)
        }
        refreshLibrary()
    }

    /**
     * Arama çubuğundaki metin değiştikçe 2+ karakterden sonra gecikmeli canlı öneri getirir;
     * metin tamamen temizlenirse arama sonuçlarını sıfırlayıp Ana Sayfa akışına döner.
     */
    fun onSearchQueryChanged(newQuery: String) {
        if (newQuery.isEmpty() && _searchState.value.hasSearched) {
            clearSearchQuery()
            return
        }
        _searchState.value = _searchState.value.copy(query = newQuery)
        suggestionJob?.cancel()
        val trimmed = newQuery.trim()
        if (trimmed.length < 2) {
            _searchState.value = _searchState.value.copy(suggestions = emptyList())
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(380L)
            val remote = youTubeRepository.getSearchSuggestions(trimmed)
            val resolved = if (remote.isNotEmpty()) {
                remote.take(10)
            } else {
                SearchHistoryHelper.filterSuggestions(searchHistoryState.value, trimmed)
            }
            if (_searchState.value.query == newQuery) {
                _searchState.value = _searchState.value.copy(suggestions = resolved)
            }
        }
    }

    /**
     * Öneri satırındaki ok simgesine dokunulduğunda aramayı çalıştırmadan arama çubuğunu doldurur.
     */
    fun fillSearchQueryWithoutSearching(suggestion: String) {
        suggestionJob?.cancel()
        _searchState.value = _searchState.value.copy(
            query = suggestion,
            suggestions = emptyList()
        )
    }

    /**
     * Keşif Modu (Discovery Mode) tercihini günceller ve ana sayfa akışını yeniler.
     */
    fun toggleDiscoveryMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsPrefs.setDiscoveryMode(enabled)
            loadHomeFeed(forceRefresh = true)
        }
    }

    /**
     * Ana Sayfa için YouTube Music tarzı bölgesel "Hızlı Seçimler", kişiselleştirilmiş "Senin İçin",
     * yerelleştirilmiş "Yeni Çıkanlar" ve "Benzer Sanatçılar" önerilerini yükler.
     */
    fun loadHomeFeed(forceRefresh: Boolean = false, silent: Boolean = false) {
        if (!forceRefresh &&
            (_homeFeedState.value.quickPicks.isNotEmpty() || _homeFeedState.value.forYou.isNotEmpty())
        ) {
            return
        }
        homeFeedJob?.cancel()
        homeSectionJobs.values.forEach { it.cancel() }
        homeSectionJobs.clear()
        if (!silent) {
            _homeFeedState.value = _homeFeedState.value.copy(
                isLoading = true,
                errorMessage = null
            )
        }
        homeFeedJob = viewModelScope.launch {
            val historyQueries = searchHistoryState.value.ifEmpty {
                settingsPrefs.searchHistoryFlow.first()
            }
            val favoriteList = favoritesState.value.ifEmpty {
                collectionsRepository.favoritesFlow.first()
            }
            val recentList = recentlyPlayedState.value.ifEmpty {
                settingsPrefs.recentlyPlayedFlow.first()
            }
            val discMode = settingsState.value.discoveryModeEnabled
            val langCode = _settingsState.value.languageCode

            runCatching {
                youTubeRepository.loadHomeFeed(
                    searchHistoryQueries = historyQueries,
                    favorites = favoriteList,
                    recentlyPlayed = recentList,
                    discoveryMode = discMode,
                    preferredLanguageCode = langCode
                )
            }.onSuccess { feed ->
                _homeFeedState.value = HomeFeedUiState(
                    quickPicks = feed.quickPicks,
                    forYou = feed.forYou,
                    newReleases = feed.newReleases,
                    similarArtists = feed.similarArtists,
                    canLoadMoreQuickPicks = feed.quickPicksCanLoadMore,
                    canLoadMoreForYou = feed.forYouCanLoadMore,
                    canLoadMoreNewReleases = feed.newReleasesCanLoadMore,
                    canLoadMoreSimilarArtists = feed.similarArtistsCanLoadMore,
                    isLoading = false,
                    errorMessage = null
                )
            }.onFailure { err ->
                Log.w(TAG, "Ana sayfa akışı yüklenemedi: ${err.message}")
                if (!silent ||
                    (_homeFeedState.value.quickPicks.isEmpty() && _homeFeedState.value.forYou.isEmpty())
                ) {
                    _homeFeedState.value = _homeFeedState.value.copy(
                        isLoading = false,
                        errorMessage = appContext.getString(R.string.home_empty_error)
                    )
                }
            }
        }
    }

    /**
     * Kullanıcı Ana Sayfa'daki yatay bir listenin sonuna kaydırdığında yeni şarkıları yükleyip sona ekler.
     */
    fun loadMoreHomeSection(section: HomeFeedSectionType) {
        val current = _homeFeedState.value
        val alreadyLoading = when (section) {
            HomeFeedSectionType.QUICK_PICKS -> current.isLoadingQuickPicksMore
            HomeFeedSectionType.FOR_YOU -> current.isLoadingForYouMore
            HomeFeedSectionType.NEW_RELEASES -> current.isLoadingNewReleasesMore
            HomeFeedSectionType.SIMILAR_ARTISTS -> current.isLoadingSimilarArtistsMore
        }
        val canLoad = when (section) {
            HomeFeedSectionType.QUICK_PICKS -> current.canLoadMoreQuickPicks && current.quickPicks.isNotEmpty()
            HomeFeedSectionType.FOR_YOU -> current.canLoadMoreForYou && current.forYou.isNotEmpty()
            HomeFeedSectionType.NEW_RELEASES -> current.canLoadMoreNewReleases && current.newReleases.isNotEmpty()
            HomeFeedSectionType.SIMILAR_ARTISTS -> current.canLoadMoreSimilarArtists && current.similarArtists.isNotEmpty()
        }
        if (alreadyLoading || !canLoad) return

        _homeFeedState.value = when (section) {
            HomeFeedSectionType.QUICK_PICKS -> current.copy(isLoadingQuickPicksMore = true)
            HomeFeedSectionType.FOR_YOU -> current.copy(isLoadingForYouMore = true)
            HomeFeedSectionType.NEW_RELEASES -> current.copy(isLoadingNewReleasesMore = true)
            HomeFeedSectionType.SIMILAR_ARTISTS -> current.copy(isLoadingSimilarArtistsMore = true)
        }

        homeSectionJobs[section]?.cancel()
        homeSectionJobs[section] = viewModelScope.launch {
            runCatching {
                youTubeRepository.loadMoreHomeSection(section)
            }.onSuccess { page ->
                val latest = _homeFeedState.value
                _homeFeedState.value = when (section) {
                    HomeFeedSectionType.QUICK_PICKS -> latest.copy(
                        quickPicks = (latest.quickPicks + page.tracks).distinctBy { it.videoWatchUrl },
                        isLoadingQuickPicksMore = false,
                        canLoadMoreQuickPicks = page.hasMore
                    )
                    HomeFeedSectionType.FOR_YOU -> latest.copy(
                        forYou = (latest.forYou + page.tracks).distinctBy { it.videoWatchUrl },
                        isLoadingForYouMore = false,
                        canLoadMoreForYou = page.hasMore
                    )
                    HomeFeedSectionType.NEW_RELEASES -> latest.copy(
                        newReleases = (latest.newReleases + page.tracks).distinctBy { it.videoWatchUrl },
                        isLoadingNewReleasesMore = false,
                        canLoadMoreNewReleases = page.hasMore
                    )
                    HomeFeedSectionType.SIMILAR_ARTISTS -> latest.copy(
                        similarArtists = (latest.similarArtists + page.tracks).distinctBy { it.videoWatchUrl },
                        isLoadingSimilarArtistsMore = false,
                        canLoadMoreSimilarArtists = page.hasMore
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "Ana sayfa bölüm devamı yüklenemedi [$section]: ${err.message}")
                val latest = _homeFeedState.value
                _homeFeedState.value = when (section) {
                    HomeFeedSectionType.QUICK_PICKS -> latest.copy(isLoadingQuickPicksMore = false)
                    HomeFeedSectionType.FOR_YOU -> latest.copy(isLoadingForYouMore = false)
                    HomeFeedSectionType.NEW_RELEASES -> latest.copy(isLoadingNewReleasesMore = false)
                    HomeFeedSectionType.SIMILAR_ARTISTS -> latest.copy(isLoadingSimilarArtistsMore = false)
                }
            }
        }
    }

    /**
     * Ana Sayfa öneri kartından parça tıklandığında ilgili bölüm kuyruğuyla ses önizlemesini başlatır.
     */
    fun onHomeTrackPreviewClicked(
        track: YouTubeTrackResult,
        sectionTracks: List<YouTubeTrackResult>
    ) {
        val active = previewState.value.activeTrack
        if (active?.videoWatchUrl == track.videoWatchUrl) {
            playerController.togglePreviewPlayPause()
            return
        }
        val queue = sectionTracks.map { it.toTrackRef() }
        val index = queue.indexOfFirst { it.key == track.videoWatchUrl }.coerceAtLeast(0)
        startRemoteTrackStream(
            track = track,
            queue = queue.ifEmpty { listOf(track.toTrackRef()) },
            queueIndex = index,
            sourceType = PlaybackSourceType.PREVIEW
        )
    }

    /**
     * Arama metnini, önerileri ve mevcut arama sonuçlarını temizleyerek Ana Sayfa akışına döner (arama geçmişini korur).
     */
    fun clearSearchQuery() {
        suggestionJob?.cancel()
        searchJob?.cancel()
        paginationJob?.cancel()
        _searchState.value = SearchUiState()
    }

    /**
     * Tek bir arama geçmişi kaydını siler.
     */
    fun removeSearchHistoryItem(query: String) {
        viewModelScope.launch {
            settingsPrefs.removeSearchHistoryItem(query)
        }
    }

    /**
     * Tüm arama geçmişini DataStore üzerinden kalıcı olarak temizler.
     */
    fun clearAllSearchHistory(showToast: Boolean = false) {
        viewModelScope.launch {
            settingsPrefs.clearSearchHistory()
            if (showToast) {
                _snackbarEvents.tryEmit(appContext.getString(R.string.search_history_cleared_toast))
            }
        }
    }

    /**
     * NewPipeExtractor ile ilk YouTube arama sayfasını yürütür ve sorguyu geçmişe kaydeder.
     */
    fun submitSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: _searchState.value.query).trim()
        if (q.isEmpty()) return
        suggestionJob?.cancel()
        searchJob?.cancel()
        paginationJob?.cancel()

        viewModelScope.launch {
            settingsPrefs.addSearchQuery(q)
            loadHomeFeed(forceRefresh = true, silent = true)
        }

        _searchState.value = _searchState.value.copy(
            query = q,
            suggestions = emptyList(),
            isSearching = true,
            errorMessage = null,
            hasSearched = true,
            nextPage = null
        )

        searchJob = viewModelScope.launch {
            runCatching {
                youTubeRepository.search(q)
            }.onSuccess { page ->
                _searchState.value = _searchState.value.copy(
                    results = page.items,
                    nextPage = page.nextPage,
                    isSearching = false,
                    errorMessage = null
                )
            }.onFailure { err ->
                Log.e(TAG, "Arama başarısız: ${err.message}", err)
                val msg = appContext.getString(
                    R.string.search_error_prefix,
                    err.localizedMessage ?: "Network error"
                )
                _searchState.value = _searchState.value.copy(
                    isSearching = false,
                    errorMessage = msg
                )
                _snackbarEvents.tryEmit(msg)
            }
        }
    }

    /**
     * Kullanıcı listenin sonuna kaydırdığında getNextPage() ile sonraki sonuçları yükler.
     */
    fun loadNextPage() {
        val current = _searchState.value
        val pageToken = current.nextPage ?: return
        if (current.isSearching || current.isLoadingMore || current.query.isBlank()) return

        _searchState.value = current.copy(isLoadingMore = true)
        paginationJob?.cancel()
        paginationJob = viewModelScope.launch {
            runCatching {
                youTubeRepository.fetchNextPage(current.query, pageToken)
            }.onSuccess { pageResult ->
                val merged = (current.results + pageResult.items).distinctBy { it.videoWatchUrl }
                _searchState.value = _searchState.value.copy(
                    results = merged,
                    nextPage = pageResult.nextPage,
                    isLoadingMore = false
                )
            }.onFailure { err ->
                Log.e(TAG, "Sonraki sayfa yüklenemedi: ${err.message}", err)
                _searchState.value = _searchState.value.copy(isLoadingMore = false)
                _snackbarEvents.tryEmit(
                    appContext.getString(
                        R.string.search_error_prefix,
                        err.localizedMessage ?: "Pagination error"
                    )
                )
            }
        }
    }

    /**
     * Arama sonucunda ses önizlemesini başlatır veya oynat/duraklat arasında geçiş yapar.
     */
    fun onPreviewClicked(track: YouTubeTrackResult) {
        val active = previewState.value.activeTrack
        if (active?.videoWatchUrl == track.videoWatchUrl) {
            playerController.togglePreviewPlayPause()
            return
        }

        val searchQueue = _searchState.value.results.map { it.toTrackRef() }
        val index = searchQueue.indexOfFirst { it.key == track.videoWatchUrl }.coerceAtLeast(0)
        startRemoteTrackStream(
            track = track,
            queue = searchQueue.ifEmpty { listOf(track.toTrackRef()) },
            queueIndex = index,
            sourceType = PlaybackSourceType.PREVIEW
        )
    }

    /**
     * Uzak bir YouTube parçasını akış URL'si üzerinden önizler veya kuyrukta oynatır.
     */
    private fun startRemoteTrackStream(
        track: YouTubeTrackResult,
        queue: List<AuraTrackRef>,
        queueIndex: Int,
        sourceType: PlaybackSourceType,
        initialPositionMs: Long = 0L
    ) {
        _isMiniPlayerDismissed.value = false
        streamPlaybackJob?.cancel()
        viewModelScope.launch {
            settingsPrefs.addRecentlyPlayedTrack(track.toTrackRef())
        }
        playerController.setPreviewLoading(
            track = track,
            queue = queue,
            queueIndex = queueIndex,
            sourceType = sourceType,
            initialPositionMs = initialPositionMs
        )
        streamPlaybackJob = viewModelScope.launch {
            runCatching {
                youTubeRepository.extractDirectAudioStream(
                    videoWatchUrl = track.videoWatchUrl,
                    targetBitrateKbps = settingsState.value.defaultMp3Quality.kbps,
                    fastMode = settingsState.value.fastDownloadEnabled,
                    serverMode = settingsState.value.downloadServerMode
                )
            }.onSuccess { directStream ->
                playerController.startPreviewStream(
                    track = track,
                    directStreamUrl = directStream.url,
                    queue = queue,
                    queueIndex = queueIndex,
                    sourceType = sourceType,
                    initialPositionMs = initialPositionMs
                )
            }.onFailure { err ->
                if (err.message == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE) {
                    Log.w(TAG, "Önizleme IP engeli [${track.videoWatchUrl}]: ${err.message}")
                } else {
                    Log.e(TAG, "Önizleme akış URL'si alınamadı [${track.videoWatchUrl}]: ${err.message}", err)
                }
                playerController.reportPreviewError(
                    err.localizedMessage ?: "Doğrudan ses akışı bulunamadı.",
                    err
                )
            }
        }
    }

    /**
     * Aktif ses önizlemesini durdurur.
     */
    fun stopPreview() {
        playerController.stopPreview()
    }

    /**
     * Aktif oynatımı durdurur, kuyruğu temizler, kalıcı son çalan kaydını siler ve mini oynatıcıyı kapatır.
     */
    fun stopAndClearPlayback() {
        lastPersistedTrackId = null
        lastPersistedPosMs = -1L
        playerController.stopAndClearPlayback()
        viewModelScope.launch {
            settingsPrefs.clearLastPlayedTrack()
        }
    }

    /**
     * Uygulama başlangıcında DataStore'daki son çalan YEREL parçayı doğrular ve "Şimdi Çalıyor" sekmesine geri yükler.
     */
    private suspend fun restoreLastPlayedTrackOnStartup() {
        val saved = settingsPrefs.lastPlayedTrackFlow.first() ?: return
        val localPath = saved.localFilePath
        if (localPath.isNullOrBlank()) {
            settingsPrefs.clearLastPlayedTrack()
            return
        }
        val fileExists = withContext(Dispatchers.IO) { File(localPath).exists() }
        if (!fileExists) {
            settingsPrefs.clearLastPlayedTrack()
            _snackbarEvents.tryEmit(appContext.getString(R.string.last_played_track_not_found))
            return
        }

        val trackRef = AuraTrackRef(
            key = saved.trackId,
            title = saved.title,
            channelName = saved.artist,
            thumbnailUrl = saved.thumbnailUrl,
            durationMs = saved.durationMs,
            videoWatchUrl = saved.videoWatchUrl,
            localFilePath = saved.localFilePath,
            mediaTypeName = saved.mediaTypeName
        )
        val sourceType = runCatching { PlaybackSourceType.valueOf(saved.sourceTypeName) }
            .getOrDefault(PlaybackSourceType.LIBRARY)
        lastPersistedTrackId = trackRef.key
        lastPersistedPosMs = saved.positionMs
        playerController.restoreLastPlayedTrack(
            track = trackRef,
            positionMs = saved.positionMs,
            durationMs = saved.durationMs,
            sourceType = sourceType
        )
    }

    /**
     * Geri yüklenmiş son çalan yerel parçada Oynat düğmesine basıldığında dosyanın varlığını doğrulayıp kaldığı yerden başlatır.
     */
    private fun resumeRestoredTrack(state: NowPlayingState) {
        val track = state.activeTrack ?: return
        _isMiniPlayerDismissed.value = false
        viewModelScope.launch {
            settingsPrefs.addRecentlyPlayedTrack(track)
            val localPath = track.localFilePath
            if (!localPath.isNullOrBlank()) {
                val fileExists = withContext(Dispatchers.IO) { File(localPath).exists() }
                if (!fileExists) {
                    settingsPrefs.clearLastPlayedTrack()
                    playerController.stopAndClearPlayback()
                    refreshLibrary()
                    _snackbarEvents.tryEmit(appContext.getString(R.string.last_played_track_not_found))
                    return@launch
                }
                val loadedItems = _rawLibraryItems.value.ifEmpty {
                    libraryRepository.loadLibraryMedia().also { _rawLibraryItems.value = it }
                }
                val matchedLocal = findLocalMediaForRef(track, loadedItems)
                if (matchedLocal == null) {
                    settingsPrefs.clearLastPlayedTrack()
                    playerController.stopAndClearPlayback()
                    _snackbarEvents.tryEmit(appContext.getString(R.string.last_played_track_not_found))
                    return@launch
                }
                if (matchedLocal.mediaType == MediaType.VIDEO) {
                    playerController.playLibraryItem(
                        item = matchedLocal,
                        uriSchemeMode = settingsState.value.uriSchemeMode,
                        initialPositionMs = state.positionMs
                    )
                } else {
                    val normalizedQueue = state.queue.mapNotNull { ref ->
                        findLocalMediaForRef(ref, loadedItems)?.takeIf { it.mediaType == MediaType.AUDIO }?.let { local ->
                            ref.copy(localFilePath = local.filePath)
                        }
                    }
                    val targetQueue = if (normalizedQueue.any { it.key == track.key }) {
                        normalizedQueue
                    } else {
                        listOf(track.copy(localFilePath = matchedLocal.filePath))
                    }
                    val startIdx = targetQueue.indexOfFirst { it.key == track.key }.coerceAtLeast(0)
                    playerController.playLocalAudioQueue(
                        queue = targetQueue,
                        libraryItems = loadedItems,
                        startIndex = startIdx,
                        uriSchemeMode = settingsState.value.uriSchemeMode,
                        sourceType = state.sourceType,
                        initialPositionMs = state.positionMs
                    )
                }
                return@launch
            }

            settingsPrefs.clearLastPlayedTrack()
            playerController.stopAndClearPlayback()
            _snackbarEvents.tryEmit(appContext.getString(R.string.last_played_track_not_found))
        }
    }

    /**
     * Ayarlardaki varsayılan kaliteyi kullanarak alt sayfa açmadan akıllı MP3 indirmeyi başlatır.
     */
    fun startSmartMp3Download(track: YouTubeTrackResult) {
        startMp3Download(track, settingsState.value.defaultMp3Quality)
    }

    /**
     * Seçilen bit hızında MP3 indirme ve LAME dönüştürme işlemini (en fazla 3 eşzamanlı görev) başlatır.
     */
    fun startMp3Download(track: YouTubeTrackResult, quality: Mp3Quality) {
        val mediaLabel = MediaDownloadManager.formatQualityBadge(appContext, quality)
        if (downloadManager.isTrackDownloading(track.videoWatchUrl, mediaLabel)) {
            _snackbarEvents.tryEmit(appContext.getString(R.string.download_already_in_queue))
            return
        }

        val taskId = "mp3_${track.videoWatchUrl.hashCode()}_${quality.kbps}_${UUID.randomUUID().toString().take(8)}"
        val job = viewModelScope.launch {
            try {
                val previewUrl = playerController.getCurrentPreviewStreamUrl(track.videoWatchUrl)
                val isFast = settingsState.value.fastDownloadEnabled
                val serverMode = settingsState.value.downloadServerMode
                val result = downloadManager.downloadAudioAsMp3(
                    track = track,
                    quality = quality,
                    fastDownload = isFast,
                    reuseStreamUrl = previewUrl,
                    serverMode = serverMode,
                    taskId = taskId
                )
                when (result) {
                    is DownloadProgressState.Completed -> {
                        refreshLibrary()
                        val msg = result.warningMessage
                            ?: appContext.getString(R.string.download_complete_body, result.title)
                        _snackbarEvents.tryEmit(msg)
                        viewModelScope.launch {
                            delay(1000L)
                            downloadManager.removeTask(taskId)
                        }
                    }
                    is DownloadProgressState.Failed -> {
                        val msg = if (result.errorMessage == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE) {
                            result.errorMessage
                        } else {
                            "MP3 indirme hatası: ${result.errorMessage}"
                        }
                        _snackbarEvents.tryEmit(msg)
                    }
                    else -> Unit
                }
            } finally {
                downloadJobs.remove(taskId)
            }
        }
        downloadJobs[taskId] = job
    }

    /**
     * MP4 çözünürlük alt sayfasını açar ve mevcut video akışlarını getirir.
     */
    fun openMp4ResolutionSheet(track: YouTubeTrackResult) {
        _sheetsState.value = _sheetsState.value.copy(
            mp4TargetTrack = track,
            mp4Resolutions = emptyList(),
            isLoadingMp4Resolutions = true
        )
        viewModelScope.launch {
            runCatching {
                val isFast = settingsState.value.fastDownloadEnabled
                val serverMode = settingsState.value.downloadServerMode
                youTubeRepository.extractAvailableVideoStreams(
                    videoWatchUrl = track.videoWatchUrl,
                    fastMode = isFast,
                    serverMode = serverMode
                )
            }.onSuccess { options ->
                _sheetsState.value = _sheetsState.value.copy(
                    mp4Resolutions = options,
                    isLoadingMp4Resolutions = false
                )
            }.onFailure { err ->
                if (err.message == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE) {
                    Log.w(TAG, "Video çözünürlükleri IP engeli [${track.videoWatchUrl}]: ${err.message}")
                } else {
                    Log.e(TAG, "Video çözünürlükleri alınamadı [${track.videoWatchUrl}]: ${err.message}", err)
                }
                _sheetsState.value = _sheetsState.value.copy(
                    mp4Resolutions = emptyList(),
                    isLoadingMp4Resolutions = false
                )
                val errMsg = err.localizedMessage ?: err.message ?: "Bilinmeyen hata"
                val snackbarMsg = if (errMsg == YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE) {
                    YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE
                } else {
                    "Video akışları alınamadı: $errMsg"
                }
                _snackbarEvents.tryEmit(snackbarMsg)
            }
        }
    }

    /**
     * MP4 çözünürlük alt sayfasını kapatır.
     */
    fun dismissMp4ResolutionSheet() {
        _sheetsState.value = _sheetsState.value.copy(
            mp4TargetTrack = null,
            mp4Resolutions = emptyList(),
            isLoadingMp4Resolutions = false
        )
    }

    /**
     * Seçilen çözünürlükteki MP4 videoyu mevcut indirmeleri iptal etmeden kuyruğa ekler.
     */
    fun startMp4Download(track: YouTubeTrackResult, option: VideoResolutionOption) {
        dismissMp4ResolutionSheet()
        if (downloadManager.isTrackDownloading(track.videoWatchUrl, option.resolutionLabel)) {
            _snackbarEvents.tryEmit(appContext.getString(R.string.download_already_in_queue))
            return
        }

        val taskId = "mp4_${track.videoWatchUrl.hashCode()}_${option.resolutionLabel}_${UUID.randomUUID().toString().take(8)}"
        val job = viewModelScope.launch {
            try {
                val isFast = settingsState.value.fastDownloadEnabled
                val serverMode = settingsState.value.downloadServerMode
                val result = downloadManager.downloadVideoAsMp4(
                    track = track,
                    option = option,
                    fastDownload = isFast,
                    serverMode = serverMode,
                    taskId = taskId
                )
                when (result) {
                    is DownloadProgressState.Completed -> {
                        refreshLibrary()
                        _snackbarEvents.tryEmit(
                            appContext.getString(R.string.download_complete_body, result.title)
                        )
                        viewModelScope.launch {
                            delay(1000L)
                            downloadManager.removeTask(taskId)
                        }
                    }
                    is DownloadProgressState.Failed -> {
                        _snackbarEvents.tryEmit(result.errorMessage)
                    }
                    else -> Unit
                }
            } finally {
                downloadJobs.remove(taskId)
            }
        }
        downloadJobs[taskId] = job
    }

    /**
     * Aktif İndirmeler alt sayfasını açar.
     */
    fun openActiveDownloadsSheet() {
        _sheetsState.value = _sheetsState.value.copy(showActiveDownloadsSheet = true)
    }

    /**
     * Aktif İndirmeler alt sayfasını kapatır.
     */
    fun dismissActiveDownloadsSheet() {
        _sheetsState.value = _sheetsState.value.copy(showActiveDownloadsSheet = false)
    }

    /**
     * Başarısız olan belirli bir indirme görevini Piped/Invidious yedek sunucularıyla yeniden dener.
     */
    fun retryDownloadTask(item: DownloadTaskItem) {
        downloadManager.removeTask(item.taskId)
        YouTubeRepository.invalidateCachedStreams(item.track.videoWatchUrl)
        val taskId = item.taskId
        val job = viewModelScope.launch {
            try {
                if (item.isAudio) {
                    val quality = item.mp3Quality ?: settingsState.value.defaultMp3Quality
                    val result = downloadManager.downloadAudioAsMp3(
                        track = item.track,
                        quality = quality,
                        fastDownload = false,
                        reuseStreamUrl = null,
                        serverMode = DownloadServerMode.PROXY_FALLBACK,
                        taskId = taskId
                    )
                    when (result) {
                        is DownloadProgressState.Completed -> {
                            refreshLibrary()
                            val msg = result.warningMessage
                                ?: appContext.getString(R.string.download_complete_body, result.title)
                            _snackbarEvents.tryEmit(msg)
                            viewModelScope.launch {
                                delay(1000L)
                                downloadManager.removeTask(taskId)
                            }
                        }
                        is DownloadProgressState.Failed -> {
                            _snackbarEvents.tryEmit(result.errorMessage)
                        }
                        else -> Unit
                    }
                } else {
                    val option = item.videoOption ?: return@launch
                    val result = downloadManager.downloadVideoAsMp4(
                        track = item.track,
                        option = option,
                        fastDownload = false,
                        serverMode = DownloadServerMode.PROXY_FALLBACK,
                        forceProxyResolve = true,
                        taskId = taskId
                    )
                    when (result) {
                        is DownloadProgressState.Completed -> {
                            refreshLibrary()
                            _snackbarEvents.tryEmit(
                                appContext.getString(R.string.download_complete_body, result.title)
                            )
                            viewModelScope.launch {
                                delay(1000L)
                                downloadManager.removeTask(taskId)
                            }
                        }
                        is DownloadProgressState.Failed -> {
                            _snackbarEvents.tryEmit(result.errorMessage)
                        }
                        else -> Unit
                    }
                }
            } finally {
                downloadJobs.remove(taskId)
            }
        }
        downloadJobs[taskId] = job
    }

    /**
     * Belirli bir aktif indirmeyi hemen iptal eder, kısmi dosyaları temizler ve 1 sn bildirim gösterir.
     */
    fun cancelDownloadTask(taskId: String) {
        downloadManager.cancelDownload(taskId)
        downloadJobs.remove(taskId)?.cancel()
        _snackbarEvents.tryEmit(appContext.getString(R.string.download_cancelled_toast))
    }

    /**
     * Tamamlanmış veya başarısız tek bir indirme satırını listeden kaldırır.
     */
    fun dismissDownloadTask(taskId: String) {
        downloadManager.removeTask(taskId)
        if (downloadManager.activeDownloads.value.isEmpty()) {
            dismissActiveDownloadsSheet()
        }
    }

    /**
     * Devam eden tüm indirmeleri iptal eder.
     */
    fun cancelActiveDownload() {
        downloadManager.cancelActiveDownload()
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        _snackbarEvents.tryEmit(appContext.getString(R.string.download_cancelled_toast))
    }

    /**
     * İndirme durum bandını sıfırlar.
     */
    fun dismissDownloadBanner() {
        downloadManager.resetDownloadState()
    }

    /**
     * Kütüphaneyi MediaStore ve yerel Aura klasörlerinden yeniden tarar.
     */
    fun refreshLibrary() {
        _isLibraryLoading.value = true
        viewModelScope.launch {
            val loaded = libraryRepository.loadLibraryMedia()
            _rawLibraryItems.value = loaded
            _isLibraryLoading.value = false
        }
    }

    /**
     * Kütüphane içi arama çubuğu sorgusunu gerçek zamanlı günceller.
     */
    fun onLibrarySearchQueryChanged(query: String) {
        _librarySearchQuery.value = query
    }

    /**
     * Kütüphane sıralama alt sayfasını açar.
     */
    fun openLibrarySortSheet() {
        _sheetsState.value = _sheetsState.value.copy(showLibrarySortSheet = true)
    }

    /**
     * Kütüphane sıralama alt sayfasını kapatır.
     */
    fun dismissLibrarySortSheet() {
        _sheetsState.value = _sheetsState.value.copy(showLibrarySortSheet = false)
    }

    /**
     * Seçilen kütüphane sıralama ölçütünü DataStore'a kaydeder.
     */
    fun updateLibrarySortOption(option: LibrarySortOption) {
        dismissLibrarySortSheet()
        viewModelScope.launch {
            settingsPrefs.setLibrarySortOption(option)
        }
    }

    /**
     * Kütüphane öğesine tıklandığında oynatımı başlatır; video ise tam ekran oynatıcıya geçişi tetikler.
     */
    fun onLibraryItemSelected(
        item: DownloadedMediaItem,
        onOpenVideoPlayer: (String) -> Unit
    ) {
        _isMiniPlayerDismissed.value = false
        if (item.mediaType == MediaType.VIDEO) {
            activeVideoItem = item
            playerController.playLibraryItem(item, settingsState.value.uriSchemeMode)
            onOpenVideoPlayer(item.displayName)
        } else {
            val active = libraryPlayerState.value.activeItem
            if (active?.id == item.id && nowPlayingState.value.sourceType == PlaybackSourceType.LIBRARY) {
                playerController.toggleNowPlayingPlayPause()
            } else {
                val defaultChannel = appContext.getString(R.string.library_channel_local)
                val visibleSource = libraryState.value.displayedItems.ifEmpty { libraryState.value.items }
                val audioItems = visibleSource.filter { it.mediaType == MediaType.AUDIO }
                val queue = audioItems.map { it.toTrackRef(defaultChannel) }
                val startIndex = audioItems.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                playerController.playLocalAudioQueue(
                    queue = queue,
                    libraryItems = libraryState.value.items,
                    startIndex = startIndex,
                    uriSchemeMode = settingsState.value.uriSchemeMode,
                    sourceType = PlaybackSourceType.LIBRARY
                )
            }
        }
    }

    /**
     * Kütüphane ekranındaki üst filtre sekmesini (Tümü / Favoriler / Çalma Listeleri) günceller.
     */
    fun selectLibraryFilter(tab: LibraryFilterTab) {
        _selectedLibraryFilter.value = tab
    }

    /**
     * Arama sonucunu favorilere ekler veya favorilerden çıkarır.
     */
    fun toggleFavoriteSearchTrack(track: YouTubeTrackResult) {
        toggleFavoriteTrackRef(track.toTrackRef())
    }

    /**
     * Kütüphane parçasını favorilere ekler veya favorilerden çıkarır.
     */
    fun toggleFavoriteLibraryItem(item: DownloadedMediaItem) {
        val defaultChannel = appContext.getString(R.string.library_channel_local)
        toggleFavoriteTrackRef(item.toTrackRef(defaultChannel))
    }

    /**
     * AuraTrackRef öğesini DataStore üzerinde favorilere ekler veya çıkarır.
     */
    fun toggleFavoriteTrackRef(track: AuraTrackRef) {
        viewModelScope.launch {
            collectionsRepository.toggleFavorite(track)
        }
    }

    /**
     * Favoriler sekmesinden bir parça seçildiğinde yerel veya uzak oynatmayı başlatır.
     */
    fun onFavoriteTrackSelected(
        track: AuraTrackRef,
        onOpenVideoPlayer: (String) -> Unit
    ) {
        val favorites = filteredFavoritesState.value.ifEmpty { favoritesState.value }
        val index = favorites.indexOfFirst { it.key == track.key }.coerceAtLeast(0)
        playTrackCollection(
            tracks = favorites,
            startIndex = index,
            sourceType = PlaybackSourceType.FAVORITES,
            forceShuffle = null,
            onOpenVideoPlayer = onOpenVideoPlayer
        )
    }

    /**
     * Çalma listesinden belirli bir parçayı veya tüm listeyi (sıralı/karışık) oynatır.
     */
    fun playPlaylist(
        playlist: AuraPlaylist,
        startIndex: Int = 0,
        shuffle: Boolean? = null,
        onOpenVideoPlayer: (String) -> Unit
    ) {
        if (playlist.tracks.isEmpty()) return
        val chosenIndex = if (shuffle == true && startIndex == 0 && playlist.tracks.size > 1) {
            playlist.tracks.indices.random()
        } else {
            startIndex.coerceIn(0, playlist.tracks.lastIndex)
        }
        playTrackCollection(
            tracks = playlist.tracks,
            startIndex = chosenIndex,
            sourceType = PlaybackSourceType.PLAYLIST,
            forceShuffle = shuffle,
            onOpenVideoPlayer = onOpenVideoPlayer
        )
    }

    /**
     * Verilen parça koleksiyonunu yerel ExoPlayer kuyruğu veya karma/uzak kuyruk olarak oynatır.
     */
    private fun playTrackCollection(
        tracks: List<AuraTrackRef>,
        startIndex: Int,
        sourceType: PlaybackSourceType,
        forceShuffle: Boolean?,
        onOpenVideoPlayer: (String) -> Unit
    ) {
        if (tracks.isEmpty()) return
        _isMiniPlayerDismissed.value = false
        val target = tracks[startIndex.coerceIn(0, tracks.lastIndex)]
        val localItems = libraryState.value.items
        val matchedLocal = findLocalMediaForRef(target, localItems)

        if (matchedLocal != null && matchedLocal.mediaType == MediaType.VIDEO) {
            activeVideoItem = matchedLocal
            playerController.playLibraryItem(matchedLocal, settingsState.value.uriSchemeMode)
            onOpenVideoPlayer(matchedLocal.displayName)
            return
        }

        if (forceShuffle != null) {
            playerController.setShuffleEnabled(forceShuffle)
        }

        val allAreLocalAudio = tracks.all { ref ->
            val local = findLocalMediaForRef(ref, localItems)
            local != null && local.mediaType == MediaType.AUDIO
        }

        if (allAreLocalAudio) {
            val activeKey = nowPlayingState.value.activeTrack?.key
            if (forceShuffle == null && activeKey == target.key && nowPlayingState.value.sourceType == sourceType) {
                playerController.toggleNowPlayingPlayPause()
                return
            }
            val normalizedQueue = tracks.map { ref ->
                val local = findLocalMediaForRef(ref, localItems)!!
                ref.copy(localFilePath = local.filePath)
            }
            playerController.playLocalAudioQueue(
                queue = normalizedQueue,
                libraryItems = localItems,
                startIndex = startIndex,
                uriSchemeMode = settingsState.value.uriSchemeMode,
                sourceType = sourceType,
                forceShuffle = forceShuffle
            )
            return
        }

        playQueueTrackRef(
            track = target,
            index = startIndex,
            queue = tracks,
            sourceType = sourceType
        )
    }

    /**
     * Kuyruktaki tekil bir AuraTrackRef öğesini (yerel veya uzak) oynatır.
     */
    private fun playQueueTrackRef(
        track: AuraTrackRef,
        index: Int,
        queue: List<AuraTrackRef>,
        sourceType: PlaybackSourceType
    ) {
        _isMiniPlayerDismissed.value = false
        val localItems = libraryState.value.items
        val matchedLocal = findLocalMediaForRef(track, localItems)
        if (matchedLocal != null) {
            playerController.playLocalAudioQueue(
                queue = listOf(track.copy(localFilePath = matchedLocal.filePath)),
                libraryItems = localItems,
                startIndex = 0,
                uriSchemeMode = settingsState.value.uriSchemeMode,
                sourceType = sourceType
            )
            return
        }

        val watchUrl = track.videoWatchUrl
        if (!watchUrl.isNullOrBlank()) {
            val ytTrack = YouTubeTrackResult(
                id = track.key.hashCode().toString(),
                title = track.title,
                channelName = track.channelName,
                durationSeconds = (track.durationMs / 1000L).coerceAtLeast(0L),
                thumbnailUrl = track.thumbnailUrl,
                videoWatchUrl = watchUrl
            )
            startRemoteTrackStream(
                track = ytTrack,
                queue = queue,
                queueIndex = index,
                sourceType = sourceType
            )
        }
    }

    /**
     * AuraTrackRef için eşleşen yerel indirilen medya öğesini bulur.
     */
    private fun findLocalMediaForRef(
        ref: AuraTrackRef,
        localItems: List<DownloadedMediaItem>
    ): DownloadedMediaItem? {
        return localItems.firstOrNull { item ->
            (ref.localFilePath != null && item.filePath == ref.localFilePath) ||
                item.filePath == ref.key ||
                item.id == ref.key
        }
    }

    /**
     * Arama sonucundan "Çalma listesine ekle" alt sayfasını açar.
     */
    fun openAddToPlaylistFromSearch(track: YouTubeTrackResult) {
        _sheetsState.value = _sheetsState.value.copy(playlistTargetTrack = track.toTrackRef())
    }

    /**
     * Kütüphane öğesinden "Çalma listesine ekle" alt sayfasını açar.
     */
    fun openAddToPlaylistFromLibrary(item: DownloadedMediaItem) {
        val defaultChannel = appContext.getString(R.string.library_channel_local)
        _sheetsState.value = _sheetsState.value.copy(playlistTargetTrack = item.toTrackRef(defaultChannel))
    }

    /**
     * Genel AuraTrackRef öğesinden "Çalma listesine ekle" alt sayfasını açar.
     */
    fun openAddToPlaylistSheet(track: AuraTrackRef) {
        _sheetsState.value = _sheetsState.value.copy(playlistTargetTrack = track)
    }

    /**
     * "Çalma listesine ekle" alt sayfasını kapatır.
     */
    fun dismissAddToPlaylistSheet() {
        _sheetsState.value = _sheetsState.value.copy(playlistTargetTrack = null)
    }

    /**
     * Yeni çalma listesi oluşturma penceresini açar.
     */
    fun openCreatePlaylistDialog() {
        _sheetsState.value = _sheetsState.value.copy(showCreatePlaylistDialog = true)
    }

    /**
     * Yeni çalma listesi oluşturma penceresini kapatır.
     */
    fun dismissCreatePlaylistDialog() {
        _sheetsState.value = _sheetsState.value.copy(showCreatePlaylistDialog = false)
    }

    /**
     * Yeni çalma listesi oluşturur ve DataStore'a kaydeder.
     */
    fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        dismissCreatePlaylistDialog()
        viewModelScope.launch {
            collectionsRepository.createPlaylist(clean)
        }
    }

    /**
     * Var olan bir çalma listesine parça ekler.
     */
    fun addTrackToPlaylist(playlist: AuraPlaylist, track: AuraTrackRef) {
        dismissAddToPlaylistSheet()
        viewModelScope.launch {
            collectionsRepository.addTrackToPlaylist(playlist.id, track)
            _snackbarEvents.tryEmit(appContext.getString(R.string.playlist_added_toast, playlist.name))
        }
    }

    /**
     * Yeni çalma listesi oluşturup seçili parçayı içine ekler.
     */
    fun createPlaylistAndAddTrack(name: String, track: AuraTrackRef) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        dismissAddToPlaylistSheet()
        viewModelScope.launch {
            val created = collectionsRepository.createPlaylistWithTrack(clean, track)
            _snackbarEvents.tryEmit(appContext.getString(R.string.playlist_added_toast, created.name))
        }
    }

    /**
     * Çalma listesinden belirtilen parçayı çıkarır.
     */
    fun removeTrackFromPlaylist(playlist: AuraPlaylist, trackKey: String) {
        viewModelScope.launch {
            collectionsRepository.removeTrackFromPlaylist(playlist.id, trackKey)
            _snackbarEvents.tryEmit(appContext.getString(R.string.playlist_removed_toast, playlist.name))
        }
    }

    /**
     * Çalma listesi silme onay penceresini açar.
     */
    fun requestDeletePlaylist(playlist: AuraPlaylist) {
        _sheetsState.value = _sheetsState.value.copy(deleteConfirmPlaylist = playlist)
    }

    /**
     * Çalma listesi silme onay penceresini kapatır.
     */
    fun dismissDeletePlaylistDialog() {
        _sheetsState.value = _sheetsState.value.copy(deleteConfirmPlaylist = null)
    }

    /**
     * Onaylanan çalma listesini kalıcı olarak siler.
     */
    fun confirmDeletePlaylist() {
        val target = _sheetsState.value.deleteConfirmPlaylist ?: return
        dismissDeletePlaylistDialog()
        viewModelScope.launch {
            collectionsRepository.deletePlaylist(target.id)
        }
    }

    /**
     * Kütüphane parçası silme onay penceresini açar.
     */
    fun requestDeleteLibraryTrack(item: DownloadedMediaItem) {
        _sheetsState.value = _sheetsState.value.copy(deleteConfirmLibraryItem = item)
    }

    /**
     * Kütüphane parçası silme onay penceresini kapatır.
     */
    fun dismissDeleteLibraryTrackDialog() {
        _sheetsState.value = _sheetsState.value.copy(deleteConfirmLibraryItem = null)
    }

    /**
     * Onaylanan indirilen parçayı cihazdan siler, çalıyorsa oynatmayı durdurur,
     * kütüphane listesinden, favorilerden ve tüm çalma listelerinden kaldırır.
     */
    fun confirmDeleteLibraryTrack() {
        val target = _sheetsState.value.deleteConfirmLibraryItem ?: return
        dismissDeleteLibraryTrackDialog()
        viewModelScope.launch {
            val keysToMatch = buildSet {
                if (target.filePath.isNotBlank()) add(target.filePath)
                if (target.id.isNotBlank()) add(target.id)
            }

            // Silinecek parça şu anda çalıyorsa veya video oynatıcıdaysa önce oynatmayı durdur
            val nowPlaying = playerController.nowPlayingState.value
            val activeLib = playerController.libraryState.value.activeItem
            val activeTrack = nowPlaying.activeTrack
            val isTargetActive = activeLib?.id == target.id ||
                (target.filePath.isNotBlank() && activeLib?.filePath == target.filePath) ||
                (activeTrack != null && (activeTrack.key in keysToMatch || activeTrack.localFilePath in keysToMatch)) ||
                activeVideoItem?.id == target.id ||
                (target.filePath.isNotBlank() && activeVideoItem?.filePath == target.filePath)

            if (isTargetActive) {
                activeVideoItem = null
                playerController.stopAndClearPlayback()
            }

            // Son çalınan parça önbelleği silinen dosyayı işaret ediyorsa temizle
            val savedLastPlayed = settingsPrefs.lastPlayedTrackFlow.first()
            if (savedLastPlayed != null &&
                (savedLastPlayed.trackId in keysToMatch || savedLastPlayed.localFilePath in keysToMatch)
            ) {
                settingsPrefs.clearLastPlayedTrack()
            }

            val deleted = libraryRepository.deleteMediaItem(target)
            if (deleted) {
                if (_infoDialogItem.value?.id == target.id) {
                    dismissTrackInfoDialog()
                }
                _rawLibraryItems.value = _rawLibraryItems.value.filterNot { item ->
                    item.id == target.id || (target.filePath.isNotBlank() && item.filePath == target.filePath)
                }
                collectionsRepository.removeTrackFromAllCollections(keysToMatch)
                refreshLibrary()
                val cleanTitle = target.displayName.substringBeforeLast('.').ifBlank { target.displayName }
                _snackbarEvents.tryEmit(appContext.getString(R.string.library_track_deleted_toast, cleanTitle))
            } else {
                _snackbarEvents.tryEmit(appContext.getString(R.string.library_track_delete_failed_toast))
            }
        }
    }

    /**
     * Parça bilgi penceresini açar ve ses dosyası için gerekirse ilk 5 sn RMS genliğini hesaplar.
     */
    fun openTrackInfoDialog(item: DownloadedMediaItem) {
        _infoDialogItem.value = item
        _isComputingRms.value = item.mediaType == MediaType.AUDIO && item.rmsAmplitude == null
        if (item.mediaType == MediaType.AUDIO && item.rmsAmplitude == null) {
            viewModelScope.launch {
                val rms = libraryRepository.getOrComputeRms(item)
                val updatedItem = item.copy(rmsAmplitude = rms)
                _rawLibraryItems.value = _rawLibraryItems.value.map {
                    if (it.id == item.id) updatedItem else it
                }
                _infoDialogItem.value = updatedItem
                _isComputingRms.value = false
            }
        }
    }

    /**
     * Parça bilgi penceresini kapatır.
     */
    fun dismissTrackInfoDialog() {
        _infoDialogItem.value = null
        _isComputingRms.value = false
    }

    /**
     * Tam ekran video oynatıcıdan geri dönüldüğünde oynatımı durdurur.
     */
    fun closeVideoPlayer() {
        activeVideoItem = null
        playerController.stopLibraryPlayback()
    }

    /**
     * Ekolayzır alt sayfasını açar.
     */
    fun openEqualizerSheet() {
        _sheetsState.value = _sheetsState.value.copy(showEqualizerSheet = true)
    }

    /**
     * Ekolayzır alt sayfasını kapatır.
     */
    fun dismissEqualizerSheet() {
        _sheetsState.value = _sheetsState.value.copy(showEqualizerSheet = false)
    }

    /**
     * Ekolayzırı açar/kapatır ve DataStore'a kaydeder.
     */
    fun toggleEqualizerEnabled(enabled: Boolean) {
        val updated = playerController.equalizerManager.setEnabled(enabled)
        viewModelScope.launch {
            settingsPrefs.setEqualizerState(
                enabled = updated.enabled,
                presetIndex = updated.selectedPresetIndex,
                bandLevelsMb = updated.bandLevelsMb
            )
        }
    }

    /**
     * Hazır ekolayzır ön ayarını uygular ve DataStore'a kaydeder.
     */
    fun selectEqualizerPreset(preset: EqualizerPreset) {
        val updated = playerController.equalizerManager.applyPreset(preset)
        viewModelScope.launch {
            settingsPrefs.setEqualizerState(
                enabled = updated.enabled,
                presetIndex = updated.selectedPresetIndex,
                bandLevelsMb = updated.bandLevelsMb
            )
        }
    }

    /**
     * Belirli bir frekans bandı seviyesini günceller ve DataStore'a kaydeder.
     */
    fun setEqualizerBandLevel(bandIndex: Int, levelMb: Int) {
        val updated = playerController.equalizerManager.setBandLevel(bandIndex, levelMb)
        viewModelScope.launch {
            settingsPrefs.setEqualizerState(
                enabled = updated.enabled,
                presetIndex = updated.selectedPresetIndex,
                bandLevelsMb = updated.bandLevelsMb
            )
        }
    }

    /**
     * Uygulama dilini değiştirir ve DataStore'a kaydeder.
     */
    fun updateLanguage(languageCode: String) {
        viewModelScope.launch {
            settingsPrefs.setLanguage(languageCode)
            loadHomeFeed(forceRefresh = true, silent = true)
        }
    }

    /**
     * Varsayılan MP3 kalitesini günceller.
     */
    fun updateDefaultMp3Quality(quality: Mp3Quality) {
        viewModelScope.launch {
            settingsPrefs.setDefaultMp3Quality(quality)
        }
    }

    /**
     * Karanlık/Aydınlık mod tercihini günceller.
     */
    fun updateDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsPrefs.setDarkMode(enabled)
        }
    }

    /**
     * 6 temadan birini seçer ve DataStore'a kaydeder.
     */
    fun updateSelectedTheme(theme: AuraThemeType) {
        viewModelScope.launch {
            settingsPrefs.setSelectedTheme(theme)
        }
    }

    /**
     * İlk açılış tanıtımını tamamlanmış olarak işaretler.
     */
    fun completeOnboarding() {
        viewModelScope.launch {
            settingsPrefs.setOnboardingCompleted(true)
        }
    }

    /**
     * Kütüphane oynatıcısı URI şeması (file:// vs content://) tercihini günceller.
     */
    fun updateUriSchemeMode(mode: UriSchemeMode) {
        viewModelScope.launch {
            settingsPrefs.setUriSchemeMode(mode)
        }
    }

    /**
     * Hızlı indirme (Fast Download) özelliğini açıp kapatır.
     */
    fun updateFastDownloadEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsPrefs.setFastDownloadEnabled(enabled)
        }
    }

    /**
     * İndirme sunucusu modunu (Otomatik / Doğrudan YouTube / Piped-Invidious) günceller.
     */
    fun updateDownloadServerMode(mode: DownloadServerMode) {
        viewModelScope.launch {
            settingsPrefs.setDownloadServerMode(mode)
        }
    }

    /**
     * LoudnessEnhancer tabanlı ses seviyesi eşitlemeyi açıp kapatır ve DataStore'a kaydeder.
     */
    fun updateVolumeNormalizationEnabled(enabled: Boolean) {
        playerController.volumeNormalizer.setEnabled(enabled)
        viewModelScope.launch {
            settingsPrefs.setVolumeNormalizationEnabled(enabled)
        }
    }

    /**
     * Uyku zamanlayıcısı alt sayfasını açar.
     */
    fun openSleepTimerSheet() {
        _sheetsState.value = _sheetsState.value.copy(showSleepTimerSheet = true)
    }

    /**
     * Uyku zamanlayıcısı alt sayfasını kapatır.
     */
    fun dismissSleepTimerSheet() {
        _sheetsState.value = _sheetsState.value.copy(showSleepTimerSheet = false)
    }

    /**
     * Belirtilen dakika süresiyle uyku zamanlayıcısını başlatır ve alt sayfayı kapatır.
     */
    fun startSleepTimer(minutes: Int) {
        dismissSleepTimerSheet()
        AuraSleepTimerManager.startTimer(appContext, minutes)
    }

    /**
     * Aktif uyku zamanlayıcısını kapatır ve alt sayfayı kapatır.
     */
    fun cancelSleepTimer() {
        dismissSleepTimerSheet()
        AuraSleepTimerManager.cancelTimer(appContext)
    }

    /**
     * Ayarlar Debug bölümünden 440Hz · 2s test tonunu Kütüphane ExoPlayer üzerinden çalar.
     */
    fun playDebugTestTone() {
        _isMiniPlayerDismissed.value = false
        playerController.playTestTone(settingsState.value.uriSchemeMode)
        _snackbarEvents.tryEmit(appContext.getString(R.string.settings_test_tone_playing))
    }

    override fun onCleared() {
        super.onCleared()
        playerController.release()
    }
}
