package com.example

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.AuraThemeType
import com.example.ui.AuraViewModel
import com.example.ui.components.ActiveDownloadsBottomSheet
import com.example.ui.components.AddToPlaylistBottomSheet
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.DeletePlaylistConfirmDialog
import com.example.ui.components.EqualizerBottomSheet
import com.example.ui.components.FloatingMiniPlayerBar
import com.example.ui.components.LibrarySortBottomSheet
import com.example.ui.components.Mp4ResolutionBottomSheet
import com.example.ui.components.SleepTimerBottomSheet
import com.example.ui.components.TrackInfoDialog
import com.example.ui.screens.HomeScreen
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val splashScreen = installSplashScreen()
            splashScreen.setKeepOnScreenCondition { !auraViewModel.isInitialReady.value }
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                ObjectAnimator.ofFloat(splashScreenView.view, View.ALPHA, 1f, 0f).apply {
                    duration = 240L
                    interpolator = AccelerateDecelerateInterpolator()
                    doOnEnd { splashScreenView.remove() }
                    start()
                }
            }
        } else {
            // Android 12 öncesi cihazlarda SplashActivity sonrası ikinci açılış ekranı oluşmaması için doğrudan ana temaya geç
            setTheme(R.style.Theme_Aura)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)
        handleShortcutIntent(intent)
        @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val pendingShortcut by shortcutEvent.collectAsStateWithLifecycle()
            AuraAppRoot(
                viewModel = auraViewModel,
                windowWidthSizeClass = windowSizeClass.widthSizeClass,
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuraAppRoot(
    viewModel: AuraViewModel,
    windowWidthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    pendingShortcut: Pair<Int, String>? = null,
    onConsumeShortcut: () -> Unit = {}
) {
    val isInitialReady by viewModel.isInitialReady.collectAsStateWithLifecycle()
    val isThemeLoaded by viewModel.isThemeLoaded.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val homeFeedState by viewModel.homeFeedState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistoryState.collectAsStateWithLifecycle()
    val sheetsState by viewModel.sheetsState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val filteredFavorites by viewModel.filteredFavoritesState.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloadsState.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val nowPlayingState by viewModel.nowPlayingState.collectAsStateWithLifecycle()
    val equalizerState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
    val favorites by viewModel.favoritesState.collectAsStateWithLifecycle()
    val favoriteKeys by viewModel.favoriteKeysState.collectAsStateWithLifecycle()
    val playlists by viewModel.playlistsState.collectAsStateWithLifecycle()
    val lastStreamExtractionError by viewModel.lastStreamExtractionError.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { _ -> }
    )

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { results ->
            val audioGranted = results[Manifest.permission.READ_MEDIA_AUDIO] == true ||
                results[Manifest.permission.READ_EXTERNAL_STORAGE] == true ||
                results[Manifest.permission.WRITE_EXTERNAL_STORAGE] == true
            if (audioGranted) {
                viewModel.refreshLibrary()
            }
        }
    )

    val context = LocalContext.current
    LaunchedEffect(isInitialReady, settings.onboardingCompleted) {
        if (isInitialReady && settings.onboardingCompleted) {
            val requiredPermissions = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                    add(Manifest.permission.READ_MEDIA_AUDIO)
                } else {
                    add(Manifest.permission.READ_EXTERNAL_STORAGE)
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }.filter { permission ->
                ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
            }

            if (requiredPermissions.isNotEmpty()) {
                runtimePermissionsLauncher.launch(requiredPermissions.toTypedArray())
            } else {
                viewModel.refreshLibrary()
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collectLatest { message ->
            try {
                kotlinx.coroutines.withTimeoutOrNull(1000L) {
                    snackbarHostState.showSnackbar(
                        message = message,
                        duration = androidx.compose.material3.SnackbarDuration.Short
                    )
                }
            } finally {
                snackbarHostState.currentSnackbarData?.dismiss()
            }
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

    val isMainTabRoute = currentDestination?.hasRoute<HomeRoute>() == true ||
        currentDestination?.hasRoute<SearchRoute>() == true ||
        currentDestination?.hasRoute<PlayerRoute>() == true ||
        currentDestination?.hasRoute<LibraryRoute>() == true
    val isPlayerOrVideo = currentDestination?.hasRoute<PlayerRoute>() == true ||
        currentDestination?.hasRoute<NowPlayingRoute>() == true ||
        currentDestination?.hasRoute<VideoPlayerRoute>() == true
    val showMiniPlayer = nowPlayingState.activeTrack != null && !isPlayerOrVideo

    val minimizePlayerToTab: () -> Unit = {
        if (!navController.popBackStack()) {
            navController.navigate(HomeRoute) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val view = LocalView.current
    if (!isInitialReady || !isThemeLoaded) {
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.context as? Activity)?.window ?: return@SideEffect
                WindowCompat.setDecorFitsSystemWindows(window, false)
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                val insetsController = WindowInsetsControllerCompat(window, view)
                insetsController.isAppearanceLightStatusBars = false
                insetsController.isAppearanceLightNavigationBars = false
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0806))
        )
        return
    }

    if (!view.isInEditMode) {
        val useLightSystemBars = !settings.darkMode || settings.selectedTheme == AuraThemeType.LIGHT
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val insetsController = WindowInsetsControllerCompat(window, view)
            insetsController.isAppearanceLightStatusBars = useLightSystemBars
            insetsController.isAppearanceLightNavigationBars = useLightSystemBars
        }
    }

    AuraTheme(
        selectedTheme = settings.selectedTheme,
        darkTheme = settings.darkMode
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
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
                        val useNavigationRail =
                            (windowWidthSizeClass != WindowWidthSizeClass.Compact || maxWidth >= 600.dp) &&
                                isMainTabRoute
                        val showBottomNav = isMainTabRoute && !useNavigationRail

                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                            bottomBar = {
                                if (showBottomNav) {
                                    val navItemColors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    )
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 0.dp,
                                        windowInsets = NavigationBarDefaults.windowInsets
                                    ) {
                                        val onHome = currentDestination?.hasRoute<HomeRoute>() == true
                                        val onSearch = currentDestination?.hasRoute<SearchRoute>() == true
                                        val onPlayer = currentDestination?.hasRoute<PlayerRoute>() == true
                                        val onLibrary = currentDestination?.hasRoute<LibraryRoute>() == true

                                        NavigationBarItem(
                                            selected = onHome,
                                            onClick = {
                                                navController.navigate(HomeRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = if (onHome) Icons.Rounded.Home else Icons.Outlined.Home,
                                                    contentDescription = stringResource(R.string.nav_home),
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            },
                                            label = null,
                                            alwaysShowLabel = false,
                                            colors = navItemColors,
                                            modifier = Modifier.testTag("nav_tab_home")
                                        )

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
                                                    contentDescription = stringResource(R.string.nav_search),
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            },
                                            label = null,
                                            alwaysShowLabel = false,
                                            colors = navItemColors,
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
                                                    contentDescription = stringResource(R.string.nav_player),
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            },
                                            label = null,
                                            alwaysShowLabel = false,
                                            colors = navItemColors,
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
                                                    contentDescription = stringResource(R.string.nav_library),
                                                    modifier = Modifier.size(28.dp)
                                                )
                                            },
                                            label = null,
                                            alwaysShowLabel = false,
                                            colors = navItemColors,
                                            modifier = Modifier.testTag("nav_tab_library")
                                        )
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                                    .consumeWindowInsets(innerPadding)
                            ) {
                                if (useNavigationRail) {
                                    NavigationRail(
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ) {
                                        val onHome = currentDestination?.hasRoute<HomeRoute>() == true
                                        val onSearch = currentDestination?.hasRoute<SearchRoute>() == true
                                        val onPlayer = currentDestination?.hasRoute<PlayerRoute>() == true
                                        val onLibrary = currentDestination?.hasRoute<LibraryRoute>() == true

                                        NavigationRailItem(
                                            selected = onHome,
                                            onClick = {
                                                navController.navigate(HomeRoute) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = if (onHome) Icons.Rounded.Home else Icons.Outlined.Home,
                                                    contentDescription = stringResource(R.string.nav_home)
                                                )
                                            },
                                            label = { Text(stringResource(R.string.nav_home)) }
                                        )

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

                                val backdropLayer = rememberGraphicsLayer()
                                var navContainerRootOrigin by remember { mutableStateOf(Offset.Zero) }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .onGloballyPositioned { coords ->
                                            navContainerRootOrigin = coords.positionInRoot()
                                        }
                                ) {
                                NavHost(
                                    navController = navController,
                                    startDestination = HomeRoute,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(
                                            if (showMiniPlayer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                Modifier.drawWithContent {
                                                    backdropLayer.record {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                    drawLayer(backdropLayer)
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    composable<HomeRoute> {
                                        HomeScreen(
                                            homeState = homeFeedState,
                                            previewState = previewState,
                                            activeDownloads = activeDownloads,
                                            favoriteKeys = favoriteKeys,
                                            defaultMp3Quality = settings.defaultMp3Quality,
                                            hasMiniPlayer = showMiniPlayer,
                                            onRefresh = { viewModel.loadHomeFeed(forceRefresh = true) },
                                            onLoadMoreSection = viewModel::loadMoreHomeSection,
                                            onPreviewTrack = viewModel::onHomeTrackPreviewClicked,
                                            onDownloadMp3 = { track ->
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                                viewModel.startSmartMp3Download(track)
                                            },
                                            onOpenMp4Sheet = viewModel::openMp4ResolutionSheet,
                                            onToggleFavorite = viewModel::toggleFavoriteSearchTrack,
                                            onAddToPlaylist = viewModel::openAddToPlaylistFromSearch,
                                            onOpenDownloadsSheet = viewModel::openActiveDownloadsSheet,
                                            onOpenSettings = { navController.navigate(SettingsRoute) }
                                        )
                                    }

                                    composable<SearchRoute> {
                                        SearchScreen(
                                            searchState = searchState,
                                            homeState = homeFeedState,
                                            searchHistory = searchHistory,
                                            previewState = previewState,
                                            activeDownloads = activeDownloads,
                                            favoriteKeys = favoriteKeys,
                                            defaultMp3Quality = settings.defaultMp3Quality,
                                            hasMiniPlayer = showMiniPlayer,
                                            onQueryChanged = viewModel::onSearchQueryChanged,
                                            onClearQuery = viewModel::clearSearchQuery,
                                            onFillQueryOnly = viewModel::fillSearchQueryWithoutSearching,
                                            onSubmitSearch = viewModel::submitSearch,
                                            onRemoveHistoryItem = viewModel::removeSearchHistoryItem,
                                            onClearAllHistory = { viewModel.clearAllSearchHistory(showToast = true) },
                                            onLoadMore = viewModel::loadNextPage,
                                            onPreviewClick = viewModel::onPreviewClicked,
                                            onRefreshHomeFeed = { viewModel.loadHomeFeed(forceRefresh = true) },
                                            onLoadMoreHomeSection = viewModel::loadMoreHomeSection,
                                            onHomePreviewTrack = viewModel::onHomeTrackPreviewClicked,
                                            onDownloadMp3 = { track ->
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                                viewModel.startSmartMp3Download(track)
                                            },
                                            onOpenMp4Sheet = viewModel::openMp4ResolutionSheet,
                                            onToggleFavorite = viewModel::toggleFavoriteSearchTrack,
                                            onAddToPlaylist = viewModel::openAddToPlaylistFromSearch,
                                            onOpenDownloadsSheet = viewModel::openActiveDownloadsSheet,
                                            onOpenSettings = { navController.navigate(SettingsRoute) }
                                        )
                                    }

                                    composable<PlayerRoute> {
                                        NowPlayingScreen(
                                            state = nowPlayingState,
                                            favoriteKeys = favoriteKeys,
                                            onBack = minimizePlayerToTab,
                                            onTogglePlayPause = viewModel.playerController::toggleNowPlayingPlayPause,
                                            onNext = viewModel.playerController::skipToNext,
                                            onPrevious = viewModel.playerController::skipToPrevious,
                                            onSeekTo = viewModel.playerController::seekTo,
                                            onToggleShuffle = viewModel.playerController::toggleShuffle,
                                            onCycleRepeat = viewModel.playerController::cycleRepeatMode,
                                            onToggleFavorite = viewModel::toggleFavoriteTrackRef,
                                            onAddToPlaylist = viewModel::openAddToPlaylistSheet,
                                            onOpenEqualizer = viewModel::openEqualizerSheet,
                                            showBackButton = true,
                                            sleepTimerState = sleepTimerState,
                                            onOpenSleepTimer = viewModel::openSleepTimerSheet,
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
                                            onBack = minimizePlayerToTab,
                                            onTogglePlayPause = viewModel.playerController::toggleNowPlayingPlayPause,
                                            onNext = viewModel.playerController::skipToNext,
                                            onPrevious = viewModel.playerController::skipToPrevious,
                                            onSeekTo = viewModel.playerController::seekTo,
                                            onToggleShuffle = viewModel.playerController::toggleShuffle,
                                            onCycleRepeat = viewModel.playerController::cycleRepeatMode,
                                            onToggleFavorite = viewModel::toggleFavoriteTrackRef,
                                            onAddToPlaylist = viewModel::openAddToPlaylistSheet,
                                            onOpenEqualizer = viewModel::openEqualizerSheet,
                                            sleepTimerState = sleepTimerState,
                                            onOpenSleepTimer = viewModel::openSleepTimerSheet,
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
                                            onToggleFastDownload = viewModel::updateFastDownloadEnabled,
                                            onSelectDownloadServerMode = viewModel::updateDownloadServerMode,
                                            onToggleVolumeNormalization = viewModel::updateVolumeNormalizationEnabled,
                                            onToggleDiscoveryMode = viewModel::toggleDiscoveryMode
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

                                // Ekran içeriğinin üzerinde siyah kutu olmadan yüzen tam şeffaf Mini Oynatıcı katmanı
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                ) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = showMiniPlayer,
                                        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                                        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        FloatingMiniPlayerBar(
                                            state = nowPlayingState,
                                            onTogglePlayPause = viewModel.playerController::toggleNowPlayingPlayPause,
                                            onNext = viewModel.playerController::skipToNext,
                                            onOpenNowPlaying = {
                                                navController.navigate(NowPlayingRoute) {
                                                    launchSingleTop = true
                                                }
                                            },
                                            onClose = viewModel::stopAndClearPlayback,
                                            backdropLayer = backdropLayer,
                                            backdropRootOrigin = navContainerRootOrigin
                                        )
                                    }
                                }
                                }
                            }
                        }

                        // Aktif Çoklu İndirmeler Alt Sayfası
                        if (sheetsState.showActiveDownloadsSheet) {
                            ActiveDownloadsBottomSheet(
                                tasks = activeDownloads,
                                onDismiss = viewModel::dismissActiveDownloadsSheet,
                                onCancelTask = viewModel::cancelDownloadTask,
                                onRetryTask = viewModel::retryDownloadTask,
                                onDismissTask = viewModel::dismissDownloadTask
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

                        // Uyku Zamanlayıcısı Alt Sayfası
                        if (sheetsState.showSleepTimerSheet) {
                            SleepTimerBottomSheet(
                                sleepTimerState = sleepTimerState,
                                onDismiss = viewModel::dismissSleepTimerSheet,
                                onSelectDurationMinutes = viewModel::startSleepTimer,
                                onTurnOff = viewModel::cancelSleepTimer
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
        }
    }
}
