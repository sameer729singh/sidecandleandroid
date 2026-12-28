package com.sidecandle.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.DarkTertiary
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.TextSecondary
import com.sidecandle.app.auth.AuthSessionState
import com.sidecandle.app.auth.FirebaseGoogleAuthHelper
import com.sidecandle.app.auth.GoogleSignInAuthScreen
import com.sidecandle.app.cloud.CloudSyncViewModel
import com.sidecandle.app.feasibility.accessibility.DeviceDiagnostics
import com.sidecandle.app.SideCandleApplication
import com.sidecandle.app.ui.alerts.AlertSettingsScreen
import com.sidecandle.app.ui.autobotresult.AutoBotResultScreen
import com.sidecandle.app.ui.autobotresult.AutoBotResultViewModel
import com.sidecandle.app.ui.autobotresult.LiveBotRepository
import com.sidecandle.app.ui.autobotrun.AutoBotRunScreen
import com.sidecandle.app.ui.broker.AutoTradeScreen
import com.sidecandle.app.ui.broker.AutoTradingSettingsScreen
import com.sidecandle.app.ui.broker.BrokerAccountDashboardScreen
import com.sidecandle.app.ui.broker.LivePositionsScreen
import com.sidecandle.app.ui.broker.ManualTradeScreen
import com.sidecandle.app.ui.chart.ChartWorkstationScreen
import com.sidecandle.app.ui.chart.EmergencyStopPositionsDialog
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.reliability.BiometricCheckResult
import com.sidecandle.app.reliability.BiometricGuardManager
import com.sidecandle.app.ui.components.BiometricAppLockOverlay
import com.sidecandle.app.ui.components.FloatingPillBottomBar
import com.sidecandle.app.ui.components.LiveModeConfirmDialog
import com.sidecandle.app.ui.components.ModeStatusPill
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.PaperModeBlue
import com.sidecandle.app.ui.components.PaperModeBlueContainer
import com.sidecandle.app.ui.components.PaperModeTopStrip
import com.sidecandle.app.ui.components.SideCandleBrandLogoIcon
import com.sidecandle.app.ui.components.SideCandleSplashOverlay
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.obsidianAmbientGlow
import com.sidecandle.app.ui.customstrategy.CustomStrategyEditorScreen
import com.sidecandle.app.ui.customstrategy.CustomStrategyMonitorAndBacktestScreen
import com.sidecandle.app.ui.ematrendline.EmaTrendlineBotScreen
import com.sidecandle.app.ui.hedgebot.HedgeBotScreen
import com.sidecandle.app.ui.history.HistoryScreen
import com.sidecandle.app.ui.home.HomeDashboardScreen
import com.sidecandle.app.ui.monitoring.BatteryOemGuideScreen
import com.sidecandle.app.ui.monitoring.ConnectionHealthScreen
import com.sidecandle.app.ui.navigation.SIDE_CANDLE_BOTTOM_TABS
import com.sidecandle.app.ui.navigation.SideCandleRoutes
import com.sidecandle.app.ui.settings.SettingsScreen
import com.sidecandle.app.ui.strategies.StrategiesHubSegment
import com.sidecandle.app.ui.strategies.StrategiesScreen
import com.example.ui.theme.SideCandleTheme
import androidx.compose.foundation.layout.statusBarsPadding
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun SideCandleApp(
    viewModel: SideCandleViewModel = viewModel()
) {
    val context = LocalContext.current
    val appContainer = remember(context) {
        (context.applicationContext as SideCandleApplication).container
    }
    val sessionState by appContainer.authSessionManager.sessionState.collectAsStateWithLifecycle()
    var showSplash by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(sessionState) {
        appContainer.exnessApiCoordinator.refreshAuthState()
        if (sessionState is AuthSessionState.Authenticated && !(sessionState as AuthSessionState.Authenticated).isLocalOfflineMode) {
            appContainer.exnessApiCoordinator.autoConnectIfConfigured()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (val auth = sessionState) {
            is AuthSessionState.Loading -> {
                Box(modifier = Modifier.fillMaxSize())
            }
            is AuthSessionState.SignedOut -> {
                GoogleSignInAuthScreen(
                    sessionManager = appContainer.authSessionManager,
                    signedOutState = auth
                )
            }
            is AuthSessionState.Authenticated -> {
                key(auth.uid) {
                    SideCandleAuthenticatedApp(
                        currentUser = auth,
                        onSignOut = {
                            FirebaseGoogleAuthHelper.signOutGoogleAndFirebase(context)
                            appContainer.authSessionManager.logout()
                        },
                        viewModel = viewModel
                    )
                }
            }
        }
        if (showSplash) {
            SideCandleSplashOverlay(onFinished = { showSplash = false })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SideCandleAuthenticatedApp(
    currentUser: AuthSessionState.Authenticated,
    onSignOut: suspend () -> Unit,
    viewModel: SideCandleViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val navController = rememberNavController()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val appContainer = remember(context) {
        (context.applicationContext as SideCandleApplication).container
    }
    val exnessTradingRepository = appContainer.exnessTradingRepository
    val exnessState by exnessTradingRepository.state.collectAsStateWithLifecycle()
    val exnessMode = exnessState.accountMode

    val cloudViewModel: CloudSyncViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                CloudSyncViewModel(currentUserId = currentUser.uid)
            }
        }
    )
    val cloudState by cloudViewModel.uiState.collectAsStateWithLifecycle()

    // Automatically index closed paper trades in local state controller
    LaunchedEffect(state.closedBrokerPositions) {
        if (state.closedBrokerPositions.isNotEmpty()) {
            cloudViewModel.backupClosedTradesIfNeeded(state.closedBrokerPositions)
        }
    }

    // Hydrate favorite watchlist symbols from cloud once per signed-in session
    var hasHydratedCloudWatchlist by remember(currentUser.uid) { mutableStateOf(false) }
    LaunchedEffect(cloudState.cloudFavoriteSymbols) {
        val synced = cloudState.cloudFavoriteSymbols
        if (!hasHydratedCloudWatchlist && synced != null) {
            hasHydratedCloudWatchlist = true
            if (synced.isNotEmpty()) {
                viewModel.applySyncedFavoriteSymbols(synced)
            }
        }
    }

    fun handleToggleFavorite(symbol: String, isFavorite: Boolean) {
        viewModel.toggleInstrumentFavorite(symbol, isFavorite)
        val currentFavs = state.marketInstruments
            .filter { it.isFavorite }
            .map { it.symbol.uppercase(Locale.US) }
            .toMutableSet()
        val normalized = symbol.trim().uppercase(Locale.US)
        if (isFavorite) currentFavs.add(normalized) else currentFavs.remove(normalized)
        cloudViewModel.syncWatchlistFavorites(currentFavs.sorted())
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: SideCandleRoutes.HOME_DASHBOARD
    var preferredStrategiesSegment by remember { mutableStateOf(StrategiesHubSegment.MY_CODE) }

    val isSubRoute = currentRoute == SideCandleRoutes.HISTORY ||
        currentRoute == SideCandleRoutes.STRATEGIES ||
        currentRoute == SideCandleRoutes.SETTINGS ||
        currentRoute == SideCandleRoutes.CONNECTION_HEALTH ||
        currentRoute == SideCandleRoutes.BATTERY_GUIDE ||
        currentRoute == SideCandleRoutes.ALERT_SETTINGS ||
        currentRoute == SideCandleRoutes.BROKER_ACCOUNT ||
        currentRoute == SideCandleRoutes.AUTO_TRADING_SETTINGS ||
        currentRoute == SideCandleRoutes.AUTO_BOT_RESULT ||
        currentRoute == SideCandleRoutes.AUTO_BOT_RUN ||
        currentRoute == SideCandleRoutes.EMA_TRENDLINE_BOT ||
        currentRoute == SideCandleRoutes.HEDGE_BOT ||
        currentRoute.startsWith("custom_strategy_editor") ||
        currentRoute.startsWith("custom_strategy_monitor")
    val showBackOnTopBar = isSubRoute

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onNotificationPermissionResult(granted)
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.onNotificationPermissionResult(true)
        }
    }

    val isLiveTradingMode = state.preferences.accountMode == AccountMode.REAL && state.preferences.realModeDoubleConfirmed
    var pendingLiveGuard by remember { mutableStateOf<PendingLiveGuard?>(null) }
    var isAppLocked by rememberSaveable(currentUser.uid) { mutableStateOf(false) }
    var lockErrorMessage by remember { mutableStateOf<String?>(null) }
    var isAuthenticatingBiometric by remember { mutableStateOf(false) }

    fun triggerAppUnlockPrompt() {
        if (isAuthenticatingBiometric) return
        isAuthenticatingBiometric = true
        lockErrorMessage = null
        BiometricGuardManager.authenticate(
            context = context,
            title = "Unlock Side Candle",
            subtitle = "Use fingerprint, Face ID, or device PIN to continue"
        ) { result ->
            isAuthenticatingBiometric = false
            when (result) {
                BiometricCheckResult.Authenticated -> {
                    isAppLocked = false
                    lockErrorMessage = null
                }
                BiometricCheckResult.NoCredentialEnrolled -> {
                    isAppLocked = false
                    lockErrorMessage = null
                    scope.launch {
                        snackbarHostState.showSnackbar("No screen lock enrolled on this device.")
                    }
                }
                is BiometricCheckResult.Cancelled -> {
                    lockErrorMessage = "Authentication cancelled. Tap below to retry."
                }
                is BiometricCheckResult.Error -> {
                    lockErrorMessage = result.message.ifBlank { "Unable to verify identity." }
                }
            }
        }
    }

    fun requestLiveGuardedAction(
        title: String,
        message: String,
        onAuthorized: () -> Unit
    ) {
        pendingLiveGuard = PendingLiveGuard(title = title, message = message, onAuthorized = onAuthorized)
    }

    DisposableEffect(lifecycleOwner, state.securityPreferences.biometricAppLockEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (state.securityPreferences.biometricAppLockEnabled && !isAuthenticatingBiometric) {
                        isAppLocked = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.refreshEnvironment()
                    if (state.securityPreferences.biometricAppLockEnabled && isAppLocked) {
                        triggerAppUnlockPrompt()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(state.pendingDetailAlertId) {
        if (state.pendingDetailAlertId != null && currentRoute != SideCandleRoutes.HISTORY) {
            navigateTopLevel(SideCandleRoutes.HISTORY)
        }
    }

    LaunchedEffect(state.pendingOpenChartSymbol) {
        val sym = state.pendingOpenChartSymbol
        if (!sym.isNullOrBlank()) {
            viewModel.selectChartSymbol(sym)
            if (currentRoute != SideCandleRoutes.CHART_WORKSTATION) {
                navigateTopLevel(SideCandleRoutes.CHART_WORKSTATION)
            }
            viewModel.consumePendingOpenChartSymbol()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(SideCandleTheme.palette.background)
    ) {
        val useNavRail = maxWidth >= 600.dp
        val showFloatingPill = !useNavRail && !isSubRoute
        val showAppTopBar = currentRoute != SideCandleRoutes.HOME_DASHBOARD
        val palette = SideCandleTheme.palette
        val navAccent = if (palette.isDark) BullishEmerald else palette.royalBlue

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = Color.Transparent,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = if (showFloatingPill) 92.dp else 8.dp)
                )
            },
            topBar = {
                val topTitle = when (currentRoute) {
                    SideCandleRoutes.CONNECTION_HEALTH -> "Feed Health"
                    SideCandleRoutes.BATTERY_GUIDE -> "Background Setup"
                    SideCandleRoutes.ALERT_SETTINGS -> "Alert Settings"
                    SideCandleRoutes.BROKER_ACCOUNT -> "Account"
                    SideCandleRoutes.AUTO_TRADING_SETTINGS -> "Auto-Trade Rules"
                    SideCandleRoutes.AUTO_BOT_RESULT -> "Auto Bot Result"
                    SideCandleRoutes.AUTO_BOT_RUN -> "AutoBot Run"
                    SideCandleRoutes.EMA_TRENDLINE_BOT -> "200 EMA Breakout"
                    SideCandleRoutes.HEDGE_BOT -> "HedgeBot"
                    SideCandleRoutes.CUSTOM_STRATEGY_EDITOR -> "Bot Code Editor"
                    SideCandleRoutes.CUSTOM_STRATEGY_MONITOR -> "Bot Console & Backtest"
                    SideCandleRoutes.CHART_WORKSTATION -> state.marketSnapshot.symbol.ifBlank { "Live Chart" }
                    SideCandleRoutes.MANUAL_TRADE -> "Trade"
                    SideCandleRoutes.AUTO_TRADE -> "Bots & Risk"
                    SideCandleRoutes.STRATEGIES -> "Bots & Strategies"
                    SideCandleRoutes.LIVE_POSITIONS -> "Open"
                    SideCandleRoutes.HISTORY -> "Insights"
                    SideCandleRoutes.SETTINGS -> "Settings"
                    else -> stringResource(R.string.app_name)
                }

                val topBarBg = if (palette.isDark) palette.background else palette.cardSurface
                Column(modifier = Modifier.background(topBarBg)) {
                    PaperModeTopStrip(
                        visible = !exnessMode.isConnected,
                        modifier = Modifier.statusBarsPadding()
                    )
                    if (!showAppTopBar) {
                        if (exnessMode.isConnected) {
                            Spacer(modifier = Modifier.statusBarsPadding())
                        }
                    } else {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = topBarBg,
                                titleContentColor = palette.textPrimary
                            ),
                            navigationIcon = {
                                if (showBackOnTopBar) {
                                    Surface(
                                        onClick = { navController.popBackStack() },
                                        shape = CircleShape,
                                        color = if (palette.isDark) palette.cardSurface else Color.Transparent,
                                        border = if (palette.isDark) BorderStroke(1.dp, Color(0x40424754)) else null,
                                        modifier = Modifier
                                            .padding(start = 12.dp, end = 4.dp)
                                            .size(36.dp)
                                            .testTag("subroute_back_button")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Navigate back",
                                                tint = palette.textPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (!showBackOnTopBar) {
                                        SideCandleBrandLogoIcon()
                                    }
                                    Text(
                                        text = topTitle,
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = palette.textPrimary
                                    )
                                }
                            },
                            actions = {
                                run {
                                    val balanceCompact = if (exnessMode.isConnected) {
                                        "$${String.format(Locale.US, "%,.0f", exnessState.accountState.freeMarginDouble)}"
                                    } else {
                                        "--"
                                    }
                                    ModeStatusPill(
                                        exnessMode = exnessMode,
                                        onClick = { navController.navigate(SideCandleRoutes.SETTINGS) }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    if (exnessMode.isConnected) {
                                        com.sidecandle.app.ui.tradeflow.AnimatedRollingNumber(
                                            value = balanceCompact,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = com.example.ui.theme.SourceCodeProFontFamily,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            color = palette.textPrimary,
                                            modifier = Modifier.padding(end = 6.dp)
                                        )
                                    } else {
                                        Text(
                                            text = balanceCompact,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontFamily = com.example.ui.theme.SourceCodeProFontFamily
                                            ),
                                            color = palette.textSecondary,
                                            modifier = Modifier.padding(end = 6.dp)
                                        )
                                    }
                                }
                                val refreshRotation = remember { Animatable(0f) }
                                Surface(
                                    onClick = {
                                        scope.launch {
                                            refreshRotation.snapTo(0f)
                                            refreshRotation.animateTo(
                                                targetValue = 360f,
                                                animationSpec = tween(520, easing = MotionTokens.EaseOutCurve)
                                            )
                                        }
                                        viewModel.refreshEnvironment()
                                        viewModel.forceReconnectMarketFeed()
                                        scope.launch {
                                            exnessTradingRepository.refreshAll()
                                        }
                                    },
                                    shape = CircleShape,
                                    color = if (palette.isDark) palette.cardSurface else Color.Transparent,
                                    border = if (palette.isDark) BorderStroke(1.dp, Color(0x40424754)) else null,
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(36.dp)
                                        .testTag("refresh_environment_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = stringResource(R.string.action_refresh_status),
                                            tint = palette.textSecondary,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .graphicsLayer { rotationZ = refreshRotation.value }
                                        )
                                    }
                                }
                            }
                        )
                        if (!palette.isDark || !exnessMode.isConnected) {
                            HorizontalDivider(
                                color = if (exnessMode.isConnected) palette.hairline else palette.coral.copy(alpha = 0.65f),
                                thickness = if (exnessMode.isConnected) 1.dp else 1.5.dp
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (useNavRail && !isSubRoute) {
                        NavigationRail(
                            modifier = Modifier
                                .fillMaxHeight()
                                .navigationBarsPadding(),
                            containerColor = palette.navBarSurface
                        ) {
                            val openPositionsCount = state.openBrokerPositions.size
                            SIDE_CANDLE_BOTTOM_TABS.forEach { tab ->
                                val selected = currentRoute == tab.route
                                val badgeCount = if (tab.route == SideCandleRoutes.LIVE_POSITIONS) openPositionsCount else 0
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(tab.route) },
                                    modifier = Modifier.testTag(tab.testTag),
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = navAccent,
                                        selectedTextColor = navAccent,
                                        indicatorColor = if (palette.isDark) MaterialTheme.colorScheme.surfaceContainer else palette.royalBlueSoft,
                                        unselectedIconColor = palette.textMuted,
                                        unselectedTextColor = palette.textMuted
                                    ),
                                    icon = {
                                        Box(contentAlignment = Alignment.TopEnd) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                            if (badgeCount > 0) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = navAccent,
                                                    modifier = Modifier.padding(start = 14.dp)
                                                ) {
                                                    Text(
                                                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    label = { Text(stringResource(tab.labelRes)) }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (!showFloatingPill) Modifier.navigationBarsPadding() else Modifier),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val tabOrder = remember { SIDE_CANDLE_BOTTOM_TABS.map { it.route } }
                        val slideOffsetPx = with(LocalDensity.current) { 10.dp.roundToPx() }
                        NavHost(
                            navController = navController,
                            startDestination = SideCandleRoutes.HOME_DASHBOARD,
                            enterTransition = {
                                val fromIdx = tabOrder.indexOf(initialState.destination.route)
                                val toIdx = tabOrder.indexOf(targetState.destination.route)
                                if (fromIdx >= 0 && toIdx >= 0) {
                                    val dir = if (toIdx >= fromIdx) 1 else -1
                                    fadeIn(tween(220, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { dir * slideOffsetPx }
                                } else {
                                    fadeIn(tween(240, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(260, easing = MotionTokens.EaseOutCurve)) { it / 7 }
                                }
                            },
                            exitTransition = {
                                val fromIdx = tabOrder.indexOf(initialState.destination.route)
                                val toIdx = tabOrder.indexOf(targetState.destination.route)
                                if (fromIdx >= 0 && toIdx >= 0) {
                                    val dir = if (toIdx >= fromIdx) -1 else 1
                                    fadeOut(tween(180, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(200, easing = MotionTokens.EaseOutCurve)) { dir * slideOffsetPx }
                                } else {
                                    fadeOut(tween(180, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { -it / 12 }
                                }
                            },
                            popEnterTransition = {
                                val fromIdx = tabOrder.indexOf(initialState.destination.route)
                                val toIdx = tabOrder.indexOf(targetState.destination.route)
                                if (fromIdx >= 0 && toIdx >= 0) {
                                    val dir = if (toIdx >= fromIdx) 1 else -1
                                    fadeIn(tween(220, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { dir * slideOffsetPx }
                                } else {
                                    fadeIn(tween(220, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(240, easing = MotionTokens.EaseOutCurve)) { -it / 12 }
                                }
                            },
                            popExitTransition = {
                                val fromIdx = tabOrder.indexOf(initialState.destination.route)
                                val toIdx = tabOrder.indexOf(targetState.destination.route)
                                if (fromIdx >= 0 && toIdx >= 0) {
                                    val dir = if (toIdx >= fromIdx) -1 else 1
                                    fadeOut(tween(180, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(200, easing = MotionTokens.EaseOutCurve)) { dir * slideOffsetPx }
                                } else {
                                    fadeOut(tween(180, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(240, easing = MotionTokens.EaseOutCurve)) { it / 7 }
                                }
                            }
                        ) {
                            // Tab 1 Root: 01 | Chart & Home Overview Dashboard
                            composable(SideCandleRoutes.HOME_DASHBOARD) {
                                HomeDashboardScreen(
                                    state = state,
                                    userDisplayName = currentUser.displayName,
                                    userEmail = currentUser.email,
                                    isLiveMode = isLiveTradingMode,
                                    onOpenSettings = { navController.navigate(SideCandleRoutes.SETTINGS) },
                                    onOpenLiveChart = { navigateTopLevel(SideCandleRoutes.CHART_WORKSTATION) },
                                    onOpenTrade = { navigateTopLevel(SideCandleRoutes.MANUAL_TRADE) },
                                    onOpenBots = { navigateTopLevel(SideCandleRoutes.AUTO_TRADE) },
                                    onOpenHedgeBot = { navController.navigate(SideCandleRoutes.HEDGE_BOT) },
                                    onOpenOpenTrades = { navigateTopLevel(SideCandleRoutes.LIVE_POSITIONS) },
                                    onOpenAlerts = { navController.navigate(SideCandleRoutes.HISTORY) },
                                    exnessTradingRepository = exnessTradingRepository
                                )
                            }

                            // 06 | Live Chart Workstation (Preserved all fixes + 60fps animations)
                            composable(SideCandleRoutes.CHART_WORKSTATION) {
                                ChartWorkstationScreen(
                                    state = state,
                                    onSelectSymbol = viewModel::selectChartSymbol,
                                    onSelectTimeframe = viewModel::selectChartTimeframe,
                                    onSelectChartStyle = viewModel::selectChartStyle,
                                    onToggleFavorite = ::handleToggleFavorite,
                                    onUpdateChartPrefs = viewModel::updateChartWorkspacePrefs,
                                    onAddDrawing = viewModel::addChartDrawing,
                                    onDeleteDrawing = viewModel::deleteChartDrawing,
                                    onClearDrawingsForSymbol = viewModel::clearChartDrawingsForActiveSymbol,
                                    onForceReconnect = viewModel::forceReconnectMarketFeed,
                                    onStartChartMonitoring = viewModel::startChartMonitoring,
                                    onPauseChartMonitoring = viewModel::pauseChartMonitoring,
                                    onResumeChartMonitoring = viewModel::resumeChartMonitoring,
                                    onStopChartMonitoring = viewModel::stopChartMonitoring,
                                    onToggleAutoTrading = { enabled ->
                                        if (enabled && isLiveTradingMode) {
                                            requestLiveGuardedAction(
                                                title = "Enable LIVE Auto-Trading?",
                                                message = "Real funds will be used for automated trades on your active chart. Confirm with biometrics or device PIN."
                                            ) {
                                                viewModel.toggleAutoTrading(true)
                                            }
                                        } else {
                                            viewModel.toggleAutoTrading(enabled)
                                        }
                                    },
                                    onSetAccountMode = { mode, confirmed ->
                                        if (mode == AccountMode.REAL && !isLiveTradingMode) {
                                            requestLiveGuardedAction(
                                                title = "Switch to LIVE Trading?",
                                                message = "Real funds will be used for manual and automated trades. Confirm with your fingerprint, Face ID, or device PIN."
                                            ) {
                                                viewModel.setAccountMode(AccountMode.REAL, true)
                                            }
                                        } else {
                                            viewModel.setAccountMode(mode, confirmed)
                                        }
                                    },
                                    onSetEvaluateOnTick = viewModel::setEvaluateOnTick,
                                    onEmergencyStop = viewModel::triggerEmergencyStopWithPrompt,
                                    onResetEmergencyStop = viewModel::resetEmergencyStopLock,
                                    onCloseAllPositions = viewModel::closeAllBrokerPositions,
                                    onOpenBrokerAccount = {
                                        navController.navigate(SideCandleRoutes.BROKER_ACCOUNT)
                                    },
                                    onOpenConnectionHealth = {
                                        navController.navigate(SideCandleRoutes.CONNECTION_HEALTH)
                                    },
                                    onOpenManualTrade = {
                                        navigateTopLevel(SideCandleRoutes.MANUAL_TRADE)
                                    },
                                    onOpenAutoTrade = {
                                        navigateTopLevel(SideCandleRoutes.AUTO_TRADE)
                                    },
                                    onModifyPositionSlTp = viewModel::modifyBrokerPositionSlTp,
                                    onClosePosition = viewModel::closeBrokerPosition
                                )
                            }

                            // Tab 2: Manual Trading Terminal (Unified Exness API)
                            composable(SideCandleRoutes.MANUAL_TRADE) {
                                ManualTradeScreen(
                                    state = state,
                                    getLiveQuote = viewModel::getLiveQuoteForSymbol,
                                    estimateOrder = viewModel::estimateManualOrder,
                                    onSelectChartSymbol = viewModel::selectChartSymbol,
                                    onRefreshBroker = {
                                        viewModel.refreshBrokerAccount()
                                        scope.launch { exnessTradingRepository.refreshAll() }
                                    },
                                    onOpenAccountDashboard = {
                                        navController.navigate(SideCandleRoutes.SETTINGS)
                                    },
                                    onSubmitManualOrder = viewModel::submitManualOrder,
                                    onSubmitHedgeProtectedOrder = { sym, dir, lot, sl, tp ->
                                        viewModel.placeHedgeBotManualLeg1(sym, dir, lot, sl, tp)
                                    },
                                    onModifyPositionSlTp = viewModel::modifyBrokerPositionSlTp,
                                    onPartialClosePosition = viewModel::partialCloseBrokerPosition,
                                    onClosePosition = viewModel::closeBrokerPosition,
                                    onCloseAllPositions = viewModel::closeAllBrokerPositions,
                                    onCancelPendingOrder = viewModel::cancelPendingBrokerOrder,
                                    onDismissOrderFeedback = viewModel::dismissOrderFeedback,
                                    onToggleFavorite = ::handleToggleFavorite,
                                    exnessReady = exnessMode.isConnected,
                                    exnessModeBadge = exnessMode.badgeLabel,
                                    liveMarksFlow = viewModel.liveMarksFlow,
                                    liveEquityFlow = viewModel.liveEquityFlow,
                                    pendingClosingIdsFlow = viewModel.pendingClosingIdsFlow,
                                    pendingOrderSideFlow = viewModel.pendingOrderSideFlow,
                                    isQuoteStreamingFlow = viewModel.isQuoteStreamingFlow,
                                    exnessLiveQuotesFlow = viewModel.exnessLiveQuotesFlow,
                                    liveChartQuotesFlow = viewModel.liveChartQuotesFlow
                                )
                            }

                            // Tab 3: Automatic Trading & MT5 Bot Code Runner
                            composable(SideCandleRoutes.AUTO_TRADE) {
                                AutoTradeScreen(
                                    state = state,
                                    onToggleAutoTrading = { enabled ->
                                        if (enabled && isLiveTradingMode) {
                                            requestLiveGuardedAction(
                                                title = "Enable LIVE Auto-Trading?",
                                                message = "Real funds will be used for automated trades. Confirm with your fingerprint, Face ID, or device PIN."
                                            ) {
                                                viewModel.toggleAutoTrading(true)
                                            }
                                        } else {
                                            viewModel.toggleAutoTrading(enabled)
                                        }
                                    },
                                    onStartMonitoring = viewModel::startChartMonitoring,
                                    onPauseMonitoring = viewModel::pauseChartMonitoring,
                                    onResumeMonitoring = viewModel::resumeChartMonitoring,
                                    onStopMonitoring = viewModel::stopChartMonitoring,
                                    onTriggerEmergencyStop = viewModel::triggerEmergencyStopWithPrompt,
                                    onResetEmergencyStop = viewModel::resetEmergencyStopLock,
                                    onSelectChartSymbol = viewModel::selectChartSymbol,
                                    onSelectChartTimeframe = viewModel::selectChartTimeframe,
                                    onSaveAutoTradingConfig = viewModel::saveAutoTradingConfig,
                                    onRefreshBroker = viewModel::refreshBrokerAccount,
                                    onOpenBrokerAccount = {
                                        navController.navigate(SideCandleRoutes.BROKER_ACCOUNT)
                                    },
                                    onOpenStrategies = {
                                        preferredStrategiesSegment = StrategiesHubSegment.MY_CODE
                                        navController.navigate(SideCandleRoutes.STRATEGIES)
                                    },
                                    onApproveSignal = viewModel::approveAndExecuteSignal,
                                    onDismissSignal = viewModel::dismissBrokerSignal,
                                    onCreateNewBot = {
                                        navController.navigate(SideCandleRoutes.customStrategyEditor(0L))
                                    },
                                    onOpenBotTemplates = {
                                        preferredStrategiesSegment = StrategiesHubSegment.TEMPLATES
                                        navController.navigate(SideCandleRoutes.STRATEGIES)
                                    },
                                    onEditBot = { id ->
                                        navController.navigate(SideCandleRoutes.customStrategyEditor(id))
                                    },
                                    onOpenBotMonitor = { id ->
                                        navController.navigate(SideCandleRoutes.customStrategyMonitor(id))
                                    },
                                    onStartBot = viewModel::startBot,
                                    onPauseBot = viewModel::pauseBot,
                                    onStopBot = viewModel::stopBot,
                                    onEmergencyStopAllBots = viewModel::emergencyStopAllBots,
                                    onOpenAutoBotResult = {
                                        navController.navigate(SideCandleRoutes.AUTO_BOT_RESULT)
                                    },
                                    onOpenAutoBotRun = {
                                        navController.navigate(SideCandleRoutes.AUTO_BOT_RUN)
                                    },
                                    onOpenEmaTrendlineBot = {
                                        navController.navigate(SideCandleRoutes.EMA_TRENDLINE_BOT)
                                    },
                                    onOpenHedgeBot = {
                                        navController.navigate(SideCandleRoutes.HEDGE_BOT)
                                    },
                                    onToggleNewsFilter = viewModel::setNewsFilterEnabled,
                                    onChangeNewsFilterBufferMinutes = viewModel::setNewsFilterBufferMinutes
                                )
                            }

                            // Sub-Route: Bots & Strategies Studio
                            composable(SideCandleRoutes.STRATEGIES) {
                                StrategiesScreen(
                                    strategies = state.strategies,
                                    customStrategies = state.customStrategies,
                                    initialSegment = preferredStrategiesSegment,
                                    onSaveStrategy = viewModel::saveStrategy,
                                    onDuplicateStrategy = viewModel::duplicateStrategy,
                                    onToggleStrategyEnabled = viewModel::toggleStrategyEnabled,
                                    onDeleteStrategy = viewModel::deleteStrategy,
                                    onCreateCustomStrategy = {
                                        navController.navigate(SideCandleRoutes.customStrategyEditor(0L))
                                    },
                                    onEditCustomStrategy = { id ->
                                        navController.navigate(SideCandleRoutes.customStrategyEditor(id))
                                    },
                                    onOpenCustomStrategyMonitor = { id ->
                                        navController.navigate(SideCandleRoutes.customStrategyMonitor(id))
                                    },
                                    onDuplicateCustomStrategy = { target ->
                                        viewModel.duplicateCustomStrategy(target) { dup, snap ->
                                            cloudViewModel.syncBot(dup)
                                            cloudViewModel.syncBotVersionSnapshot(snap)
                                        }
                                    },
                                    onToggleCustomStrategyEnabled = viewModel::toggleCustomStrategyEnabled,
                                    onDeleteCustomStrategy = { target ->
                                        viewModel.deleteCustomStrategy(target) { deletedId ->
                                            cloudViewModel.deleteCloudBot(deletedId)
                                        }
                                    },
                                    onUseCustomTemplate = { template ->
                                        viewModel.cloneTemplateToMyStrategies(
                                            template = template,
                                            onCloned = { newId ->
                                                navController.navigate(SideCandleRoutes.customStrategyEditor(newId))
                                            },
                                            onSynced = { persisted, snap ->
                                                cloudViewModel.syncBot(persisted)
                                                cloudViewModel.syncBotVersionSnapshot(snap)
                                            }
                                        )
                                    },
                                    onImportCustomStrategyText = { raw, fileName ->
                                        viewModel.importCustomStrategyText(
                                            rawText = raw,
                                            fileName = fileName,
                                            onImported = { importedId ->
                                                navController.navigate(SideCandleRoutes.customStrategyEditor(importedId))
                                            },
                                            onSynced = { persisted, snap ->
                                                cloudViewModel.syncBot(persisted)
                                                cloudViewModel.syncBotVersionSnapshot(snap)
                                            }
                                        )
                                    },
                                    onRenameCustomStrategy = { target, newName ->
                                        viewModel.renameCustomStrategy(target, newName) { updated ->
                                            cloudViewModel.syncBot(updated)
                                        }
                                    },
                                    onStartBot = viewModel::startBot,
                                    onPauseBot = viewModel::pauseBot,
                                    onStopBot = viewModel::stopBot,
                                    onOpenEmaTrendlineBot = {
                                        navController.navigate(SideCandleRoutes.EMA_TRENDLINE_BOT)
                                    }
                                )
                            }

                            // Tab 3: Trading Positions (Open Positions, Pending Orders & Live P/L)
                            composable(SideCandleRoutes.LIVE_POSITIONS) {
                                LivePositionsScreen(
                                    state = state,
                                    onRefreshPositions = viewModel::refreshBrokerAccount,
                                    onModifySlTp = viewModel::modifyBrokerPositionSlTp,
                                    onClosePosition = viewModel::closeBrokerPosition,
                                    onCloseAllPositions = viewModel::closeAllBrokerPositions,
                                    onCancelPendingOrder = viewModel::cancelPendingBrokerOrder,
                                    onOpenManualTrade = {
                                        navigateTopLevel(SideCandleRoutes.MANUAL_TRADE)
                                    },
                                    onPartialClosePosition = viewModel::partialCloseBrokerPosition,
                                    onMoveToBreakeven = viewModel::movePositionToBreakeven,
                                    onCloseProfitablePositions = { viewModel.closePositionsByFilter(profitableOnly = true) },
                                    onCloseLosingPositions = { viewModel.closePositionsByFilter(profitableOnly = false) },
                                    onOpenChartForSymbol = { symbol ->
                                        if (symbol.isNotBlank()) {
                                            viewModel.selectChartSymbol(symbol)
                                        }
                                        navigateTopLevel(SideCandleRoutes.CHART_WORKSTATION)
                                    },
                                    onCloseHedgeBasketPair = viewModel::closeHedgeBasketPair,
                                    onEditHedgeRules = {
                                        navController.navigate(SideCandleRoutes.HEDGE_BOT)
                                    },
                                    liveMarksFlow = viewModel.liveMarksFlow,
                                    liveEquityFlow = viewModel.liveEquityFlow,
                                    pendingClosingIdsFlow = viewModel.pendingClosingIdsFlow
                                )
                            }

                            // Tab 4: Signals, Trade History & Smart Alerts
                            composable(SideCandleRoutes.HISTORY) {
                                HistoryScreen(
                                    trades = state.trades,
                                    brokerSignals = state.brokerSignals,
                                    openBrokerPositions = state.openBrokerPositions,
                                    closedBrokerPositions = state.closedBrokerPositions,
                                    alerts = state.alerts,
                                    todayAlertsCount = state.todayAlertsCount,
                                    todayBuyAlertsCount = state.todayBuyAlertsCount,
                                    todaySellAlertsCount = state.todaySellAlertsCount,
                                    pendingDetailAlertId = state.pendingDetailAlertId,
                                    onConsumePendingDetailAlertId = viewModel::consumePendingDetailAlertId,
                                    onExportCsv = {
                                        val csv = viewModel.buildTradeHistoryCsv()
                                        shareText(
                                            context = context,
                                            subject = "Side Candle Trade History CSV",
                                            body = csv,
                                            mimeType = "text/csv",
                                            chooserTitle = "Export Trade History CSV"
                                        )
                                    },
                                    onOpenAlertSettings = {
                                        navController.navigate(SideCandleRoutes.ALERT_SETTINGS)
                                    },
                                    onAcknowledgeAlert = viewModel::acknowledgeAlert,
                                    onDismissAlert = viewModel::dismissAlert,
                                    onDeleteAlert = viewModel::deleteAlert,
                                    onClearAllAlerts = viewModel::clearAllAlerts,
                                    onOpenChartForSymbol = { symbol ->
                                        if (symbol.isNotBlank() && symbol != "--") {
                                            viewModel.selectChartSymbol(symbol)
                                        }
                                        navigateTopLevel(SideCandleRoutes.CHART_WORKSTATION)
                                    },
                                    onApproveSignal = viewModel::approveAndExecuteSignal,
                                    onDismissSignal = viewModel::dismissBrokerSignal,
                                    onOpenLivePositions = {
                                        navigateTopLevel(SideCandleRoutes.LIVE_POSITIONS)
                                    },
                                    onClosePosition = viewModel::closeBrokerPosition,
                                    journalByTradeKey = cloudState.journalByTradeKey,
                                    cloudTradeBackups = cloudState.cloudTradeBackups,
                                    isCloudSyncing = cloudState.isSyncing,
                                    onSaveJournalEntry = { tradeKey, symbol, direction, setupTags, disciplineTags, rating, notes ->
                                        cloudViewModel.saveJournalEntry(
                                            rawTradeKey = tradeKey,
                                            symbol = symbol,
                                            direction = direction,
                                            setupTags = setupTags,
                                            disciplineTags = disciplineTags,
                                            rating = rating,
                                            notes = notes
                                        ) { _, message ->
                                            scope.launch { snackbarHostState.showSnackbar(message) }
                                        }
                                    },
                                    onDeleteJournalEntry = { tradeKey ->
                                        cloudViewModel.deleteJournalEntry(tradeKey) { _, message ->
                                            scope.launch { snackbarHostState.showSnackbar(message) }
                                        }
                                    },
                                    onSyncCloudNow = {
                                        val favs = state.marketInstruments.filter { it.isFavorite }.map { it.symbol }
                                        cloudViewModel.syncAllNow(
                                            closedPositions = state.closedBrokerPositions,
                                            favoriteSymbols = favs
                                        ) { _, message ->
                                            scope.launch { snackbarHostState.showSnackbar(message) }
                                        }
                                    },
                                    currentEquityUsd = state.brokerAccount.equity,
                                    tradeSnapshotsByKey = state.tradeSnapshotsByKey,
                                    onJumpToAutoBots = {
                                        navigateTopLevel(SideCandleRoutes.AUTO_TRADE)
                                    },
                                    closedHedgeBaskets = state.closedHedgeBaskets
                                )
                            }

                            // Tab 5: Settings
                            composable(SideCandleRoutes.SETTINGS) {
                                SettingsScreen(
                                    state = state,
                                    onSaveRiskSettings = viewModel::saveRiskSettings,
                                    onOpenAppInfo = {
                                        if (!DeviceDiagnostics.openAppInfoSettings(context)) {
                                            scope.launch { snackbarHostState.showSnackbar("Could not open App Info.") }
                                        }
                                    },
                                    onOpenConnectionHealth = {
                                        navController.navigate(SideCandleRoutes.CONNECTION_HEALTH)
                                    },
                                    onOpenBatteryGuide = {
                                        navController.navigate(SideCandleRoutes.BATTERY_GUIDE)
                                    },
                                    onOpenAlertSettings = {
                                        navController.navigate(SideCandleRoutes.ALERT_SETTINGS)
                                    },
                                    onToggleVoiceAlerts = viewModel::toggleVoiceAlerts,
                                    onOpenBrokerAccount = {
                                        navController.navigate(SideCandleRoutes.BROKER_ACCOUNT)
                                    },
                                    onOpenExnessBroker = {
                                        navController.navigate(SideCandleRoutes.SETTINGS)
                                    },
                                    onOpenAutoTradingSettings = {
                                        navigateTopLevel(SideCandleRoutes.AUTO_TRADE)
                                    },
                                    onOpenLivePositions = {
                                        navigateTopLevel(SideCandleRoutes.LIVE_POSITIONS)
                                    },
                                    onOpenStrategies = {
                                        navController.navigate(SideCandleRoutes.STRATEGIES)
                                    },
                                    userDisplayName = currentUser.displayName,
                                    userEmail = currentUser.email,
                                    syncedTradesCount = cloudState.cloudTradeBackups.size,
                                    syncedJournalsCount = cloudState.journalByTradeKey.size,
                                    isCloudSyncing = cloudState.isSyncing,
                                    cloudSyncError = cloudState.errorMessage,
                                    onSyncCloudNow = {
                                        val favs = state.marketInstruments.filter { it.isFavorite }.map { it.symbol }
                                        cloudViewModel.syncAllNow(
                                            closedPositions = state.closedBrokerPositions,
                                            favoriteSymbols = favs
                                        ) { _, message ->
                                            scope.launch { snackbarHostState.showSnackbar(message) }
                                        }
                                    },
                                    onSignOut = {
                                        scope.launch {
                                            onSignOut()
                                        }
                                    },
                                    onToggleBiometricAppLock = { enabled ->
                                        viewModel.updateSecurityPreferences(
                                            state.securityPreferences.copy(biometricAppLockEnabled = enabled)
                                        )
                                    },
                                    useDarkTheme = state.useDarkTheme,
                                    onToggleDarkTheme = viewModel::setUseDarkTheme,
                                    newsFilterEnabled = state.newsFilterEnabled,
                                    newsFilterBufferMinutes = state.newsFilterBufferMinutes,
                                    onToggleNewsFilter = viewModel::setNewsFilterEnabled,
                                    onChangeNewsFilterBufferMinutes = viewModel::setNewsFilterBufferMinutes,
                                    exnessTradingRepository = exnessTradingRepository
                                )
                            }

                            // Sub-Route: Exness Account Summary (Read-Only)
                            composable(SideCandleRoutes.BROKER_ACCOUNT) {
                                BrokerAccountDashboardScreen(
                                    state = state,
                                    onRefreshAccount = {
                                        viewModel.refreshBrokerAccount()
                                        scope.launch { exnessTradingRepository.refreshAll() }
                                    },
                                    onOpenManualTrade = {
                                        navigateTopLevel(SideCandleRoutes.MANUAL_TRADE)
                                    },
                                    onOpenAutoTrade = {
                                        navigateTopLevel(SideCandleRoutes.AUTO_TRADE)
                                    },
                                    onOpenLivePositions = {
                                        navigateTopLevel(SideCandleRoutes.LIVE_POSITIONS)
                                    },
                                    onOpenExnessSettings = {
                                        navController.navigate(SideCandleRoutes.SETTINGS)
                                    }
                                )
                            }

                            composable(SideCandleRoutes.CONNECTION_HEALTH) {
                                ConnectionHealthScreen(
                                    state = state,
                                    onForceReconnect = viewModel::forceReconnectMarketFeed,
                                    onClearLogs = viewModel::clearDiagnosticLogs
                                )
                            }

                            composable(SideCandleRoutes.BATTERY_GUIDE) {
                                BatteryOemGuideScreen(
                                    state = state,
                                    onOpenBatterySettings = {
                                        if (!DeviceDiagnostics.openBatteryOptimizationSettings(context)) {
                                            scope.launch { snackbarHostState.showSnackbar("Could not open Battery settings.") }
                                        }
                                    },
                                    onOpenAppInfo = {
                                        if (!DeviceDiagnostics.openAppInfoSettings(context)) {
                                            scope.launch { snackbarHostState.showSnackbar("Could not open App Info.") }
                                        }
                                    },
                                    onOpenNotificationSettings = {
                                        if (!DeviceDiagnostics.openAppNotificationSettings(context)) {
                                            scope.launch { snackbarHostState.showSnackbar("Could not open Notification settings.") }
                                        }
                                    }
                                )
                            }

                            composable(SideCandleRoutes.ALERT_SETTINGS) {
                                AlertSettingsScreen(
                                    state = state,
                                    onUpdateAlertPreferences = viewModel::updateAlertPreferences,
                                    onPlayAudioCheck = viewModel::playAlertAudioCheck,
                                    onStopAudio = viewModel::stopActiveAlertFeedback,
                                    onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() },
                                    onOpenFullScreenIntentSettings = {
                                        if (!DeviceDiagnostics.openFullScreenIntentSettings(context)) {
                                            scope.launch { snackbarHostState.showSnackbar("Could not open Full-Screen Alert settings.") }
                                        }
                                    },
                                    onOpenBatterySettings = {
                                        if (!DeviceDiagnostics.openBatteryOptimizationSettings(context)) {
                                            scope.launch { snackbarHostState.showSnackbar("Could not open Battery Optimization settings.") }
                                        }
                                    },
                                    onSaveWebhookPreferences = viewModel::updateWebhookPreferences,
                                    onSendTestWebhook = viewModel::sendTestWebhookAlert
                                )
                            }

                            composable(SideCandleRoutes.AUTO_TRADING_SETTINGS) {
                                AutoTradingSettingsScreen(
                                    state = state,
                                    onSaveConfig = viewModel::saveAutoTradingConfig,
                                    onTriggerEmergencyStop = viewModel::triggerEmergencyStopWithPrompt,
                                    onResetEmergencyStop = viewModel::resetEmergencyStopLock,
                                    onOpenBrokerAccount = {
                                        navController.navigate(SideCandleRoutes.BROKER_ACCOUNT)
                                    }
                                )
                            }

                            composable(SideCandleRoutes.AUTO_BOT_RESULT) {
                                val appContainer = remember(context) {
                                    (context.applicationContext as SideCandleApplication).container
                                }
                                val liveBotRepo = remember(appContainer, cloudViewModel) {
                                    LiveBotRepository(
                                        repository = appContainer.repository,
                                        quoteLookup = { sym -> appContainer.autoTradingOrchestrator.getLiveQuoteForSymbol(sym) },
                                        onStartBot = viewModel::startBot,
                                        onStopBot = viewModel::stopBot,
                                        scope = appContainer.appScope,
                                        onBotUpdated = { updatedBot -> cloudViewModel.syncBot(updatedBot) },
                                        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                                    )
                                }
                                LaunchedEffect(state.brokerAccount.lastSyncedEpochMs, state.marketSnapshot.latestQuote?.timestampEpochMs) {
                                    liveBotRepo.notifyPricesUpdated()
                                }
                                val botResultVm: AutoBotResultViewModel = viewModel(
                                    key = "auto_bot_result_${currentUser.uid}",
                                    factory = viewModelFactory {
                                        initializer {
                                            AutoBotResultViewModel(liveRepository = liveBotRepo)
                                        }
                                    }
                                )
                                AutoBotResultScreen(
                                    viewModel = botResultVm,
                                    totalAccountEquityUsd = state.brokerAccount.equity,
                                    accountBalanceUsd = state.brokerAccount.balance
                                )
                            }

                            composable(
                                route = SideCandleRoutes.AUTO_BOT_RUN,
                                enterTransition = {
                                    fadeIn(tween(250, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(250, easing = MotionTokens.EaseOutCurve)) { it / 5 }
                                },
                                exitTransition = {
                                    fadeOut(tween(180, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { -it / 8 }
                                },
                                popEnterTransition = {
                                    fadeIn(tween(220, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { -it / 8 }
                                },
                                popExitTransition = {
                                    fadeOut(tween(200, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(250, easing = MotionTokens.EaseOutCurve)) { it / 5 }
                                }
                            ) {
                                AutoBotRunScreen(
                                    state = state,
                                    onTurnBotOn = { item ->
                                        if (isLiveTradingMode) {
                                            requestLiveGuardedAction(
                                                title = "Start ${item.name} in LIVE Mode?",
                                                message = "Real funds will be used for automated trades by ${item.name}. Confirm with your fingerprint, Face ID, or device PIN."
                                            ) {
                                                viewModel.autoBotTurnOn(item)
                                            }
                                        } else {
                                            viewModel.autoBotTurnOn(item)
                                        }
                                    },
                                    onTurnBotOff = viewModel::autoBotTurnOff,
                                    onPauseBot = viewModel::autoBotPause,
                                    onPauseAllRunning = viewModel::autoBotPauseAllRunning,
                                    onResumeBotNow = { item ->
                                        if (isLiveTradingMode) {
                                            requestLiveGuardedAction(
                                                title = "Resume ${item.name} in LIVE Mode?",
                                                message = "Real funds will be used for automated trades by ${item.name}. Confirm with your fingerprint, Face ID, or device PIN."
                                            ) {
                                                viewModel.autoBotResumeNow(item)
                                            }
                                        } else {
                                            viewModel.autoBotResumeNow(item)
                                        }
                                    },
                                    onTurnAllOff = viewModel::autoBotTurnAllOff,
                                    onOpenPositions = {
                                        navigateTopLevel(SideCandleRoutes.LIVE_POSITIONS)
                                    },
                                    onOpenHedgeBot = {
                                        navController.navigate(SideCandleRoutes.HEDGE_BOT)
                                    }
                                )
                            }

                            composable(
                                route = SideCandleRoutes.HEDGE_BOT,
                                enterTransition = {
                                    fadeIn(tween(250, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(250, easing = MotionTokens.EaseOutCurve)) { it / 5 }
                                },
                                exitTransition = {
                                    fadeOut(tween(180, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { -it / 8 }
                                },
                                popEnterTransition = {
                                    fadeIn(tween(220, easing = MotionTokens.EaseOutCurve)) +
                                        slideInHorizontally(tween(220, easing = MotionTokens.EaseOutCurve)) { -it / 8 }
                                },
                                popExitTransition = {
                                    fadeOut(tween(200, easing = MotionTokens.EaseOutCurve)) +
                                        slideOutHorizontally(tween(250, easing = MotionTokens.EaseOutCurve)) { it / 5 }
                                }
                            ) {
                                val hbQuote = remember(
                                    state.hedgeBotState.config.symbol,
                                    state.marketSnapshot.latestQuote,
                                    state.brokerAccount.lastSyncedEpochMs,
                                    state.hedgeBotState.activeBasket?.spreadPoints
                                ) {
                                    viewModel.getLiveQuoteForSymbol(state.hedgeBotState.config.symbol)
                                }
                                HedgeBotScreen(
                                    state = state,
                                    isLiveMode = isLiveTradingMode,
                                    liveBid = hbQuote?.bid,
                                    liveAsk = hbQuote?.ask,
                                    onBack = { navController.popBackStack() },
                                    onToggleEnabled = viewModel::toggleHedgeBotEnabled,
                                    onPause = viewModel::pauseHedgeBot,
                                    onResumeNow = viewModel::resumeHedgeBotNow,
                                    onPreviewEdit = viewModel::previewHedgeBotEdit,
                                    onCommitEdit = viewModel::commitHedgeBotEdit,
                                    onUndoLastEdit = viewModel::undoHedgeBotEdit,
                                    onConsumeSettingToast = viewModel::consumeHedgeBotToast,
                                    onSavePreset = viewModel::saveHedgeBotPreset,
                                    onLoadPreset = viewModel::loadHedgeBotPreset,
                                    onResetDefaults = viewModel::resetHedgeBotDefaults,
                                    onPlaceManualLeg1 = viewModel::placeHedgeBotManualLeg1,
                                    onAttachPosition = viewModel::attachPositionToHedgeBot,
                                    onEmergencyCloseBasket = viewModel::emergencyCloseHedgeBasket,
                                    onRequestLiveBiometric = { title, msg, onAuthorized ->
                                        requestLiveGuardedAction(title = title, message = msg, onAuthorized = onAuthorized)
                                    }
                                )
                            }

                            composable(SideCandleRoutes.EMA_TRENDLINE_BOT) {
                                EmaTrendlineBotScreen(
                                    state = state.emaTrendlineState,
                                    availableDatasets = state.datasetSummaries,
                                    activeChartCandlesCount = state.marketSnapshot.candles.size,
                                    accountEquityUsd = state.brokerAccount.equity,
                                    onStart = viewModel::startEmaTrendlineBot,
                                    onPause = viewModel::pauseEmaTrendlineBot,
                                    onStop = viewModel::stopEmaTrendlineBot,
                                    onEmergencyStop = viewModel::emergencyStopEmaTrendlineBot,
                                    onCloseAllPositions = viewModel::closeAllEmaTrendlinePositions,
                                    onUpdateConfig = viewModel::updateEmaTrendlineConfig,
                                    onResetConfig = viewModel::resetEmaTrendlineConfig,
                                    onConfirmLiveMode = viewModel::confirmEmaTrendlineLiveMode,
                                    onRunBacktest = viewModel::runEmaTrendlineBacktest,
                                    onCancelBacktest = viewModel::cancelEmaTrendlineBacktest,
                                    onClearHistory = viewModel::clearEmaTrendlineHistory,
                                    onOpenOnChart = { symbol ->
                                        viewModel.selectChartSymbol(symbol)
                                        viewModel.selectChartTimeframe(com.sidecandle.app.marketdata.ChartTimeframe.M15)
                                        navigateTopLevel(SideCandleRoutes.CHART_WORKSTATION)
                                    }
                                )
                            }

                            composable(
                                route = SideCandleRoutes.CUSTOM_STRATEGY_EDITOR,
                                arguments = listOf(navArgument("strategyId") { type = NavType.LongType })
                            ) { entry ->
                                val strategyId = entry.arguments?.getLong("strategyId") ?: 0L
                                val existing = state.customStrategies.firstOrNull { it.id == strategyId }
                                val botVersions = remember(state.botVersions, strategyId) {
                                    state.botVersions.filter { it.strategyId == strategyId }
                                }
                                CustomStrategyEditorScreen(
                                    existingStrategy = existing,
                                    versions = botVersions,
                                    onSaveStrategy = { entity, onSaved ->
                                        viewModel.saveCustomStrategy(
                                            strategy = entity,
                                            onSaved = onSaved,
                                            onSynced = { persisted, snap ->
                                                cloudViewModel.syncBot(persisted)
                                                cloudViewModel.syncBotVersionSnapshot(snap)
                                            }
                                        )
                                    },
                                    onRestoreVersion = { version ->
                                        existing?.let { current ->
                                            viewModel.restoreBotVersion(
                                                strategy = current,
                                                version = version,
                                                onSynced = { persisted, snap ->
                                                    cloudViewModel.syncBot(persisted)
                                                    cloudViewModel.syncBotVersionSnapshot(snap)
                                                }
                                            )
                                        }
                                    },
                                    onExportStrategy = { entity ->
                                        val exported = viewModel.buildCustomStrategyExportText(entity)
                                        shareText(
                                            context = context,
                                            subject = "Side Candle Bot: ${entity.name}",
                                            body = exported,
                                            mimeType = "text/plain",
                                            chooserTitle = "Export Bot Code"
                                        )
                                    },
                                    onOpenMonitorAndBacktest = { savedId ->
                                        navController.navigate(SideCandleRoutes.customStrategyMonitor(savedId)) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onShowMessage = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                            }

                            composable(
                                route = SideCandleRoutes.CUSTOM_STRATEGY_MONITOR,
                                arguments = listOf(navArgument("strategyId") { type = NavType.LongType })
                            ) { entry ->
                                val strategyId = entry.arguments?.getLong("strategyId") ?: 0L
                                CustomStrategyMonitorAndBacktestScreen(
                                    strategyId = strategyId,
                                    state = state,
                                    onEditCode = { id ->
                                        navController.navigate(SideCandleRoutes.customStrategyEditor(id))
                                    },
                                    onToggleEnabled = viewModel::toggleCustomStrategyEnabled,
                                    onChangeExecutionMode = viewModel::setCustomStrategyExecutionMode,
                                    onImportOhlcvCsv = viewModel::importHistoricalOhlcvCsv,
                                    onDeleteDataset = viewModel::deleteHistoricalDataset,
                                    onRunBacktest = { strat, datasetLabel ->
                                        viewModel.runCustomStrategyBacktest(strat, datasetLabel) { result ->
                                            cloudViewModel.recordBotRunSummary(
                                                localStrategyId = strat.id,
                                                botName = strat.name,
                                                mode = "BACKTEST",
                                                symbol = result.symbol,
                                                timeframe = result.timeframe,
                                                status = if (result.errorMessage == null) "COMPLETED" else "ERROR",
                                                totalTrades = result.totalTrades,
                                                netPnlUsd = result.netProfitLoss,
                                                winRatePercent = result.winRatePercent,
                                                maxDrawdownPercent = result.maxDrawdownPercent,
                                                summaryNote = result.errorMessage ?: "Backtested ${result.barsEvaluated} bars (${result.datasetLabel})"
                                            )
                                        }
                                    },
                                    onClearPaperTrades = viewModel::clearPaperTradesForStrategy,
                                    onClearLogs = viewModel::clearCustomStrategyLogs,
                                    onStartBot = viewModel::startBot,
                                    onPauseBot = viewModel::pauseBot,
                                    onStopBot = viewModel::stopBot,
                                    onShowMessage = { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )
                            }
                        }
                    }
                }

                if (showFloatingPill) {
                    FloatingPillBottomBar(
                        tabs = SIDE_CANDLE_BOTTOM_TABS,
                        currentRoute = currentRoute,
                        onSelectTab = { route -> navigateTopLevel(route) },
                        badgeCounts = mapOf(
                            SideCandleRoutes.LIVE_POSITIONS to state.openBrokerPositions.size
                        ),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }


    state.emergencyStopOpenPositionsPromptCount?.let { openCount ->
        EmergencyStopPositionsDialog(
            openPositionsCount = openCount,
            onCloseAllOpenPositions = viewModel::closeAllBrokerPositions,
            onKeepPositionsOpen = viewModel::dismissEmergencyStopPrompt
        )
    }

    pendingLiveGuard?.let { guard ->
        LiveModeConfirmDialog(
            title = guard.title,
            message = guard.message,
            onConfirm = {
                pendingLiveGuard = null
                isAuthenticatingBiometric = true
                BiometricGuardManager.authenticate(
                    context = context,
                    title = guard.title,
                    subtitle = "Confirm identity to enable real-funds execution"
                ) { result ->
                    isAuthenticatingBiometric = false
                    when (result) {
                        BiometricCheckResult.Authenticated -> guard.onAuthorized()
                        BiometricCheckResult.NoCredentialEnrolled -> {
                            guard.onAuthorized()
                            scope.launch {
                                snackbarHostState.showSnackbar("Confirmed without biometrics (no device lock enrolled).")
                            }
                        }
                        is BiometricCheckResult.Cancelled -> {
                            scope.launch {
                                snackbarHostState.showSnackbar("Cancelled — stayed in safe mode.")
                            }
                        }
                        is BiometricCheckResult.Error -> {
                            scope.launch {
                                snackbarHostState.showSnackbar(result.message.ifBlank { "Biometric verification failed." })
                            }
                        }
                    }
                }
            },
            onDismiss = { pendingLiveGuard = null }
        )
    }

    if (isAppLocked) {
        BiometricAppLockOverlay(
            errorMessage = lockErrorMessage,
            onUnlockClick = { triggerAppUnlockPrompt() }
        )
    }
}

private data class PendingLiveGuard(
    val title: String,
    val message: String,
    val onAuthorized: () -> Unit
)

private fun shareText(
    context: Context,
    subject: String,
    body: String,
    mimeType: String,
    chooserTitle: String
) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}
