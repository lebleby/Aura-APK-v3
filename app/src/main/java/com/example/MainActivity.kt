package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.AuraViewModel
import com.example.ui.components.AddToPlaylistBottomSheet
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.DeletePlaylistConfirmDialog
import com.example.ui.components.EqualizerBottomSheet
import com.example.ui.components.FloatingMiniPlayerBar
import com.example.ui.components.LibrarySortBottomSheet
import com.example.ui.components.Mp3QualityBottomSheet
import com.example.ui.components.Mp4ResolutionBottomSheet
import com.example.ui.components.TrackInfoDialog
import com.example.ui.screens.AuraSplashOverlay
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.AuraTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data object SearchRoute

@Serializable
data object PlayerRoute

@Serializable
data object LibraryRoute

@Serializable
data object SettingsRoute

@Serializable
data object NowPlayingRoute

@Serializable
data class PlaylistDetailRoute(val playlistId: String)

@Serializable
data class VideoPlayerRoute(val title: String)

/**
 * Aura uygulamasının ana aktivitesi.
 * Android 12+ SplashScreen API, Uygulama Kısayolları ve çok dilli AppCompat desteği sağlar.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val ACTION_OPEN_SEARCH = "com.example.ACTION_OPEN_SEARCH"
        const val ACTION_OPEN_LIBRARY = "com.example.ACTION_OPEN_LIBRARY"
    }

    private val auraViewModel: AuraViewModel by viewModels()
    private val _shortcutEvent = MutableStateFlow<Pair<Int, String>?>(null)
    private val shortcutEvent: StateFlow<Pair<Int, String>?> = _shortcutEvent.asStateFlow()
    private var shortcutCounter = 0

    /**
     * Sistem açılış ekranını kurar, kenardan kenara (edge-to-edge) görünümü etkinleştirir ve Compose ağacını başlatır.
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !auraViewModel.isInitialReady.value }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleShortcutIntent(intent)
        setContent {
            val pendingShortcut by shortcutEvent.collectAsStateWithLifecycle()
            AuraAppRoot(
                viewModel = auraViewModel,
                pendingShortcut = pendingShortcut,
                onConsumeShortcut = { _shortcutEvent.value = null }
            )
        }
    }

    /**
     * Uygulama açıkken launcher kısayollarından veya widget'tan yeni Intent geldiğinde yönlendirmeyi günceller.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    /**
     * Gelen Intent aksiyonunu kontrol ederek "Ara" veya "Kitaplığım" sekmesi talebini kuyruğa alır.
     */
    private fun handleShortcutIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == ACTION_OPEN_SEARCH || action == ACTION_OPEN_LIBRARY) {
            shortcutCounter += 1
            _shortcutEvent.value = shortcutCounter to action
        }
    }
}

/**
 * Tema, açılış animasyonu, tanıtım ekranı, gezinme, kısayol yönlendirmesi,
 * mini oynatıcı, bildirim izni, alt sayfalar ve Snackbar bildirimlerini koordine eden kök Composable.
 */
