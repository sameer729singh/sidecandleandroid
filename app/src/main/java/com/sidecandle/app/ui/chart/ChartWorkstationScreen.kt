package com.sidecandle.app.ui.chart

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.DarkTertiary
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.OnBearishCrimson
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.SourceCodeProFontFamily
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.data.prefs.ChartWorkspacePreferences
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.marketdata.ChartDrawingType
import com.sidecandle.app.marketdata.ChartIndicatorEngine
import com.sidecandle.app.marketdata.ChartStyle
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.InAppChartStrategyEngine
import com.sidecandle.app.marketdata.MarketConnectionState
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.LiveWatchlistStrip
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.OdometerText
import com.sidecandle.app.ui.components.RadarPulseDot
import com.sidecandle.app.ui.components.SkeletonShimmerBox
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.shimmerSweep
import com.sidecandle.app.ui.components.tactilePressScale
import com.sidecandle.app.ui.components.tabular
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChartWorkstationScreen(
    state: SideCandleUiState,
    onSelectSymbol: (String) -> Unit,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onSelectChartStyle: (ChartStyle) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onUpdateChartPrefs: ((ChartWorkspacePreferences) -> ChartWorkspacePreferences) -> Unit,
    onAddDrawing: (ChartDrawingType, Double, Double?, String, String) -> Unit,
    onDeleteDrawing: (Long) -> Unit,
    onClearDrawingsForSymbol: () -> Unit,
    onForceReconnect: () -> Unit,
    onStartChartMonitoring: () -> Unit,
    onPauseChartMonitoring: () -> Unit,
    onResumeChartMonitoring: () -> Unit,
    onStopChartMonitoring: () -> Unit,
    onToggleAutoTrading: (Boolean) -> Unit,
    onSetAccountMode: (AccountMode, Boolean) -> Unit,
    onSetEvaluateOnTick: (Boolean) -> Unit,
    onEmergencyStop: () -> Unit,
    onResetEmergencyStop: () -> Unit = {},
    onCloseAllPositions: () -> Unit,
    onOpenBrokerAccount: () -> Unit,
    onOpenConnectionHealth: () -> Unit,
    onOpenManualTrade: () -> Unit = {},
    onOpenAutoTrade: () -> Unit = {},
    onModifyPositionSlTp: (Long, Double?, Double?) -> Unit = { _, _, _ -> },
    onClosePosition: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val market = state.marketSnapshot
    val health = market.feedHealth
    val monitor = state.monitorState
    val prefs = state.chartWorkspacePrefs
    val broker = state.brokerAccount
    val autoCfg = state.autoTradingConfig

    var showWatchlistSheet by remember { mutableStateOf(false) }
    var showIndicatorsSheet by remember { mutableStateOf(false) }
    var showDrawingsSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var isFullScreenChart by rememberSaveable { mutableStateOf(false) }
    var fitContentTrigger by remember { mutableIntStateOf(0) }
    var showRealConfirmDialog by remember { mutableStateOf(false) }
    var chartModifyPosId by remember { mutableStateOf<Long?>(null) }
    var showAdvancedControls by rememberSaveable { mutableStateOf(false) }
    var showIndicatorDetails by rememberSaveable { mutableStateOf(false) }
    var chartViewMode by rememberSaveable { mutableStateOf(ChartViewMode.LIVE) }
    var selectedMacroPage by rememberSaveable { mutableStateOf(ForexUsdChartPage.OVERVIEW) }

    BackHandler(enabled = isFullScreenChart && chartViewMode == ChartViewMode.LIVE) {
        isFullScreenChart = false
    }

    val computedFallbackIndicators = remember(market.candles, prefs.rsiPeriod, monitor.latestEma9, showIndicatorDetails) {
        if (monitor.latestEma9 == null && showIndicatorDetails && market.candles.size >= 2) {
            ChartIndicatorEngine.computeAll(market.candles, rsiPeriod = prefs.rsiPeriod)
        } else null
    }
    val liveEma9 = monitor.latestEma9 ?: computedFallbackIndicators?.ema9?.lastOrNull()?.value
    val liveEma21 = monitor.latestEma21 ?: computedFallbackIndicators?.ema21?.lastOrNull()?.value
    val liveEma50 = monitor.latestEma50 ?: computedFallbackIndicators?.ema50?.lastOrNull()?.value
    val liveEma200 = monitor.latestEma200 ?: computedFallbackIndicators?.ema200?.lastOrNull()?.value
    val liveRsi14 = monitor.latestRsi14 ?: computedFallbackIndicators?.rsi?.lastOrNull()?.value
    val liveTrendLabel = if (monitor.latestEma9 != null) {
        monitor.marketTrendLabel
    } else if (liveEma9 != null) {
        InAppChartStrategyEngine.inferTrend(liveEma9, liveEma21, liveEma50, liveEma200)
    } else {
        monitor.marketTrendLabel
    }
    val enabledBotsCount = remember(state.strategies, state.customStrategies) {
        state.strategies.count { it.isEnabled } + state.customStrategies.count { it.isEnabled }
    }
    val symbolPositions = remember(state.openBrokerPositions, market.symbol) {
        state.openBrokerPositions.filter {
            InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol)
        }
    }

    val activeChartStyle = remember(prefs.chartStyle) { ChartStyle.fromRaw(prefs.chartStyle) }
    val changePct = market.change24hPercent
    val priceDeltaColor = when {
        changePct == null -> MaterialTheme.colorScheme.onSurface
        changePct >= 0.0 -> BullishEmerald
        else -> BearishCrimson
    }
    val connColor = when (health.connectionState) {
        MarketConnectionState.CONNECTED_LIVE,
        MarketConnectionState.POLLING_LIVE -> DarkPrimary
        MarketConnectionState.CONNECTING,
        MarketConnectionState.RECONNECTING -> DarkTertiary
        MarketConnectionState.DISCONNECTED,
        MarketConnectionState.ERROR -> BearishCrimson
    }
    val connBorderColor = when (health.connectionState) {
        MarketConnectionState.CONNECTED_LIVE,
        MarketConnectionState.POLLING_LIVE -> BullishEmerald
        MarketConnectionState.CONNECTING,
        MarketConnectionState.RECONNECTING -> GoldAmber
        MarketConnectionState.DISCONNECTED,
        MarketConnectionState.ERROR -> BearishCrimson
    }
    val monitorBadge = monitor.statusBadgeLabel(health)
    val monitorActive = monitor.isEffectivelyActive(health)

    val emeraldSwitchColors = SwitchDefaults.colors(
        checkedThumbColor = OnBullishEmerald,
        checkedTrackColor = BullishEmerald,
        checkedBorderColor = BullishEmerald,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    if (isFullScreenChart) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.clickable { showWatchlistSheet = true }
                ) {
                    Text(
                        text = "${market.symbol} • ${market.timeframe.label}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = market.currentPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = SourceCodeProFontFamily,
                        color = priceDeltaColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showIndicatorsSheet = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Tune, contentDescription = "Indicators", tint = DiagnosticCyan)
                    }
                    IconButton(
                        onClick = { fitContentTrigger++ },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.FitScreen, contentDescription = "Auto-scale chart")
                    }
                    IconButton(
                        onClick = { isFullScreenChart = false },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chart_exit_fullscreen_button")
                    ) {
                        Icon(Icons.Filled.FullscreenExit, contentDescription = "Exit full screen")
                    }
                }
            }

            ChartContainerBox(
                state = state,
                fitContentTrigger = fitContentTrigger,
                onForceReconnect = onForceReconnect,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    } else {
        Column(
            modifier = modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ChartViewModeToggle(
                mode = chartViewMode,
                onSelectMode = { mode ->
                    chartViewMode = mode
                    if (mode == ChartViewMode.USD_MACRO) {
                        isFullScreenChart = false
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
            if (chartViewMode == ChartViewMode.USD_MACRO) {
                ForexUsdMacroChartsPanel(
                    selectedPage = selectedMacroPage,
                    onSelectPage = { selectedMacroPage = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .widthIn(max = 920.dp),
                    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
            // 1. Clean Balance Hero Card (matches reference mockup; tap for Account Dashboard)
            item(key = "symbol_price_header") {
                val pnl = state.totalFloatingPnlUsd
                val pnlColor = when {
                    pnl > 0.0 -> BullishEmerald
                    pnl < 0.0 -> BearishCrimson
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val liveTickPrice = market.currentPrice ?: 0.0
                var prevHeaderPrice by remember { mutableDoubleStateOf(0.0) }
                var headerFlashIsBull by remember { mutableStateOf(true) }
                val headerFlashAlpha = remember { Animatable(0f) }
                LaunchedEffect(market.symbol, liveTickPrice) {
                    if (prevHeaderPrice > 0.0 && liveTickPrice > 0.0 && liveTickPrice != prevHeaderPrice) {
                        headerFlashIsBull = liveTickPrice >= prevHeaderPrice
                        headerFlashAlpha.snapTo(1f)
                        headerFlashAlpha.animateTo(0f, tween(durationMillis = 200, easing = MotionTokens.EaseOutCurve))
                    }
                    prevHeaderPrice = liveTickPrice
                }
                val flashBaseColor = if (headerFlashIsBull) BullishEmerald else BearishCrimson
                TerminalCard(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .drawWithContent {
                            drawContent()
                            val a = headerFlashAlpha.value
                            if (a > 0.01f) {
                                drawRect(color = flashBaseColor.copy(alpha = a * 0.14f))
                            }
                        }
                        .clickable { onOpenBrokerAccount() }
                        .testTag("chart_broker_strip")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Balance",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val isAutoLive = autoCfg.autoTradingEnabled && !state.tradingLock.emergencyStopActive
                                if (isAutoLive) {
                                    StatusBadge(
                                        label = "AUTO",
                                        containerColor = BullishEmeraldContainer,
                                        contentColor = BullishEmerald,
                                        pulseDot = true,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable { onToggleAutoTrading(false) }
                                            .testTag("chart_quick_auto_trade_pill")
                                    )
                                }
                                StatusBadge(
                                    label = health.connectionState.label,
                                    containerColor = connColor.copy(alpha = 0.12f),
                                    contentColor = connColor,
                                    borderColor = connBorderColor.copy(alpha = 0.35f),
                                    showDot = true,
                                    pulseDot = health.connectionState == MarketConnectionState.CONNECTED_LIVE ||
                                        health.connectionState == MarketConnectionState.POLLING_LIVE,
                                    modifier = Modifier
                                        .clickable { onOpenConnectionHealth() }
                                        .testTag("chart_connection_status_badge")
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OdometerText(
                                text = "$${String.format(Locale.US, "%,.2f", broker.balance)}",
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 30.sp,
                                    fontFamily = SourceCodeProFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (pnl >= 0.0) BullishEmeraldContainer else BearishCrimsonContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (pnl >= 0.0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                                        contentDescription = null,
                                        tint = pnlColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    val absPnl = kotlin.math.abs(pnl)
                                    val pnlFormatted = if (pnl >= 0.0) {
                                        "+$${String.format(Locale.US, "%,.2f", absPnl)}"
                                    } else {
                                        "-$${String.format(Locale.US, "%,.2f", absPnl)}"
                                    }
                                    OdometerText(
                                        text = pnlFormatted,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = SourceCodeProFontFamily,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = pnlColor
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1b. Live Watchlist Ticker Pill Strip
            if (state.marketInstruments.isNotEmpty()) {
                item(key = "chart_live_watchlist_strip") {
                    LiveWatchlistStrip(
                        instruments = state.marketInstruments,
                        activeSymbol = market.symbol,
                        onSelectSymbol = onSelectSymbol,
                        onOpenFullWatchlist = { showWatchlistSheet = true },
                        testTagPrefix = "chart_watchlist"
                    )
                }
            }

            // 2. Clean Flat 7-Timeframe Strip with gliding emerald pill highlight
            item(key = "chart_controls_strip") {
                val primaryTimeframes = remember {
                    listOf(
                        ChartTimeframe.M1,
                        ChartTimeframe.M5,
                        ChartTimeframe.M15,
                        ChartTimeframe.M30,
                        ChartTimeframe.H1,
                        ChartTimeframe.H4,
                        ChartTimeframe.D1
                    )
                }
                val selectedIdx = primaryTimeframes.indexOf(market.timeframe).coerceAtLeast(0)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val slotWidth = maxWidth / primaryTimeframes.size
                    val slotWidthPx = with(LocalDensity.current) { slotWidth.toPx() }
                    val pillTx = animateFloatAsState(
                        targetValue = slotWidthPx * selectedIdx,
                        animationSpec = MotionTokens.interactiveFloatSpring(),
                        label = "tf_pill_tx"
                    )
                    // Sliding emerald highlight pill driven purely on GPU layer (zero relayout)
                    Box(
                        modifier = Modifier
                            .graphicsLayer { translationX = pillTx.value }
                            .width(slotWidth)
                            .height(38.dp)
                            .padding(horizontal = 2.dp)
                            .clip(CircleShape)
                            .background(BullishEmerald)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        primaryTimeframes.forEach { tf ->
                            val supported = market.supportedTimeframes.contains(tf)
                            val selected = market.timeframe == tf
                            val interactionSource = remember { MutableInteractionSource() }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .tactilePressScale(interactionSource, targetScale = 0.94f)
                                    .clip(CircleShape)
                                    .clickable(
                                        enabled = supported,
                                        interactionSource = interactionSource,
                                        indication = null
                                    ) { onSelectTimeframe(tf) }
                                    .padding(vertical = 8.dp, horizontal = 2.dp)
                                    .testTag("tf_chip_${tf.code}")
                            ) {
                                Text(
                                    text = tf.label,
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        !supported -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                        selected -> OnBullishEmerald
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 3. Clean Native Candlestick Chart with 180ms morph on asset/timeframe switch
            item(key = "native_trading_chart_card") {
                val chartMorphKey = "${market.symbol}_${market.timeframe.code}"
                val morphAlpha = remember { Animatable(1f) }
                val morphScale = remember { Animatable(1f) }
                var hasMountedChart by remember { mutableStateOf(false) }
                LaunchedEffect(chartMorphKey) {
                    if (!hasMountedChart) {
                        hasMountedChart = true
                    } else {
                        morphAlpha.snapTo(0.65f)
                        morphScale.snapTo(0.985f)
                        launch {
                            morphAlpha.animateTo(1f, tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve))
                        }
                        launch {
                            morphScale.animateTo(1f, tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve))
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .graphicsLayer {
                            alpha = morphAlpha.value
                            scaleX = morphScale.value
                            scaleY = morphScale.value
                        }
                        .testTag("native_trading_chart_container")
                ) {
                    ChartContainerBox(
                        state = state,
                        fitContentTrigger = fitContentTrigger,
                        onForceReconnect = onForceReconnect,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(372.dp)
                    )

                    // Compact tucked Tools pill (Indicators, Drawings, Style, Auto-scale, Fullscreen)
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 8.dp, top = 8.dp)
                            .clip(CircleShape)
                            .clickable { showToolsSheet = true }
                            .testTag("chart_tools_sheet_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Chart tools",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Tools",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 4. Open Positions on This Symbol (only shown when active)
            if (symbolPositions.isNotEmpty()) {
                item(key = "chart_active_positions_card") {
                    TerminalCard(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        borderColor = Color(0x40424754)
                    ) {
                        Text(
                            text = "Open ${market.symbol} Trades (${symbolPositions.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = DiagnosticCyan
                        )
                        symbolPositions.forEachIndexed { idx, pos ->
                            val isBuy = pos.direction.equals("BUY", ignoreCase = true)
                            if (idx > 0) {
                                HorizontalDivider(color = Color(0x40424754))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${pos.direction} ${String.format(Locale.US, "%.2f", pos.lotSize)} @ ${SmartAlertEngine.formatPrice(pos.entryPrice)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = SourceCodeProFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isBuy) BullishEmerald else BearishCrimson
                                    )
                                    Text(
                                        text = "P/L ${String.format(Locale.US, "%+.2f", pos.floatingPnlUsd)} USD • SL ${pos.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = SourceCodeProFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { chartModifyPosId = pos.id },
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 34.dp)
                                            .testTag("chart_modify_sltp_${pos.id}")
                                    ) {
                                        Text("SL/TP", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                    }
                                    Button(
                                        onClick = { onClosePosition(pos.id) },
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BearishCrimsonContainer,
                                            contentColor = Color(0xFFFECACA)
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 34.dp)
                                            .testTag("chart_close_pos_${pos.id}")
                                    ) {
                                        Text("Close", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Compact Signal Monitor Action Bar (matches reference mockup)
            item(key = "monitoring_control_deck") {
                TerminalCard(
                    borderColor = when {
                        state.tradingLock.emergencyStopActive -> BearishCrimson.copy(alpha = 0.7f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                ) {
                    if (state.tradingLock.emergencyStopActive) {
                        Surface(
                            color = BearishCrimsonContainer,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, BearishCrimson.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Emergency Stop Active — Trading paused",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BearishCrimson,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onResetEmergencyStop,
                                    modifier = Modifier.testTag("chart_reset_emergency_stop_button")
                                ) {
                                    Text("Unlock", color = DarkPrimary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "Signal Monitor",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val dotColor = when {
                                    monitorActive -> BullishEmerald
                                    monitor.isPaused -> GoldAmber
                                    monitor.isMonitoringRequested && !health.isHealthy() -> BearishCrimson
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                RadarPulseDot(
                                    color = dotColor,
                                    dotSize = 7.dp,
                                    active = monitorActive
                                )
                                Text(
                                    text = when {
                                        monitorActive -> "Active"
                                        monitor.isPaused -> "Paused"
                                        else -> monitorBadge
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = dotColor,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!monitor.isMonitoringRequested) {
                                val startInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    shape = CircleShape,
                                    color = BullishEmeraldContainer,
                                    border = BorderStroke(0.9.dp, BullishEmerald.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .tactilePressScale(startInteraction, targetScale = 0.95f)
                                        .clip(CircleShape)
                                        .clickable(interactionSource = startInteraction, indication = null, onClick = onStartChartMonitoring)
                                        .testTag("start_chart_monitoring_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Filled.PlayArrow,
                                            contentDescription = "Start Signal Monitoring",
                                            tint = BullishEmerald,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            } else {
                                if (monitor.isPaused) {
                                    val resumeInteraction = remember { MutableInteractionSource() }
                                    Surface(
                                        shape = CircleShape,
                                        color = BullishEmeraldContainer,
                                        border = BorderStroke(0.9.dp, BullishEmerald.copy(alpha = 0.5f)),
                                        modifier = Modifier
                                            .size(48.dp)
                                            .tactilePressScale(resumeInteraction, targetScale = 0.95f)
                                            .clip(CircleShape)
                                            .clickable(interactionSource = resumeInteraction, indication = null, onClick = onResumeChartMonitoring)
                                            .testTag("resume_chart_monitoring_button")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Filled.PlayArrow,
                                                contentDescription = "Resume monitoring",
                                                tint = BullishEmerald,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                } else {
                                    val pauseInteraction = remember { MutableInteractionSource() }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .size(48.dp)
                                            .tactilePressScale(pauseInteraction, targetScale = 0.95f)
                                            .clip(CircleShape)
                                            .clickable(interactionSource = pauseInteraction, indication = null, onClick = onPauseChartMonitoring)
                                            .testTag("pause_chart_monitoring_button")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Filled.Pause,
                                                contentDescription = "Pause monitoring",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                                val stopInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .tactilePressScale(stopInteraction, targetScale = 0.95f)
                                        .clip(CircleShape)
                                        .clickable(interactionSource = stopInteraction, indication = null, onClick = onStopChartMonitoring)
                                        .testTag("stop_chart_monitoring_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Filled.Stop,
                                            contentDescription = "Stop monitoring",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            val tradeCtaInteraction = remember { MutableInteractionSource() }
                            Button(
                                onClick = onOpenManualTrade,
                                interactionSource = tradeCtaInteraction,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BullishEmerald,
                                    contentColor = OnBullishEmerald
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .tactilePressScale(tradeCtaInteraction, targetScale = 0.95f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .shimmerSweep(oneShot = true, initialDelayMs = 450L, durationMs = 900)
                                    .testTag("chart_open_manual_trade_button")
                            ) {
                                Text(
                                    text = "Trade ${market.symbol}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 6. Expandable Advanced Chart & Auto-Trading Controls
            item(key = "advanced_chart_controls_expandable") {
                ExpandableSectionCard(
                    title = "Chart Style & Auto-Trading",
                    subtitle = "${activeChartStyle.label} • Auto ${if (autoCfg.autoTradingEnabled) "ON" else "OFF"}",
                    icon = Icons.Filled.Tune,
                    iconTint = DiagnosticCyan,
                    expanded = showAdvancedControls,
                    onToggle = { showAdvancedControls = !showAdvancedControls },
                    badgeText = if (autoCfg.autoTradingEnabled) "AUTO ON" else null,
                    badgeColor = BullishEmerald,
                    headerTestTag = "chart_advanced_controls_toggle"
                ) {
                    Text(
                        text = "Chart Style",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        ChartStyle.entries.forEach { style ->
                            val selected = activeChartStyle == style
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) DiagnosticCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (selected) DiagnosticCyan else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectChartStyle(style) }
                                    .testTag("chart_style_${style.name.lowercase(Locale.US)}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = style.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) DiagnosticCyan else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Auto-Execute Strategy Signals",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${autoCfg.executionMode.label} • ${state.brokerAccount.executionMode.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoCfg.autoTradingEnabled && !state.tradingLock.emergencyStopActive,
                            onCheckedChange = onToggleAutoTrading,
                            colors = emeraldSwitchColors,
                            modifier = Modifier.testTag("chart_auto_trading_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Check Signals on Live Ticks",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (prefs.evaluateOnTick) "Evaluates before candle close" else "Waits for confirmed candle close",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.evaluateOnTick,
                            onCheckedChange = onSetEvaluateOnTick,
                            colors = emeraldSwitchColors,
                            modifier = Modifier.testTag("chart_intrabar_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isDemo = autoCfg.accountMode == AccountMode.DEMO
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isDemo) DiagnosticCyan.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.8.dp, if (isDemo) DiagnosticCyan else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSetAccountMode(AccountMode.DEMO, false) }
                                .testTag("chart_mode_demo_chip")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Paper Mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isDemo) DiagnosticCyan else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (!isDemo) BearishCrimsonContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.8.dp, if (!isDemo) BearishCrimson else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (autoCfg.accountMode != AccountMode.REAL) {
                                        showRealConfirmDialog = true
                                    }
                                }
                                .testTag("chart_mode_real_chip")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Live Mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (!isDemo) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onEmergencyStop,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BearishCrimson,
                                contentColor = OnBearishCrimson
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 46.dp)
                                .testTag("emergency_stop_button")
                        ) {
                            Icon(Icons.Filled.WarningAmber, contentDescription = "Emergency Stop", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Emergency Stop", style = MaterialTheme.typography.labelMedium)
                        }
                        if (state.openBrokerPositions.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onCloseAllPositions,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.8.dp, BearishCrimson.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 46.dp)
                                    .testTag("chart_close_all_positions_button")
                            ) {
                                Text("Close All (${state.openBrokerPositions.size})", color = BearishCrimson, style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onOpenAutoTrade,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 46.dp)
                                    .testTag("chart_open_auto_trade_button")
                            ) {
                                Text("Auto Bot Hub", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // 7. Expandable Market Indicators & Feed Details
            item(key = "live_indicator_telemetry") {
                ExpandableSectionCard(
                    title = "Market Indicators & Feed",
                    subtitle = "$liveTrendLabel • RSI ${liveRsi14?.let { String.format(Locale.US, "%.0f", it) } ?: "--"} • $enabledBotsCount active bots",
                    icon = Icons.Filled.Wifi,
                    iconTint = if (health.isHealthy()) DarkPrimary else GoldAmber,
                    expanded = showIndicatorDetails,
                    onToggle = { showIndicatorDetails = !showIndicatorDetails },
                    badgeText = if (health.isHealthy()) "Healthy" else health.connectionState.label,
                    badgeColor = if (health.isHealthy()) DarkPrimary else GoldAmber,
                    headerTestTag = "chart_indicators_expand_toggle"
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCell(
                            label = "Trend",
                            value = liveTrendLabel,
                            valueColor = when {
                                liveTrendLabel.contains("Bullish", ignoreCase = true) -> DarkPrimary
                                liveTrendLabel.contains("Bearish", ignoreCase = true) -> BearishCrimson
                                else -> DiagnosticCyan
                            },
                            useMonospaceValue = false,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        MetricCell(
                            label = "RSI 14",
                            value = liveRsi14?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                            valueColor = when {
                                (liveRsi14 ?: 50.0) >= 70.0 -> BearishCrimson
                                (liveRsi14 ?: 50.0) <= 30.0 -> DarkPrimary
                                else -> DiagnosticCyan
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        MetricCell(
                            label = "Active Bots",
                            value = enabledBotsCount.toString(),
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }

                    KeyValueRow(
                        "EMA 9 / EMA 21",
                        "${liveEma9?.let { SmartAlertEngine.formatPrice(it) } ?: "--"} / ${liveEma21?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}"
                    )
                    KeyValueRow(
                        "EMA 50 / EMA 200",
                        "${liveEma50?.let { SmartAlertEngine.formatPrice(it) } ?: "--"} / ${liveEma200?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}"
                    )
                    KeyValueRow(
                        "Prev Day High / Low",
                        "${market.previousDayHigh?.let { SmartAlertEngine.formatPrice(it) } ?: "--"} / ${market.previousDayLow?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}"
                    )
                    KeyValueRow(
                        label = "Data Feed",
                        value = health.activeProviderName.ifBlank { "Live Stream" }
                    )

                    OutlinedButton(
                        onClick = onOpenConnectionHealth,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .testTag("chart_open_health_button")
                    ) {
                        Text("Open Full Feed Diagnostics", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
            }
        }
    }

    if (showToolsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Chart Tools", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    text = "${market.symbol} • ${market.timeframe.label} • ${activeChartStyle.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showToolsSheet = false
                            showIndicatorsSheet = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("chart_indicators_button")
                    ) {
                        Icon(Icons.Filled.Tune, contentDescription = null, tint = BullishEmerald, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Indicators")
                    }
                    OutlinedButton(
                        onClick = {
                            showToolsSheet = false
                            showDrawingsSheet = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("chart_drawings_button")
                    ) {
                        Icon(Icons.Filled.Draw, contentDescription = null, tint = DiagnosticCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Drawings")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showToolsSheet = false
                            fitContentTrigger++
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("chart_autoscale_button")
                    ) {
                        Icon(Icons.Filled.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Auto-Scale")
                    }
                    OutlinedButton(
                        onClick = {
                            showToolsSheet = false
                            isFullScreenChart = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("chart_fullscreen_button")
                    ) {
                        Icon(Icons.Filled.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Fullscreen")
                    }
                }

                Text(
                    text = "Chart Style",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    ChartStyle.entries.forEach { style ->
                        val selected = activeChartStyle == style
                        Surface(
                            shape = CircleShape,
                            color = if (selected) BullishEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                0.9.dp,
                                if (selected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .clip(CircleShape)
                                .clickable { onSelectChartStyle(style) }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = style.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showWatchlistSheet) {
        WatchlistPickerSheet(
            instruments = state.marketInstruments,
            selectedSymbol = market.symbol,
            onSelectSymbol = onSelectSymbol,
            onToggleFavorite = onToggleFavorite,
            onDismiss = { showWatchlistSheet = false }
        )
    }

    if (showIndicatorsSheet) {
        IndicatorsConfigSheet(
            prefs = prefs,
            onUpdatePrefs = onUpdateChartPrefs,
            onDismiss = { showIndicatorsSheet = false }
        )
    }

    if (showDrawingsSheet) {
        DrawingsToolSheet(
            symbol = market.symbol,
            currentPrice = market.currentPrice,
            drawings = state.chartDrawings,
            onAddDrawing = onAddDrawing,
            onDeleteDrawing = onDeleteDrawing,
            onClearAllForSymbol = onClearDrawingsForSymbol,
            onDismiss = { showDrawingsSheet = false }
        )
    }

    if (showRealConfirmDialog) {
        QuickRealModeConfirmDialog(
            onDismiss = { showRealConfirmDialog = false },
            onConfirmed = {
                showRealConfirmDialog = false
                onSetAccountMode(AccountMode.REAL, true)
            }
        )
    }

    val modifyTargetPos = chartModifyPosId?.let { id ->
        state.openBrokerPositions.firstOrNull { it.id == id }
    }
    if (modifyTargetPos != null) {
        var newSlText by remember(modifyTargetPos.id) {
            mutableStateOf(modifyTargetPos.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "")
        }
        var newTpText by remember(modifyTargetPos.id) {
            mutableStateOf(modifyTargetPos.takeProfit?.let { SmartAlertEngine.formatPrice(it) } ?: "")
        }
        AlertDialog(
            onDismissRequest = { chartModifyPosId = null },
            title = { Text("Modify Chart SL / TP — ${modifyTargetPos.symbol}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${modifyTargetPos.direction} ${String.format(Locale.US, "%.2f", modifyTargetPos.lotSize)} lot @ ${SmartAlertEngine.formatPrice(modifyTargetPos.entryPrice)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = SourceCodeProFontFamily
                    )
                    OutlinedTextField(
                        value = newSlText,
                        onValueChange = { newSlText = it },
                        label = { Text("Stop Loss Price") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newTpText,
                        onValueChange = { newTpText = it },
                        label = { Text("Take Profit Price") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onModifyPositionSlTp(
                            modifyTargetPos.id,
                            newSlText.trim().toDoubleOrNull(),
                            newTpText.trim().toDoubleOrNull()
                        )
                        chartModifyPosId = null
                    },
                    modifier = Modifier.testTag("chart_confirm_modify_sltp_button")
                ) {
                    Text("Update SL/TP")
                }
            },
            dismissButton = {
                TextButton(onClick = { chartModifyPosId = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ChartContainerBox(
    state: SideCandleUiState,
    fitContentTrigger: Int,
    onForceReconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val market = state.marketSnapshot
    val health = market.feedHealth

    val openBotTrades = remember(state.paperTrades) {
        state.paperTrades.filter { it.status.equals("OPEN", ignoreCase = true) }
    }
    val closedBotTrades = remember(state.paperTrades) {
        state.paperTrades.filter { it.status.equals("CLOSED", ignoreCase = true) }
    }

    val combinedMarkers = remember(state.monitorState.signalMarkers, state.brokerTradeMarkers) {
        state.monitorState.signalMarkers + state.brokerTradeMarkers
    }

    Box(modifier = modifier) {
        LiveTradingChartView(
            market = market,
            prefs = state.chartWorkspacePrefs,
            drawings = state.chartDrawings,
            openPositions = state.openBrokerPositions,
            closedPositions = state.closedBrokerPositions,
            signalMarkers = combinedMarkers,
            fitContentTrigger = fitContentTrigger,
            modifier = Modifier.fillMaxSize(),
            openBotTrades = openBotTrades,
            closedBotTrades = closedBotTrades,
            emaTrendlineOverlay = state.emaTrendlineState.overlaySnapshot?.takeIf {
                state.emaTrendlineState.config.showChartOverlay
            },
            hedgeBotOverlay = state.hedgeBotState.chartOverlay
        )

        if (market.isLoadingHistory && market.candles.isEmpty()) {
            val chartPalette = com.example.ui.theme.SideCandleTheme.palette
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(chartPalette.cardSurface)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SkeletonShimmerBox(modifier = Modifier.width(140.dp).height(14.dp), cornerRadius = 6.dp)
                    SkeletonShimmerBox(modifier = Modifier.fillMaxWidth().weight(1f), cornerRadius = 12.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        repeat(5) {
                            SkeletonShimmerBox(modifier = Modifier.weight(1f).height(10.dp), cornerRadius = 4.dp)
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = chartPalette.cardSurface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, chartPalette.hairline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = BullishEmerald,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Loading ${market.symbol} ${market.timeframe.label}...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        } else if (market.candles.isEmpty() && health.errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = "Feed unavailable",
                        tint = BearishCrimson,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "Live Market Feed Unavailable",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = health.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onForceReconnect,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("chart_retry_feed_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry Connection", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Subtle floating reconnecting / stalled indicator while preserving cached candles
        val showReconnectBadge = market.candles.isNotEmpty() && (
            health.connectionState == MarketConnectionState.RECONNECTING ||
                health.connectionState == MarketConnectionState.ERROR
            )
        AnimatedVisibility(
            visible = showReconnectBadge,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp)
        ) {
            val isError = health.connectionState == MarketConnectionState.ERROR
            val badgeTint = if (isError) BearishCrimson else GoldAmber
            val badgeLabel = if (isError) "Feed stalled · Tap to retry" else "Reconnecting feed..."
            Surface(
                shape = CircleShape,
                color = com.example.ui.theme.SideCandleTheme.palette.cardSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, badgeTint.copy(alpha = 0.55f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable { onForceReconnect() }
                    .testTag("chart_reconnecting_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isError) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = "Reconnect feed",
                            tint = badgeTint,
                            modifier = Modifier.size(13.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            color = badgeTint,
                            strokeWidth = 1.6.dp,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                    Text(
                        text = badgeLabel,
                        color = badgeTint,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickRealModeConfirmDialog(
    onDismiss: () -> Unit,
    onConfirmed: () -> Unit
) {
    var acknowledged by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    val ready = acknowledged && typed.trim().equals("REAL", ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = BearishCrimson) },
        title = { Text("Switch to Live REAL Account?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "DEMO mode is recommended until your strategies are verified. Live REAL execution places real orders with financial loss risk.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(checked = acknowledged, onCheckedChange = { acknowledged = it })
                    Text(
                        text = "I accept full responsibility for real-money orders.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text("Type REAL to confirm") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmed,
                enabled = ready,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BearishCrimson,
                    contentColor = OnBearishCrimson
                )
            ) {
                Text("Confirm REAL", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Stay on DEMO") }
        }
    )
}
