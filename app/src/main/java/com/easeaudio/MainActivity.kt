package com.easeaudio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.easeaudio.update.InAppUpdateController
import com.easeaudio.update.InAppUpdateHost

import android.os.Bundle
import android.os.Build
import android.util.Log
import android.Manifest
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import android.content.Context
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.easeaudio.viewmodel.RadioViewModel
import com.easeaudio.network.QualityLevel
import com.easeaudio.service.FirebaseManager
import com.easeaudio.ui.components.*
import com.easeaudio.ui.screens.FavoritesScreen
import com.easeaudio.ui.screens.HomeScreen
import com.easeaudio.ui.screens.OnboardingScreen
import com.easeaudio.ui.screens.PlayerScreen
import com.easeaudio.ui.screens.ScreensaverScreen
import com.easeaudio.ui.screens.AppearanceSelectionScreen
import com.easeaudio.ui.screens.CarModeScreen
import com.easeaudio.ui.theme.TuneveTheme
import com.easeaudio.ui.theme.AppThemeState
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

class MainActivity : ComponentActivity() {
    private lateinit var inAppUpdateController: InAppUpdateController

    private val inAppUpdateLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        inAppUpdateController.handleActivityResult(result.resultCode)
    }


    private val viewModel: RadioViewModel by viewModels()

    private val isPermissionGrantedState = mutableStateOf(false)

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        Log.d("MainActivity", "Notification permission granted: $isGranted")
        isPermissionGrantedState.value = isGranted
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition {
            viewModel.stations.value.isEmpty() && viewModel.isLoading.value
        }
        splashScreen.setOnExitAnimationListener { splashScreenViewProvider ->
            val view = splashScreenViewProvider.view
            val iconView = try {
                splashScreenViewProvider.iconView
            } catch (e: Throwable) {
                null
            }
            val fadeOut = android.animation.ObjectAnimator.ofFloat(view, android.view.View.ALPHA, 1f, 0f)
            val animators = mutableListOf<android.animation.Animator>(fadeOut)
            if (iconView != null) {
                animators.add(android.animation.ObjectAnimator.ofFloat(iconView, android.view.View.SCALE_X, 1f, 1.18f))
                animators.add(android.animation.ObjectAnimator.ofFloat(iconView, android.view.View.SCALE_Y, 1f, 1.18f))
            }
            
            android.animation.AnimatorSet().apply {
                duration = 320L
                interpolator = android.view.animation.DecelerateInterpolator()
                playTogether(animators)
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        try {
                            splashScreenViewProvider.remove()
                        } catch (e: Throwable) {
                            Log.w("MainActivity", "Error removing splash screen: ${e.message}")
                        }
                    }
                })
                start()
            }
        }
        super.onCreate(savedInstanceState)
        inAppUpdateController = InAppUpdateController(this).also {
            it.attach(inAppUpdateLauncher)
        }
        inAppUpdateController.checkForUpdates(manual = false, autoLaunchFlow = true)
        AppThemeState.loadTheme(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        // Safe Firebase Initializer
        FirebaseManager.initialize(applicationContext)

        setContent {
            InAppUpdateHost(controller = inAppUpdateController) {

            val windowSizeClass = calculateWindowSizeClass(this)
            TuneveTheme {
                MainAppContent(
                    viewModel = viewModel,
                    windowSizeClass = windowSizeClass,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }
        
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK -> {
                viewModel.togglePlayPause()
                true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> {
                viewModel.playerManager.stopPlayer()
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_PAGE_UP -> {
                viewModel.playNextStation()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                viewModel.playPreviousStation()
                true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                viewModel.playerManager.skipForward(30000L)
                true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                viewModel.playerManager.skipBackward(15000L)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    var lastInteractionTimeMs: Long = System.currentTimeMillis()
        private set

    override fun onUserInteraction() {
        super.onUserInteraction()
        lastInteractionTimeMs = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        if (::inAppUpdateController.isInitialized) inAppUpdateController.onStart()
    }

    override fun onResume() {
        super.onResume()
        if (::inAppUpdateController.isInitialized) inAppUpdateController.resumeStalledUpdateIfNeeded()
    }

    override fun onStop() {
        if (::inAppUpdateController.isInitialized) inAppUpdateController.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        if (::inAppUpdateController.isInitialized) inAppUpdateController.onDestroy()
        super.onDestroy()
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MainAppContent(
    viewModel: RadioViewModel,
    windowSizeClass: WindowSizeClass,
    onRequestNotificationPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("neotune_prefs", Context.MODE_PRIVATE) }
    val isOnboardingCompleted = remember {
        val hasCompleted = prefs.getBoolean("is_onboarding_completed", false)
        if (!hasCompleted) {
            // Migration check: If this user updated from a previous version (database or prior prefs exist),
            // mark onboarding completed automatically so existing users are never forced into onboarding on update.
            val isExistingUser = prefs.all.isNotEmpty() ||
                    context.getDatabasePath("easeaudio_database").exists() ||
                    context.getSharedPreferences("audio_comfort_prefs", Context.MODE_PRIVATE).all.isNotEmpty() ||
                    context.getSharedPreferences("neotune_engagement_prefs", Context.MODE_PRIVATE).all.isNotEmpty()
            if (isExistingUser) {
                prefs.edit().putBoolean("is_onboarding_completed", true).apply()
                mutableStateOf(true)
            } else {
                mutableStateOf(false)
            }
        } else {
            mutableStateOf(true)
        }
    }

    val uiState by viewModel.homeUiState.collectAsState()
    val hasActiveSession by viewModel.hasActiveSession.collectAsStateWithLifecycle()
    val waveAmplitudes by viewModel.waveAmplitudes.collectAsStateWithLifecycle()
    val activity = context as? MainActivity

    val startDestination = rememberSaveable {
        when {
            !isOnboardingCompleted.value -> NavRoute.Onboarding.route
            else -> NavRoute.Home.route
        }
    }


    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Update notification permission state
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    hasNotificationPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                }
                // Room flows keep recent stations live — no manual refresh needed.
                // Trigger smart engagement checks (e.g., rate prompt, share prompt) on resume.
                viewModel.smartEngagementManager.checkSmartTriggers(eventSource = "app_resume")
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var isPlaytimePermissionDismissed by remember { mutableStateOf(false) }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: startDestination

    LaunchedEffect(currentRoute) {
        FirebaseManager.logScreenView(currentRoute)
    }

    val completeOnboarding = {
        prefs.edit().putBoolean("is_onboarding_completed", true).apply()
        isOnboardingCompleted.value = true
        navController.navigate(NavRoute.Home.route) {
            popUpTo(NavRoute.Onboarding.route) { inclusive = true }
            launchSingleTop = true
        }
    }

    val syncedCurrentStation = uiState.currentStation?.let { st ->
        st.copy(isFavorite = uiState.favoriteStations.any { it.id == st.id })
    }

    var isFullPlayerVisible by remember { mutableStateOf(value = false) }

    // Keep screen awake while radio is playing (perfect for background TV listening)
    DisposableEffect(uiState.isPlaying) {
        if (uiState.isPlaying) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Android TV detection and auto screensaver activation
    val isTv = com.easeaudio.ui.theme.rememberIsTv()
    var screensaverDismissedByUser by remember { mutableStateOf(false) }

    // When navigating away from Screensaver (e.g. back to home/player/settings),
    // mark that the user explicitly dismissed it so it does NOT repeatedly re-open.
    DisposableEffect(currentRoute) {
        onDispose {
            if (currentRoute == NavRoute.Screensaver.route) {
                screensaverDismissedByUser = true
            }
        }
    }

    // Reset screensaver dismissed flag when the user navigates TO the screensaver (manual entry).
    LaunchedEffect(currentRoute) {
        if (currentRoute == NavRoute.Screensaver.route) {
            screensaverDismissedByUser = false
        }
    }

    // Reset screensaver dismissed flag when user starts a new station (non-null guard prevents
    // spurious reset during initial composition when station is null).
    LaunchedEffect(uiState.currentStation?.id) {
        if (uiState.currentStation != null) {
            screensaverDismissedByUser = false
        }
    }

    LaunchedEffect(uiState.isPlaying, currentRoute, uiState.isAutoScreensaverEnabled, screensaverDismissedByUser) {
        if (uiState.isAutoScreensaverEnabled &&
            uiState.isPlaying &&
            !screensaverDismissedByUser &&
            currentRoute != NavRoute.Screensaver.route &&
            currentRoute != NavRoute.Onboarding.route
        ) {
            val idleTimeoutMs = 300_000L // 5 minutes of verified idle time
            while (isActive) {
                val lastInteraction = activity?.lastInteractionTimeMs ?: System.currentTimeMillis()
                val idleElapsed = System.currentTimeMillis() - lastInteraction
                if (idleElapsed >= idleTimeoutMs) {
                    if (uiState.isPlaying && !screensaverDismissedByUser && currentRoute != NavRoute.Screensaver.route) {
                        isFullPlayerVisible = false
                        navController.navigate(NavRoute.Screensaver.route) {
                            launchSingleTop = true
                        }
                    }
                    break
                }
                val waitTime = (idleTimeoutMs - idleElapsed).coerceIn(1_000L, 10_000L)
                delay(waitTime)
            }
        }
    }

    var showTrackActionSheet by remember { mutableStateOf(false) }
    var showGlobalLyricsSheet by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var showQrCodeDialog by remember { mutableStateOf(false) }
    var showUpNextQueueSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Collect UI notifications/snackbars (e.g., Favorites, Recently Played)
    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { msg ->
            snackbarHostState.showSnackbar(
                message = msg,
                duration = androidx.compose.material3.SnackbarDuration.Short
            )
        }
    }

    // Show error toast/snackbar if stream error occurs
    LaunchedEffect(uiState.playbackError, uiState.playbackErrorDetails) {
        uiState.playbackErrorDetails?.let { details ->
            Log.e("MainActivity", "Stream Error Captured: ${details.toUserSummary()} (Code: ${details.errorCodeName}, HTTP: ${details.httpStatusCode ?: "N/A"})")
            FirebaseManager.recordException(Exception("Stream Error: ${details.errorCodeName}"))
        }
        uiState.playbackError?.let { err ->
            snackbarHostState.showSnackbar(err)
        }
    }

    val isCompactWidth = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact
    val isNavEligibleRoute = currentRoute != NavRoute.Onboarding.route &&
        currentRoute != NavRoute.CarMode.route &&
        currentRoute != NavRoute.Screensaver.route &&
        !isFullPlayerVisible
    val showBottomBar = isCompactWidth && isNavEligibleRoute
    val showNavigationRail = !isCompactWidth && isNavEligibleRoute

    SharedTransitionLayout(
        modifier = Modifier
            .fillMaxSize()
            .themeAmbientBackground()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showNavigationRail,
                enter = expandHorizontally(
                    animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Start
                ) + fadeIn(
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                ),
                exit = shrinkHorizontally(
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Start
                ) + fadeOut(
                    animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
                )
            ) {
                AppNavigationRail(
                    currentRoute = currentRoute,
                    isExpanded = showNavigationRail,
                    onNavigate = { route ->
                        if (route == NavRoute.Radio.route || route == NavRoute.Home.route) {
                            viewModel.setSelectedTab(com.easeaudio.ui.screens.HomeTab.Radio)
                        } else if (route == NavRoute.Podcast.route) {
                            viewModel.setSelectedTab(com.easeaudio.ui.screens.HomeTab.Podcast)
                        }
                        navController.navigate(route) {
                            popUpTo(navController.graph.startDestinationId) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
            
            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        )
                    }
                },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showBottomBar) {
                        BottomNavBar(
                            currentRoute = currentRoute,
                            onNavigate = { route ->
                                if (route == NavRoute.Radio.route || route == NavRoute.Home.route) {
                                    viewModel.setSelectedTab(com.easeaudio.ui.screens.HomeTab.Radio)
                                } else if (route == NavRoute.Podcast.route) {
                                    viewModel.setSelectedTab(com.easeaudio.ui.screens.HomeTab.Podcast)
                                }
                                navController.navigate(route) {
                                    popUpTo(navController.graph.startDestinationId) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        NavHost(
                            navController = navController,
                            startDestination = startDestination,
                            enterTransition = {
                                fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)) +
                                    scaleIn(initialScale = 0.98f, animationSpec = tween(220, easing = FastOutSlowInEasing))
                            },
                            exitTransition = {
                                fadeOut(animationSpec = tween(170, easing = FastOutSlowInEasing))
                            },
                            popEnterTransition = {
                                fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)) +
                                    scaleIn(initialScale = 0.98f, animationSpec = tween(220, easing = FastOutSlowInEasing))
                            },
                            popExitTransition = {
                                fadeOut(animationSpec = tween(170, easing = FastOutSlowInEasing))
                            }
                        ) {
                        composable(NavRoute.Onboarding.route) {
                            OnboardingScreen(
                                availableGenres = uiState.availableGenres.map { it.key },
                                availableCountries = uiState.availableCountries,
                                windowSizeClass = windowSizeClass,
                                onGenreSelected = { genre -> viewModel.setSelectedGenre(genre) },
                                onGenresSelected = { genres -> viewModel.setPreferredGenres(genres) },
                                onCountrySelected = { country -> viewModel.setSelectedCountry(country) },
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onCompleteOnboarding = completeOnboarding
                            )
                        }

                        composable(NavRoute.Home.route) {
                            HomeScreen(
                                uiState = uiState,
                                windowSizeClass = windowSizeClass,
                                onPlayPause = { viewModel.togglePlayPause() },
                                onNextStation = { viewModel.playNextStation() },
                                onPreviousStation = { viewModel.playPreviousStation() },
                                onSearchQueryChange = { viewModel.setSearchQuery(it) },
                                onSaveSearchQuery = { viewModel.saveSearchQuery(it) },
                                onDeleteSearchQuery = { viewModel.deleteSearchQuery(it) },
                                onClearSearchHistory = { viewModel.clearSearchHistory() },
                                onGenreSelect = { viewModel.setSelectedGenre(it) },
                                onCountrySelect = { viewModel.setSelectedCountry(it) },
                                onStationSelect = { station -> 
                                    FirebaseManager.logEvent("play_station", Bundle().apply { putString("station_name", station.name) })
                                    viewModel.playStation(station) 
                                },
                                onToggleFavorite = { station -> 
                                    FirebaseManager.logEvent("toggle_favorite", Bundle().apply { putString("station_name", station.name) })
                                    viewModel.toggleFavorite(station) 
                                },
                                onToggleListenLater = { station ->
                                    viewModel.toggleListenLater(station)
                                },
                                onSetSleepTimer = { mins ->
                                    viewModel.setSleepTimer(mins)
                                },
                                onBlockStation = { station -> viewModel.blockStation(station.id) },
                                onDemoteStation = { station -> viewModel.demoteStation(station.id) },
                                onUndemoteStation = { station -> viewModel.undemoteStation(station.id) },
                                onOpenAddStation = { viewModel.setShowAddStationDialog(true) },
                                onLoadMore = { viewModel.loadMoreStations() },
                                onRefresh = { viewModel.refreshStations() },
                                onRetryDiscovery = { viewModel.retryDiscovery() }
                            )
                        }

                        // BUG-D fix: NavRoute.Radio was a copy-paste duplicate of NavRoute.Home.
                        // Now redirects to Home and selects the Radio tab to avoid back-stack confusion
                        // and ensure any future HomeScreen changes only need to be made once.
                        composable(NavRoute.Radio.route) {
                            LaunchedEffect(Unit) {
                                viewModel.setSelectedTab(com.easeaudio.ui.screens.HomeTab.Radio)
                                navController.navigate(NavRoute.Home.route) {
                                    popUpTo(NavRoute.Radio.route) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        }

                        composable(NavRoute.Podcast.route) {
                            HomeScreen(
                                uiState = uiState,
                                windowSizeClass = windowSizeClass,
                                onPlayPause = { viewModel.togglePlayPause() },
                                onNextStation = { viewModel.playNextStation() },
                                onPreviousStation = { viewModel.playPreviousStation() },
                                onSearchQueryChange = { viewModel.setSearchQuery(it) },
                                onSaveSearchQuery = { viewModel.saveSearchQuery(it) },
                                onDeleteSearchQuery = { viewModel.deleteSearchQuery(it) },
                                onClearSearchHistory = { viewModel.clearSearchHistory() },
                                onGenreSelect = { viewModel.setSelectedGenre(it) },
                                onCountrySelect = { viewModel.setSelectedCountry(it) },
                                onStationSelect = { station -> 
                                    FirebaseManager.logEvent("play_station", Bundle().apply { putString("station_name", station.name) })
                                    viewModel.playStation(station) 
                                },
                                onToggleFavorite = { station -> 
                                    FirebaseManager.logEvent("toggle_favorite", Bundle().apply { putString("station_name", station.name) })
                                    viewModel.toggleFavorite(station) 
                                },
                                onToggleListenLater = { station ->
                                    viewModel.toggleListenLater(station)
                                },
                                onSetSleepTimer = { mins ->
                                    viewModel.setSleepTimer(mins)
                                },
                                onBlockStation = { station -> viewModel.blockStation(station.id) },
                                onDemoteStation = { station -> viewModel.demoteStation(station.id) },
                                onUndemoteStation = { station -> viewModel.undemoteStation(station.id) },
                                onOpenAddStation = { viewModel.setShowAddStationDialog(true) },
                                onLoadMore = { viewModel.loadMoreStations() },
                                onRefresh = { viewModel.refreshStations() },
                                onRetryDiscovery = { viewModel.retryDiscovery() }
                            )
                        }

                        composable(NavRoute.Favorites.route) {
                            FavoritesScreen(
                                favoriteStations = uiState.favoriteStations,
                                listenLaterItems = uiState.listenLaterItems,
                                recentHistory = uiState.recentStations,
                                upNextCount = uiState.upNextQueue.size,
                                currentStation = syncedCurrentStation,
                                isPlaying = uiState.isPlaying,
                                isLoading = uiState.isLoading,
                                demotedStationIds = uiState.demotedStationIds,
                                failedStationIds = uiState.failedStationIds,
                                onStationSelect = { station -> 
                                    FirebaseManager.logEvent("play_station", Bundle().apply { putString("station_name", station.name) })
                                    viewModel.playStation(station) 
                                },
                                onToggleFavorite = { station -> 
                                    FirebaseManager.logEvent("toggle_favorite", Bundle().apply { putString("station_name", station.name) })
                                    viewModel.toggleFavorite(station) 
                                },
                                onToggleListenLater = { station ->
                                    viewModel.toggleListenLater(station)
                                },
                                onClearListenLater = {
                                    viewModel.clearListenLater()
                                },
                                onOpenQueue = { showUpNextQueueSheet = true },
                                onPlayDownloadedEpisode = { show, episode ->
                                    viewModel.playEpisode(show, episode)
                                },
                                onBlockStation = { station -> viewModel.blockStation(station.id) },
                                onDemoteStation = { station -> viewModel.demoteStation(station.id) },
                                onUndemoteStation = { station -> viewModel.undemoteStation(station.id) }
                            )
                        }

                        composable(NavRoute.Settings.route) {
                            var showAlarmDialog by remember { mutableStateOf(false) }
                            var showInsightsDialog by remember { mutableStateOf(false) }

                            com.easeaudio.ui.screens.SettingsScreen(
                                sleepTimerRemaining = uiState.sleepTimerRemaining,
                                sleepFadeOutSeconds = uiState.sleepFadeOutSeconds,
                                activeEqPreset = uiState.activeEqPreset,
                                favoritesCount = uiState.favoriteStations.size,
                                listenLaterCount = uiState.listenLaterItems.size,
                                selectedCountry = uiState.selectedCountry,
                                isBatterySaverEnabled = uiState.isBatterySaverEnabled,
                                onToggleBatterySaver = { viewModel.toggleBatterySaver() },
                                isAutoPlayOnStartupEnabled = uiState.isAutoPlayOnStartupEnabled,
                                onToggleAutoPlayOnStartup = { viewModel.toggleAutoPlayOnStartup() },
                                isAutoScreensaverEnabled = uiState.isAutoScreensaverEnabled,
                                onToggleAutoScreensaver = { viewModel.toggleAutoScreensaver() },
                                isVolumeSafetyEnabled = uiState.isVolumeSafetyEnabled,
                                onToggleVolumeSafety = { viewModel.toggleVolumeSafety() },
                                isNightAudioModeEnabled = uiState.isNightAudioModeEnabled,
                                onToggleNightAudioMode = { viewModel.toggleNightAudioMode() },
                                todayListeningMinutes = uiState.todayListeningMinutes,
                                currentStreakDays = uiState.currentStreakDays,
                                last7DaysListening = uiState.last7DaysListening,
                                onOpenListeningInsights = {
                                    viewModel.audioComfortManager.refreshWeeklyListening()
                                    showInsightsDialog = true
                                },
                                onOpenEqualizer = { viewModel.setShowEqualizerDialog(true) },
                                onOpenSleepTimer = { viewModel.setShowSleepTimerDialog(true) },
                                onOpenRadioAlarm = { showAlarmDialog = true },
                                onOpenAppearance = { viewModel.setShowAppearanceDialog(true) },
                                onOpenOnboarding = { navController.navigate(NavRoute.Onboarding.route) },
                                onOpenBlockedDialog = { viewModel.setShowBlockedDialog(true) },
                                onOpenAttribution = { viewModel.setShowAttributionDialog(true) },
                                onOpenBackup = { showBackupDialog = true },
                                onOpenDiagnostics = { showDiagnosticsDialog = true }
                            )

                            if (showAlarmDialog) {
                                com.easeaudio.ui.components.AlarmDialog(
                                    currentStation = syncedCurrentStation,
                                    availableStations = uiState.favoriteStations + uiState.stations,
                                    onDismiss = { showAlarmDialog = false }
                                )
                            }

                            if (showInsightsDialog) {
                                val insightsStations = remember(
                                    uiState.mostPlayedRadioStations,
                                    uiState.mostPlayedPodcastStations,
                                    uiState.recentStations,
                                    uiState.favoriteStations
                                ) {
                                    uiState.mostPlayedRadioStations +
                                        uiState.mostPlayedPodcastStations +
                                        uiState.recentStations +
                                        uiState.favoriteStations
                                }
                                com.easeaudio.ui.components.ListeningInsightsDialog(
                                    last7Days = uiState.last7DaysListening,
                                    currentStreakDays = uiState.currentStreakDays,
                                    allKnownStations = insightsStations,
                                    onPlayStation = { station -> viewModel.playStation(station) },
                                    onDismiss = { showInsightsDialog = false }
                                )
                            }
                        }

                        composable(NavRoute.Screensaver.route) {
                            ScreensaverScreen(
                                currentStation = syncedCurrentStation,
                                isPlaying = uiState.isPlaying,
                                streamTitle = uiState.streamTitle,
                                waveAmplitudes = waveAmplitudes,
                                sleepTimerRemaining = uiState.sleepTimerRemaining,
                                trackArtworkUrl = uiState.trackArtworkUrl,
                                onTogglePlay = { viewModel.togglePlayPause() },
                                onOpenSleepTimer = { viewModel.setShowSleepTimerDialog(true) },
                                onToggleFavorite = { syncedCurrentStation?.let { viewModel.toggleFavorite(it) } }
                            )
                        }

                        composable(NavRoute.CarMode.route) {
                            CarModeScreen(
                                uiState = uiState,
                                waveAmplitudes = waveAmplitudes,
                                onPlayPause = { viewModel.togglePlayPause() },
                                onNextStation = { viewModel.playNextStation() },
                                onPreviousStation = { viewModel.playPreviousStation() },
                                onSelectStation = { viewModel.playStation(it) },
                                onEpisodeSelect = { show, episode -> viewModel.playEpisode(show, episode) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onTabSelect = { viewModel.setSelectedTab(it) },
                                onGenreSelect = { viewModel.setSelectedGenre(it) },
                                onCountrySelect = { viewModel.setSelectedCountry(it) },
                                onSearchQueryChange = { viewModel.setSearchQuery(it) },
                                onLoadMore = { viewModel.loadMoreStations() },
                                onSeekRelative = { offsetMs -> viewModel.playerManager.seekRelative(offsetMs) },
                                onSeek = { posMs -> viewModel.playerManager.seekTo(posMs) },
                                onPlaybackSpeedChange = { speed -> viewModel.setPlaybackSpeed(speed) },
                                onOpenSleepTimer = { viewModel.setShowSleepTimerDialog(true) },
                                onOpenEqualizer = { viewModel.setShowEqualizerDialog(true) },
                                onOpenEpisodes = { viewModel.setShowEpisodesSheet(true) },
                                onOpenQueue = { showUpNextQueueSheet = true },
                                eqPresets = viewModel.eqPresets,
                                onExitCarMode = {
                                    if (!navController.popBackStack()) {
                                        navController.navigate(NavRoute.Home.route) {
                                            popUpTo(NavRoute.CarMode.route) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }
                    }

                    // Mini Player - Only shown if a stream is actively playing/loading or session was explicitly started by user
                    val isPlayerActive = syncedCurrentStation != null && (uiState.isPlaying || uiState.isLoading || hasActiveSession)

                    val shouldShowMiniPlayer = !isFullPlayerVisible &&
                            currentRoute != NavRoute.Screensaver.route &&
                            currentRoute != NavRoute.CarMode.route &&
                            currentRoute != NavRoute.Onboarding.route &&
                            isPlayerActive

                    androidx.compose.animation.AnimatedVisibility(
                        visible = shouldShowMiniPlayer,
                        enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(240)),
                        exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(180)),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            com.easeaudio.ui.components.NotificationPermissionReminder(
                                visible = (uiState.currentStation != null && (uiState.isPlaying || uiState.isLoading) && !hasNotificationPermission && !isPlaytimePermissionDismissed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU),
                                onRequestPermission = onRequestNotificationPermission,
                                onDismiss = { isPlaytimePermissionDismissed = true }
                            )

                            MiniPlayer(
                                station = syncedCurrentStation,
                                isPlaying = uiState.isPlaying,
                                isLoading = uiState.isLoading,
                                streamTitle = uiState.streamTitle,
                                waveAmplitudes = waveAmplitudes,
                                currentPosition = uiState.currentPlaybackPosition,
                                totalDuration = uiState.totalPlaybackDuration,
                                trackArtworkUrl = uiState.trackArtworkUrl,
                                onTogglePlay = { viewModel.togglePlayPause() },
                                onToggleFavorite = { syncedCurrentStation?.let { viewModel.toggleFavorite(it) } },
                                onOpenFullPlayer = { isFullPlayerVisible = true },
                                onOpenTrackOptions = { showTrackActionSheet = true },
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this@AnimatedVisibility
                            )
                        }
                    }

                    if (showTrackActionSheet && !uiState.streamTitle.isNullOrBlank()) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        com.easeaudio.ui.components.TrackActionSheet(
                            trackTitle = uiState.streamTitle.orEmpty(),
                            stationName = syncedCurrentStation?.name ?: "Radio",
                            stationGenre = syncedCurrentStation?.genre ?: "",
                            isFavorite = syncedCurrentStation?.isFavorite ?: false,
                            isListenLater = uiState.listenLaterItems.any { it.id == syncedCurrentStation?.id },
                            onToggleFavorite = syncedCurrentStation?.let { { viewModel.toggleFavorite(it) } },
                            onToggleListenLater = syncedCurrentStation?.let { { viewModel.toggleListenLater(it) } },
                            onSetAsAlarmStation = syncedCurrentStation?.let { st ->
                                {
                                    com.easeaudio.alarm.RadioAlarmManager.setWakeUpStation(context, st.id, st.name, st.streamUrl)
                                    android.widget.Toast.makeText(context, context.getString(R.string.alarm_station_saved), android.widget.Toast.LENGTH_SHORT).show()
                                }
                            },
                            onBlockStation = { syncedCurrentStation?.let { viewModel.blockStation(it.id) } },
                            onOpenLyrics = {
                                viewModel.fetchLyricsForCurrentTrack()
                                showGlobalLyricsSheet = true
                            },
                            onOpenQrCode = { showQrCodeDialog = true },
                            onDismiss = { showTrackActionSheet = false }
                        )
                    }

                    if (showGlobalLyricsSheet) {
                        com.easeaudio.ui.components.LyricsBottomSheet(
                            lyrics = uiState.currentLyrics,
                            isLoading = uiState.isLoadingLyrics,
                            streamTitle = uiState.streamTitle,
                            currentPositionMs = uiState.currentPlaybackPosition,
                            onDismiss = { showGlobalLyricsSheet = false }
                        )
                    }
                }
            }
        }
        }

        // Full Player Overlay with Shared Element Hero Transition
        AnimatedVisibility(
            visible = isFullPlayerVisible,
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialOffsetY = { it / 3 }
            ) + fadeIn(tween(260, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                targetOffsetY = { it / 3 }
            ) + fadeOut(tween(180)),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(20f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                PlayerScreen(
                    station = syncedCurrentStation,
                    windowSizeClass = windowSizeClass,
                    isPlaying = uiState.isPlaying,
                    isLoading = uiState.isLoading,
                    streamTitle = uiState.streamTitle,
                    waveAmplitudes = waveAmplitudes,
                    volume = uiState.volume,
                    sleepTimerRemaining = uiState.sleepTimerRemaining,
                    activeEqPreset = uiState.activeEqPreset,
                    eqPresets = viewModel.eqPresets,
                    playbackError = uiState.playbackError,
                    trackArtworkUrl = uiState.trackArtworkUrl,
                    currentLyrics = uiState.currentLyrics,
                    isLoadingLyrics = uiState.isLoadingLyrics,
                    hasNotificationPermission = hasNotificationPermission,
                    onFetchLyrics = { viewModel.fetchLyricsForCurrentTrack() },
                    currentPosition = uiState.currentPlaybackPosition,
                    totalDuration = uiState.totalPlaybackDuration,
                    playbackSpeed = uiState.playbackSpeed,
                    onPlaybackSpeedChange = { speed -> viewModel.playerManager.setPlaybackSpeed(speed) },
                    isSkipSilenceEnabled = uiState.isSkipSilenceEnabled,
                    onToggleSkipSilence = { enabled -> viewModel.setSkipSilenceEnabled(enabled) },
                    isVoiceBoostEnabled = uiState.isVoiceBoostEnabled,
                    onToggleVoiceBoost = { enabled -> viewModel.setVoiceBoostEnabled(enabled) },
                    skipBackSeconds = uiState.skipBackSeconds,
                    skipForwardSeconds = uiState.skipForwardSeconds,
                    onOpenEpisodes = { viewModel.setShowEpisodesSheet(true) },
                    upNextCount = uiState.upNextQueue.size,
                    onOpenQueue = { showUpNextQueueSheet = true },
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onTogglePlay = { viewModel.togglePlayPause() },
                    onToggleFavorite = { syncedCurrentStation?.let { viewModel.toggleFavorite(it) } },
                    isListenLater = uiState.listenLaterItems.any { it.id == syncedCurrentStation?.id },
                    onToggleListenLater = { syncedCurrentStation?.let { viewModel.toggleListenLater(it) } },
                    onVolumeChange = { viewModel.playerManager.setVolume(it) },
                    onOpenSleepTimer = { viewModel.setShowSleepTimerDialog(true) },
                    onOpenEqualizer = { viewModel.setShowEqualizerDialog(true) },
                    onOpenTrackOptions = { showTrackActionSheet = true },
                    onOpenScreensaver = {
                        isFullPlayerVisible = false
                        navController.navigate(NavRoute.Screensaver.route)
                    },
                    onOpenCarMode = {
                        isFullPlayerVisible = false
                        navController.navigate(NavRoute.CarMode.route)
                    },
                    onRetryStream = { viewModel.retryCurrentStation() },
                    onPlayNextStation = { viewModel.playNextStation() },
                    onPlayPreviousStation = { viewModel.playPreviousStation() },
                    onSeekRelative = { offsetMs -> viewModel.playerManager.seekRelative(offsetMs) },
                    onSeek = { posMs -> viewModel.playerManager.seekTo(posMs) },
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@AnimatedVisibility,
                    onBack = { isFullPlayerVisible = false }
                )
            }
        }

        val activePrompt by viewModel.smartEngagementManager.activePrompt.collectAsState()
        val updateInfo by viewModel.smartEngagementManager.updateInfo.collectAsState()

        // Dialogs
        if (uiState.showSleepTimerDialog) {
            SleepTimerDialog(
                activeTimerMinutes = uiState.sleepTimerRemaining,
                fadeOutSeconds = uiState.sleepFadeOutSeconds,
                onSelectMinutes = { mins -> viewModel.setSleepTimer(mins) },
                onSelectFadeOutSeconds = { secs -> viewModel.setSleepFadeOutSeconds(secs) },
                onCancelTimer = { viewModel.cancelSleepTimer() },
                onDismiss = { viewModel.setShowSleepTimerDialog(false) }
            )
        }

        if (uiState.showEqualizerDialog) {
            EqualizerDialog(
                activePreset = uiState.activeEqPreset,
                presets = viewModel.eqPresets,
                eqBandGains = uiState.eqBandGains,
                isAudioBoosterEnabled = uiState.isAudioBoosterEnabled,
                onToggleAudioBooster = { enabled -> viewModel.setAudioBoosterEnabled(enabled) },
                isSkipSilenceEnabled = uiState.isSkipSilenceEnabled,
                onToggleSkipSilence = { enabled -> viewModel.setSkipSilenceEnabled(enabled) },
                isVoiceBoostEnabled = uiState.isVoiceBoostEnabled,
                onToggleVoiceBoost = { enabled -> viewModel.setVoiceBoostEnabled(enabled) },
                skipBackSeconds = uiState.skipBackSeconds,
                onSelectSkipBackSeconds = { sec -> viewModel.setSkipBackSeconds(sec) },
                skipForwardSeconds = uiState.skipForwardSeconds,
                onSelectSkipForwardSeconds = { sec -> viewModel.setSkipForwardSeconds(sec) },
                onSelectPreset = { preset -> viewModel.setEqPreset(preset) },
                onEqBandChange = { idx, gain -> viewModel.setEqBandGain(idx, gain) },
                onResetEq = { viewModel.resetEqBands() },
                onDismiss = { viewModel.setShowEqualizerDialog(false) }
            )
        }

        if (uiState.showAddStationDialog) {
            AddStationDialog(
                onAddStation = { name, url, genre -> viewModel.addCustomStation(name, url, genre) },
                onDismiss = { viewModel.setShowAddStationDialog(false) }
            )
        }

        if (uiState.showBlockedDialog) {
            com.easeaudio.ui.components.BlockedStationsDialog(
                filterConfig = uiState.filterConfig,
                blockedStations = uiState.blockedStations,
                onToggleAdultFilter = { enabled -> viewModel.setFilterAdultContent(enabled) },
                onTogglePoliticsFilter = { enabled -> viewModel.setFilterPoliticsContent(enabled) },
                onToggleReligiousFilter = { enabled -> viewModel.setFilterReligiousContent(enabled) },
                onAddCustomKeyword = { keyword -> viewModel.addCustomFilterKeyword(keyword) },
                onRemoveCustomKeyword = { keyword -> viewModel.removeCustomFilterKeyword(keyword) },
                onClearCustomKeywords = { viewModel.clearCustomFilterKeywords() },
                onUnblockStation = { stationId -> viewModel.unblockStation(stationId) },
                onClearAllBlocked = { viewModel.clearAllBlockedStations() },
                onDismiss = { viewModel.setShowBlockedDialog(false) }
            )
        }

        if (uiState.showEpisodesSheet && syncedCurrentStation != null) {
            com.easeaudio.ui.components.PodcastEpisodesSheet(
                show = syncedCurrentStation,
                episodes = uiState.currentEpisodesList,
                currentEpisode = uiState.currentEpisode,
                isPlaying = uiState.isPlaying,
                isLoading = uiState.isLoading || uiState.isLoadingEpisodes,
                currentPlaybackPosition = uiState.currentPlaybackPosition,
                queuedEpisodeIds = uiState.upNextQueue.map { it.episode.id }.toSet(),
                onSelectEpisode = { episode ->
                    viewModel.playEpisode(syncedCurrentStation, episode)
                },
                onEnqueueEpisode = { episode ->
                    viewModel.enqueueEpisode(syncedCurrentStation, episode)
                },
                onPlayEpisodeNext = { episode ->
                    viewModel.playEpisodeNext(syncedCurrentStation, episode)
                },
                onOpenQueue = {
                    viewModel.setShowEpisodesSheet(false)
                    showUpNextQueueSheet = true
                },
                onSeek = { posMs ->
                    viewModel.playerManager.seekTo(posMs)
                },
                onDismiss = { viewModel.setShowEpisodesSheet(false) }
            )
        }

        if (showUpNextQueueSheet) {
            com.easeaudio.ui.components.UpNextQueueSheet(
                queue = uiState.upNextQueue,
                recentHistory = uiState.recentStations,
                currentStation = syncedCurrentStation,
                currentStreamTitle = uiState.streamTitle,
                isAutoAdvanceEnabled = uiState.isAutoAdvanceEnabled,
                onToggleAutoAdvance = { enabled -> viewModel.setAutoAdvanceEnabled(enabled) },
                onPlayQueuedEpisode = { queued ->
                    viewModel.playEpisode(queued.show, queued.episode)
                    showUpNextQueueSheet = false
                },
                onRemoveQueuedEpisode = { epId -> viewModel.removeQueuedEpisode(epId) },
                onMoveUp = { idx -> viewModel.moveQueuedEpisodeUp(idx) },
                onMoveDown = { idx -> viewModel.moveQueuedEpisodeDown(idx) },
                onClearQueue = { viewModel.clearUpNextQueue() },
                onPlayHistoryStation = { station -> viewModel.playStation(station) },
                onDismiss = { showUpNextQueueSheet = false }
            )
        }

        if (uiState.showAppearanceDialog) {
            AppearanceSelectionScreen(
                currentTheme = AppThemeState.currentTheme,
                themes = AppThemeState.ThemePresets,
                selectedLauncherIcon = uiState.selectedLauncherIcon,
                onSelectLauncherIcon = { viewModel.setLauncherIcon(it) },
                onDismiss = { viewModel.setShowAppearanceDialog(false) },
                onSelectTheme = { theme ->
                    AppThemeState.saveTheme(context, theme.id)
                }
            )
        }

        if (uiState.showAttributionDialog) {
            AttributionDialog(onDismiss = { viewModel.setShowAttributionDialog(false) })
        }

        if (showBackupDialog) {
            com.easeaudio.ui.components.LibraryBackupDialog(
                favorites = uiState.favoriteStations,
                listenLater = uiState.listenLaterItems,
                activeEqPreset = uiState.activeEqPreset,
                eqBandGains = uiState.eqBandGains,
                sleepFadeOutSeconds = uiState.sleepFadeOutSeconds,
                skipSilenceEnabled = uiState.isSkipSilenceEnabled,
                voiceBoostEnabled = uiState.isVoiceBoostEnabled,
                skipBackSeconds = uiState.skipBackSeconds,
                skipForwardSeconds = uiState.skipForwardSeconds,
                onRestoreBackupV3 = { payload -> viewModel.restoreBackupV3(payload) },
                onDismiss = { showBackupDialog = false }
            )
        }

        if (showDiagnosticsDialog) {
            com.easeaudio.ui.components.DiagnosticsDialog(
                station = syncedCurrentStation,
                isPlaying = uiState.isPlaying,
                isLoading = uiState.isLoading,
                currentPositionMs = uiState.currentPlaybackPosition,
                totalDurationMs = uiState.totalPlaybackDuration,
                onDismiss = { showDiagnosticsDialog = false }
            )
        }

        if (showQrCodeDialog && syncedCurrentStation != null) {
            com.easeaudio.ui.components.QrCodeDialog(
                title = syncedCurrentStation.name,
                subtitle = syncedCurrentStation.genre,
                url = syncedCurrentStation.streamUrl,
                onDismiss = { showQrCodeDialog = false }
            )
        }

        // Smart Engagement Dialogs
        val activity = androidx.activity.compose.LocalActivity.current
        val hasOtherActiveDialog = uiState.showSleepTimerDialog ||
                uiState.showEqualizerDialog ||
                uiState.showAddStationDialog ||
                uiState.showBlockedDialog ||
                uiState.showAppearanceDialog ||
                uiState.showEpisodesSheet ||
                showUpNextQueueSheet ||
                showBackupDialog ||
                showDiagnosticsDialog ||
                showQrCodeDialog

        if (!hasOtherActiveDialog || updateInfo.isForceUpdate) {
            when (activePrompt) {
                com.easeaudio.engagement.EngagementPromptType.RATE_5_STARS -> {
                    RateAppDialog(
                        onRateSubmitted = { stars -> viewModel.smartEngagementManager.onRatingCompleted(stars, activity) },
                        onDismiss = { viewModel.smartEngagementManager.onRatingDismissed() }
                    )
                }
                com.easeaudio.engagement.EngagementPromptType.SHARE_APP -> {
                    ShareAppDialog(
                        onShareConfirmed = { viewModel.smartEngagementManager.onShareCompleted() },
                        onDismiss = { viewModel.smartEngagementManager.onShareDismissed() }
                    )
                }
                com.easeaudio.engagement.EngagementPromptType.UPDATE_APP -> {
                    UpdateAppDialog(
                        updateInfo = updateInfo,
                        onUpdateConfirmed = { viewModel.smartEngagementManager.onUpdateConfirmed() },
                        onDismiss = { viewModel.smartEngagementManager.onUpdateDismissed() }
                    )
                }
                com.easeaudio.engagement.EngagementPromptType.DONATION_PROMPT -> {
                    com.easeaudio.ui.components.DonationDialog(
                        onDismiss = { viewModel.smartEngagementManager.dismissDonationDialog() }
                    )
                }
                com.easeaudio.engagement.EngagementPromptType.NONE -> {}
            }
        }
        }
    }
}