@Composable
fun AuraAppRoot(
    viewModel: AuraViewModel,
    pendingShortcut: Pair<Int, String>? = null,
    onConsumeShortcut: () -> Unit = {}
) {
    val isInitialReady by viewModel.isInitialReady.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistoryState.collectAsStateWithLifecycle()
    val sheetsState by viewModel.sheetsState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val filteredFavorites by viewModel.filteredFavoritesState.collectAsStateWithLifecycle()
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val nowPlayingState by viewModel.nowPlayingState.collectAsStateWithLifecycle()
    val equalizerState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val favorites by viewModel.favoritesState.collectAsStateWithLifecycle()
    val favoriteKeys by viewModel.favoriteKeysState.collectAsStateWithLifecycle()
    val playlists by viewModel.playlistsState.collectAsStateWithLifecycle()
    val lastStreamExtractionError by viewModel.lastStreamExtractionError.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    var showAuroraSplash by rememberSaveable { mutableStateOf(true) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { _ -> }
    )

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(isInitialReady, settings.onboardingCompleted) {
        if (isInitialReady && settings.onboardingCompleted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Launcher uzun basma kısayolları ("Ara" / "Kitaplığım") geldiğinde ilgili sekmeye geç
    LaunchedEffect(pendingShortcut, isInitialReady, settings.onboardingCompleted) {
        val shortcut = pendingShortcut ?: return@LaunchedEffect
        if (!isInitialReady || !settings.onboardingCompleted) return@LaunchedEffect
        when (shortcut.second) {
            MainActivity.ACTION_OPEN_SEARCH -> {
                navController.navigate(SearchRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
                onConsumeShortcut()
            }
            MainActivity.ACTION_OPEN_LIBRARY -> {
                viewModel.refreshLibrary()
                navController.navigate(LibraryRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
                onConsumeShortcut()
            }
        }
    }

    val isMainTabRoute = currentDestination?.hasRoute<SearchRoute>() == true ||
        currentDestination?.hasRoute<PlayerRoute>() == true ||
        currentDestination?.hasRoute<LibraryRoute>() == true
    val isPlayerOrVideo = currentDestination?.hasRoute<PlayerRoute>() == true ||
        currentDestination?.hasRoute<NowPlayingRoute>() == true ||
        currentDestination?.hasRoute<VideoPlayerRoute>() == true
    val showMiniPlayer = nowPlayingState.activeTrack != null && !isPlayerOrVideo

    AuraTheme(
        selectedTheme = settings.selectedTheme,
        darkTheme = settings.darkMode
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                !isInitialReady -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0A0806))
                    )
                }
                !settings.onboardingCompleted -> {
                    OnboardingScreen(
                        onFinishOnboarding = viewModel::completeOnboarding,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    )
                }
                else -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useNavigationRail = maxWidth >= 600.dp && isMainTabRoute

                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                            bottomBar = {
                                if (showMiniPlayer || (isMainTabRoute && !useNavigationRail)) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        AnimatedVisibility(
                                            visible = showMiniPlayer,
                                            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                                            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                                        ) {
                                            FloatingMiniPlayerBar(
                                                state = nowPlayingState,
                                                onTogglePlayPause = viewModel.playerController::toggleNowPlayingPlayPause,
                                                onNext = viewModel.playerController::skipToNext,
                                                onOpenNowPlaying = {
                                                    navController.navigate(PlayerRoute) {
                                                        popUpTo(navController.graph.findStartDestination().id) {
                                                            saveState = true
                                                        }
                                                        launchSingleTop = true
                                                        restoreState = true
                                                    }
                                                },
                                                onClose = viewModel::stopAndClearPlayback
                                            )
                                        }
                                        if (isMainTabRoute && !useNavigationRail) {
                                            NavigationBar(
                                                containerColor = MaterialTheme.colorScheme.surface
                                            ) {
                                                val onSearch = currentDestination?.hasRoute<SearchRoute>() == true
                                                val onPlayer = currentDestination?.hasRoute<PlayerRoute>() == true
                                                val onLibrary = currentDestination?.hasRoute<LibraryRoute>() == true

                                                NavigationBarItem(
                                                    selected = onSearch,
                                                    onClick = {
                                                        navController.navigate(SearchRoute) {
                                                            popUpTo(navController.graph.findStartDestination().id) {
                                                                saveState = true
                                                            }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (onSearch) Icons.Rounded.Search else Icons.Outlined.Search,
                                                            contentDescription = stringResource(R.string.nav_search)
                                                        )
                                                    },
                                                    label = { Text(stringResource(R.string.nav_search)) },
                                                    modifier = Modifier.testTag("nav_tab_search")
                                                )

                                                NavigationBarItem(
                                                    selected = onPlayer,
                                                    onClick = {
                                                        navController.navigate(PlayerRoute) {
                                                            popUpTo(navController.graph.findStartDestination().id) {
                                                                saveState = true
                                                            }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (onPlayer) Icons.Rounded.PlayCircle else Icons.Outlined.PlayCircle,
                                                            contentDescription = stringResource(R.string.nav_player)
                                                        )
                                                    },
                                                    label = { Text(stringResource(R.string.nav_player)) },
                                                    modifier = Modifier.testTag("nav_tab_player")
                                                )

                                                NavigationBarItem(
                                                    selected = onLibrary,
                                                    onClick = {
                                                        viewModel.refreshLibrary()
                                                        navController.navigate(LibraryRoute) {
                                                            popUpTo(navController.graph.findStartDestination().id) {
                                                                saveState = true
                                                            }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (onLibrary) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic,
                                                            contentDescription = stringResource(R.string.nav_library)
                                                        )
                                                    },
                                                    label = { Text(stringResource(R.string.nav_library)) },
                                                    modifier = Modifier.testTag("nav_tab_library")
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                if (useNavigationRail) {
                                    NavigationRail(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ) {
                                        val onSearch = currentDestination?.hasRoute<SearchRoute>() == true
                                        val onPlayer = currentDestination?.hasRoute<PlayerRoute>() == true
                                        val onLibrary = currentDestination?.hasRoute<LibraryRoute>() == true

                                        NavigationRailItem(
                                            selected = onSearch,
                                            onClick = {
                                                navController.navigate(SearchRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = if (onSearch) Icons.Rounded.Search else Icons.Outlined.Search,
                                                    contentDescription = stringResource(R.string.nav_search)
                                                )
                                            },
                                            label = { Text(stringResource(R.string.nav_search)) }
                                        )

                                        NavigationRailItem(
                                            selected = onPlayer,
                                            onClick = {
                                                navController.navigate(PlayerRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = if (onPlayer) Icons.Rounded.PlayCircle else Icons.Outlined.PlayCircle,
                                                    contentDescription = stringResource(R.string.nav_player)
                                                )
                                            },
                                            label = { Text(stringResource(R.string.nav_player)) }
                                        )

                                        NavigationRailItem(
                                            selected = onLibrary,
                                            onClick = {
                                                viewModel.refreshLibrary()
                                                navController.navigate(LibraryRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = if (onLibrary) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic,
                                                    contentDescription = stringResource(R.string.nav_library)
                                                )
                                            },
                                            label = { Text(stringResource(R.string.nav_library)) }
                                        )
                                    }
                                }

                                NavHost(
                                    navController = navController,
                                    startDestination = SearchRoute,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    composable<SearchRoute> {
                                        SearchScreen(
                                            searchState = searchState,
                                            searchHistory = searchHistory,
                                            previewState = previewState,
                                            downloadState = downloadState,
                                            favoriteKeys = favoriteKeys,
                                            hasMiniPlayer = showMiniPlayer,
                                            onQueryChanged = viewModel::onSearchQueryChanged,
                                            onClearQuery = viewModel::clearSearchQuery,
                                            onFillQueryOnly = viewModel::fillSearchQueryWithoutSearching,
                                            onSubmitSearch = viewModel::submitSearch,
                                            onRemoveHistoryItem = viewModel::removeSearchHistoryItem,
                                            onClearAllHistory = { viewModel.clearAllSearchHistory(showToast = true) },
                                            onLoadMore = viewModel::loadNextPage,
                                            onPreviewClick = viewModel::onPreviewClicked,
                                            onOpenMp3Sheet = viewModel::openMp3QualitySheet,
                                            onOpenMp4Sheet = viewModel::openMp4ResolutionSheet,
                                            onToggleFavorite = viewModel::toggleFavoriteSearchTrack,
                                            onAddToPlaylist = viewModel::openAddToPlaylistFromSearch,
                                            onDismissDownloadBanner = viewModel::dismissDownloadBanner,
                                            onOpenSettings = { navController.navigate(SettingsRoute) }
                                        )
                                    }

                                    composable<PlayerRoute> {
                                        NowPlayingScreen(
                                            state = nowPlayingState,
                                            favoriteKeys = favoriteKeys,
                                            onBack = { navController.popBackStack() },
                                            onTogglePlayPause = viewModel.playerController::toggleNowPlayingPlayPause,
                                            onNext = viewModel.playerController::skipToNext,
                                            onPrevious = viewModel.playerController::skipToPrevious,
                                            onSeekTo = viewModel.playerController::seekTo,
                                            onToggleShuffle = viewModel.playerController::toggleShuffle,
                                            onCycleRepeat = viewModel.playerController::cycleRepeatMode,
                                            onToggleFavorite = viewModel::toggleFavoriteTrackRef,
                                            onAddToPlaylist = viewModel::openAddToPlaylistSheet,
                                            onOpenEqualizer = viewModel::openEqualizerSheet,
                                            showBackButton = false,
                                            onGoToLibrary = {
                                                viewModel.refreshLibrary()
                                                navController.navigate(LibraryRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        )
                                    }

                                    composable<LibraryRoute> {
                                        LibraryScreen(
                                            libraryState = libraryState,
                                            activeTrackKey = nowPlayingState.activeTrack?.key,
                                            isPlaying = nowPlayingState.isPlaying,
                                            favorites = favorites,
                                            filteredFavorites = filteredFavorites,
                                            favoriteKeys = favoriteKeys,
                                            playlists = playlists,
                                            hasMiniPlayer = showMiniPlayer,
                                            onRefresh = viewModel::refreshLibrary,
                                            onSelectFilter = viewModel::selectLibraryFilter,
                                            onSearchQueryChanged = viewModel::onLibrarySearchQueryChanged,
                                            onOpenSortSheet = viewModel::openLibrarySortSheet,
                                            onItemClick = { item ->
                                                viewModel.onLibraryItemSelected(item) { videoTitle ->
                                                    navController.navigate(VideoPlayerRoute(title = videoTitle))
                                                }
                                            },
                                            onInfoClick = viewModel::openTrackInfoDialog,
                                            onToggleFavoriteItem = viewModel::toggleFavoriteLibraryItem,
                                            onAddItemToPlaylist = viewModel::openAddToPlaylistFromLibrary,
                                            onFavoriteTrackClick = { track ->
                                                viewModel.onFavoriteTrackSelected(track) { videoTitle ->
                                                    navController.navigate(VideoPlayerRoute(title = videoTitle))
                                                }
                                            },
                                            onToggleFavoriteRef = viewModel::toggleFavoriteTrackRef,
                                            onAddRefToPlaylist = viewModel::openAddToPlaylistSheet,
                                            onOpenPlaylist = { playlist ->
                                                navController.navigate(PlaylistDetailRoute(playlistId = playlist.id))
                                            },
                                            onCreatePlaylistClick = viewModel::openCreatePlaylistDialog,
                                            onDeletePlaylistClick = viewModel::requestDeletePlaylist
                                        )
                                    }

                                    composable<PlaylistDetailRoute> { backStack ->
                                        val route = backStack.toRoute<PlaylistDetailRoute>()
                                        val playlist = playlists.firstOrNull { it.id == route.playlistId }
                                        PlaylistDetailScreen(
                                            playlist = playlist,
                                            activeTrackKey = nowPlayingState.activeTrack?.key,
                                            isPlaying = nowPlayingState.isPlaying,
                                            favoriteKeys = favoriteKeys,
                                            hasMiniPlayer = showMiniPlayer,
                                            onBack = { navController.popBackStack() },
                                            onPlayAll = { pl ->
                                                viewModel.playPlaylist(pl, startIndex = 0, shuffle = false) { videoTitle ->
                                                    navController.navigate(VideoPlayerRoute(title = videoTitle))
                                                }
                                            },
                                            onShufflePlay = { pl ->
                                                viewModel.playPlaylist(pl, startIndex = 0, shuffle = true) { videoTitle ->
                                                    navController.navigate(VideoPlayerRoute(title = videoTitle))
                                                }
                                            },
                                            onPlayTrackAt = { pl, idx ->
                                                viewModel.playPlaylist(pl, startIndex = idx, shuffle = null) { videoTitle ->
                                                    navController.navigate(VideoPlayerRoute(title = videoTitle))
                                                }
                                            },
                                            onToggleFavorite = viewModel::toggleFavoriteTrackRef,
                                            onRemoveTrack = { pl, track ->
                                                viewModel.removeTrackFromPlaylist(pl, track.key)
                                            },
                                            onRequestDeletePlaylist = viewModel::requestDeletePlaylist
                                        )
                                    }

                                    composable<NowPlayingRoute> {
                                        NowPlayingScreen(
                                            state = nowPlayingState,
                                            favoriteKeys = favoriteKeys,
                                            onBack = { navController.popBackStack() },
                                            onTogglePlayPause = viewModel.playerController::toggleNowPlayingPlayPause,
                                            onNext = viewModel.playerController::skipToNext,
                                            onPrevious = viewModel.playerController::skipToPrevious,
                                            onSeekTo = viewModel.playerController::seekTo,
                                            onToggleShuffle = viewModel.playerController::toggleShuffle,
                                            onCycleRepeat = viewModel.playerController::cycleRepeatMode,
                                            onToggleFavorite = viewModel::toggleFavoriteTrackRef,
                                            onAddToPlaylist = viewModel::openAddToPlaylistSheet,
                                            onOpenEqualizer = viewModel::openEqualizerSheet,
                                            onGoToLibrary = {
                                                viewModel.refreshLibrary()
                                                navController.navigate(LibraryRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        )
                                    }

                                    composable<SettingsRoute> {
                                        SettingsScreen(
                                            settings = settings,
                                            lastStreamExtractionError = lastStreamExtractionError,
                                            onBack = { navController.popBackStack() },
                                            onSelectLanguage = viewModel::updateLanguage,
                                            onSelectMp3Quality = viewModel::updateDefaultMp3Quality,
                                            onToggleDarkMode = viewModel::updateDarkMode,
                                            onSelectTheme = viewModel::updateSelectedTheme,
                                            onOpenEqualizer = viewModel::openEqualizerSheet,
                                            onSelectUriScheme = viewModel::updateUriSchemeMode,
                                            onPlayTestTone = viewModel::playDebugTestTone,
                                            onClearSearchHistory = { viewModel.clearAllSearchHistory(showToast = true) },
                                            onToggleFastDownload = viewModel::updateFastDownloadEnabled
                                        )
                                    }

                                    composable<VideoPlayerRoute> { backStack ->
                                        val route = backStack.toRoute<VideoPlayerRoute>()
                                        VideoPlayerScreen(
                                            videoTitle = route.title,
                                            exoPlayer = viewModel.playerController.libraryPlayer,
                                            onBack = {
                                                viewModel.closeVideoPlayer()
                                                navController.popBackStack()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // MP3 Kalite Seçim Alt Sayfası
                        sheetsState.mp3TargetTrack?.let { track ->
                            Mp3QualityBottomSheet(
                                track = track,
                                defaultQuality = settings.defaultMp3Quality,
                                onDismiss = viewModel::dismissMp3QualitySheet,
                                onConfirmDownload = { quality ->
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    viewModel.startMp3Download(track, quality)
                                }
                            )
                        }

                        // MP4 Video Çözünürlük Seçim Alt Sayfası
                        sheetsState.mp4TargetTrack?.let { track ->
                            Mp4ResolutionBottomSheet(
                                track = track,
                                resolutions = sheetsState.mp4Resolutions,
                                isLoading = sheetsState.isLoadingMp4Resolutions,
                                onDismiss = viewModel::dismissMp4ResolutionSheet,
                                onSelectResolution = { option ->
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    viewModel.startMp4Download(track, option)
                                }
                            )
                        }

                        // Kütüphane Sıralama Alt Sayfası
                        if (sheetsState.showLibrarySortSheet) {
                            LibrarySortBottomSheet(
                                selectedOption = libraryState.sortOption,
                                onDismiss = viewModel::dismissLibrarySortSheet,
                                onSelectOption = viewModel::updateLibrarySortOption
                            )
                        }

                        // Ekolayzır Alt Sayfası
                        if (sheetsState.showEqualizerSheet) {
                            EqualizerBottomSheet(
                                state = equalizerState,
                                onDismiss = viewModel::dismissEqualizerSheet,
                                onToggleEnabled = viewModel::toggleEqualizerEnabled,
                                onSelectPreset = viewModel::selectEqualizerPreset,
                                onBandLevelChange = viewModel::setEqualizerBandLevel
                            )
                        }

                        // Çalma Listesine Ekle Alt Sayfası
                        sheetsState.playlistTargetTrack?.let { track ->
                            AddToPlaylistBottomSheet(
                                track = track,
                                playlists = playlists,
                                onDismiss = viewModel::dismissAddToPlaylistSheet,
                                onSelectPlaylist = { playlist ->
                                    viewModel.addTrackToPlaylist(playlist, track)
                                },
                                onCreateAndAdd = { name ->
                                    viewModel.createPlaylistAndAddTrack(name, track)
                                }
                            )
                        }

                        // Yeni Çalma Listesi Oluşturma Penceresi
                        if (sheetsState.showCreatePlaylistDialog) {
                            CreatePlaylistDialog(
                                onDismiss = viewModel::dismissCreatePlaylistDialog,
                                onConfirm = viewModel::createPlaylist
                            )
                        }

                        // Çalma Listesi Silme Onay Penceresi
                        sheetsState.deleteConfirmPlaylist?.let { playlist ->
                            DeletePlaylistConfirmDialog(
                                playlist = playlist,
                                onDismiss = viewModel::dismissDeletePlaylistDialog,
                                onConfirmDelete = {
                                    viewModel.confirmDeletePlaylist()
                                    if (currentDestination?.hasRoute<PlaylistDetailRoute>() == true) {
                                        navController.popBackStack()
                                    }
                                }
                            )
                        }

                        // Kütüphane Parça Tanılama Diyaloğu
                        libraryState.infoDialogItem?.let { item ->
                            TrackInfoDialog(
                                item = item,
                                isComputingRms = libraryState.isComputingRms,
                                activeUriScheme = settings.uriSchemeMode,
                                onDismiss = viewModel::dismissTrackInfoDialog
                            )
                        }
                    }
                }
            }

            // Aurora giriş animasyonu katmanı (kıvrımlı nota + Aurora yazısı, yumuşak fade-out)
            AuraSplashOverlay(
                visible = showAuroraSplash,
                onFinished = { showAuroraSplash = false }
            )
        }
    }
}
