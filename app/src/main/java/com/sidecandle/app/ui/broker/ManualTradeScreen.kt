package com.sidecandle.app.ui.broker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBearishCrimson
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.SideCandleTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.broker.BrokerExecutionOutcome
import com.sidecandle.app.broker.BrokerInstrumentQuote
import com.sidecandle.app.broker.BrokerPendingOrder
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.broker.LiveEquityOverlay
import com.sidecandle.app.broker.LivePositionMark
import com.sidecandle.app.broker.MarginCalculator
import com.sidecandle.app.broker.OrderExecutionType
import com.sidecandle.app.broker.TradeEstimate
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.exnessapi.ExnessQuote
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.ui.SideCandleUiState
import kotlinx.coroutines.flow.StateFlow
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.LiveWatchlistStrip
import com.sidecandle.app.ui.components.OdometerText
import com.sidecandle.app.ui.components.SegmentPillStyle
import com.sidecandle.app.ui.components.SegmentedPillSwitch
import com.sidecandle.app.ui.components.SlideToPlaceTradePill
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.TradeConfirmationToast
import com.sidecandle.app.ui.components.WatchlistPickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sidecandle.app.ui.components.rememberPriceFlash
import com.sidecandle.app.ui.components.tactilePressScale
import com.sidecandle.app.ui.components.tabular
import com.sidecandle.app.ui.tradeflow.AnimatedRollingNumber
import com.sidecandle.app.ui.tradeflow.CryptoIcon
import com.sidecandle.app.ui.tradeflow.ExnessBadge
import com.sidecandle.app.ui.tradeflow.FloatingExecutionGlassChip
import com.sidecandle.app.ui.tradeflow.LiquidSlideToTradeButton
import com.sidecandle.app.ui.tradeflow.LivePosition
import com.sidecandle.app.ui.tradeflow.LivePositionCard
import com.sidecandle.app.ui.tradeflow.PulsingLiveDot
import com.sidecandle.app.ui.tradeflow.TradeExecutionPhase
import com.sidecandle.app.ui.tradeflow.TradeExecutionRoute
import com.sidecandle.app.ui.tradeflow.TradeFlowColors
import com.sidecandle.app.ui.tradeflow.TradeSide
import com.sidecandle.app.ui.tradeflow.TradeViewModel
import com.sidecandle.app.ui.tradeflow.cubicBezierOffset
import com.sidecandle.app.ui.tradeflow.formatSignedCurrency
import com.sidecandle.app.ui.tradeflow.rememberReducedMotion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private val QUICK_LOTS = listOf("0.01", "0.05", "0.10", "0.50", "1.00")

@Composable
fun ManualTradeScreen(
    state: SideCandleUiState,
    getLiveQuote: (String) -> BrokerInstrumentQuote?,
    estimateOrder: (
        symbol: String,
        direction: String,
        lotSize: Double,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ) -> TradeEstimate,
    onSelectChartSymbol: (String) -> Unit,
    onRefreshBroker: () -> Unit,
    onOpenAccountDashboard: () -> Unit,
    onSubmitManualOrder: (
        symbol: String,
        direction: String,
        lotSize: Double,
        orderType: OrderExecutionType,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ) -> Unit,
    onSubmitHedgeProtectedOrder: (
        symbol: String,
        direction: String,
        lotSize: Double,
        stopLoss: Double?,
        takeProfit: Double?
    ) -> Unit = { _, _, _, _, _ -> },
    onModifyPositionSlTp: (Long, Double?, Double?) -> Unit,
    onPartialClosePosition: (Long, Double) -> Unit,
    onClosePosition: (Long) -> Unit,
    onCloseAllPositions: () -> Unit,
    onCancelPendingOrder: (String) -> Unit,
    onDismissOrderFeedback: () -> Unit,
    onToggleFavorite: (symbol: String, isFavorite: Boolean) -> Unit = { _, _ -> },
    exnessReady: Boolean = state.brokerAccount.connected,
    exnessModeBadge: String = if (state.brokerAccount.connected) state.brokerAccount.executionMode.shortBadge else "DISCONNECTED",
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>? = null,
    liveEquityFlow: StateFlow<LiveEquityOverlay?>? = null,
    pendingClosingIdsFlow: StateFlow<Set<Long>>? = null,
    pendingOrderSideFlow: StateFlow<String?>? = null,
    isQuoteStreamingFlow: StateFlow<Boolean>? = null,
    exnessLiveQuotesFlow: StateFlow<Map<String, ExnessQuote>>? = null,
    liveChartQuotesFlow: StateFlow<Map<String, LiveQuoteTick>>? = null,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    val account = state.brokerAccount
    val market = state.marketSnapshot
    val activeSymbol = market.symbol.ifBlank { "XAUUSD" }
    val instrumentOptions = remember(state.marketInstruments, account.availableInstruments) {
        (state.marketInstruments.filter { it.supportsBrokerExecution }.map { it.symbol } +
            account.availableInstruments +
            listOf("XAUUSD", "BTCUSDT", "ETHUSDT", "EURUSD", "GBPUSD", "USDJPY")).distinct()
    }

    val liveQuote = remember(activeSymbol, market.latestQuote, market.currentPrice) {
        getLiveQuote(activeSymbol) ?: market.currentPrice?.let { price ->
            val point = MarginCalculator.pointSize(activeSymbol, price)
            val halfSpread = point * 1.5
            BrokerInstrumentQuote(
                symbol = activeSymbol,
                bid = (price - halfSpread).coerceAtLeast(point),
                ask = price + halfSpread,
                lastPrice = price,
                spreadPoints = 3.0,
                pointSize = point
            )
        }
    }

    var orderType by remember { mutableStateOf(OrderExecutionType.MARKET) }
    var selectedDirection by rememberSaveable { mutableStateOf("BUY") }
    var autoProtectWithHedgeBot by rememberSaveable { mutableStateOf(false) }
    var lotText by remember { mutableStateOf("0.01") }
    var sizingMode by rememberSaveable { mutableIntStateOf(0) } // 0 = Fixed Lots, 1 = Risk %
    var riskPercentText by rememberSaveable { mutableStateOf("1.0") }
    var showWatchlistPicker by remember { mutableStateOf(false) }
    var entryPriceText by remember { mutableStateOf("") }
    var slText by remember { mutableStateOf("") }
    var tpText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    var showAdvancedOrderOptions by rememberSaveable { mutableStateOf(false) }
    var activeBookTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Open, 1 = Pending

    var modifyDialogPos by remember { mutableStateOf<BrokerPositionEntity?>(null) }
    var partialClosePos by remember { mutableStateOf<BrokerPositionEntity?>(null) }
    var showCloseAllConfirm by remember { mutableStateOf(false) }

    val riskPercentVal = riskPercentText.toDoubleOrNull()?.coerceIn(0.1, 25.0) ?: 1.0
    val refPrice = liveQuote?.mid ?: market.currentPrice ?: 0.0
    val slParsed = slText.toDoubleOrNull()?.takeIf { it > 0.0 }
    val riskAmountUsd = (account.equity.coerceAtLeast(0.0) * (riskPercentVal / 100.0))
    val riskCalculatedLot = remember(activeSymbol, refPrice, slParsed, riskAmountUsd, state.autoTradingConfig.defaultStopLossPoints) {
        if (refPrice <= 0.0 || riskAmountUsd <= 0.0) {
            0.01
        } else {
            val point = MarginCalculator.pointSize(activeSymbol, refPrice)
            val slDistance = if (slParsed != null && kotlin.math.abs(refPrice - slParsed) > point) {
                kotlin.math.abs(refPrice - slParsed)
            } else {
                (state.autoTradingConfig.defaultStopLossPoints.coerceAtLeast(10.0) * point)
            }
            val contract = MarginCalculator.contractSize(activeSymbol).coerceAtLeast(1.0)
            val rawLot = riskAmountUsd / (slDistance * contract)
            val rounded = kotlin.math.floor(rawLot * 100.0) / 100.0
            rounded.coerceIn(0.01, 100.0)
        }
    }

    val lotValue = if (sizingMode == 1) {
        riskCalculatedLot
    } else {
        lotText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.01
    }
    val entryOverride = if (orderType.isPending) entryPriceText.toDoubleOrNull() else null
    val slValue = slText.toDoubleOrNull()?.takeIf { it > 0.0 }
    val tpValue = tpText.toDoubleOrNull()?.takeIf { it > 0.0 }

    val estimateDirection = when (orderType) {
        OrderExecutionType.SELL_LIMIT, OrderExecutionType.SELL_STOP -> "SELL"
        else -> "BUY"
    }
    val estimate = remember(activeSymbol, estimateDirection, lotValue, entryOverride, slValue, tpValue, liveQuote) {
        estimateOrder(activeSymbol, estimateDirection, lotValue, entryOverride, slValue, tpValue)
    }

    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()) }

    fun validateAndSubmit(direction: String) {
        val lot = if (sizingMode == 1) riskCalculatedLot else lotText.toDoubleOrNull()
        if (lot == null || lot < 0.01 || lot > 100.0) {
            validationError = "Enter a lot size between 0.01 and 100.00"
            return
        }
        val entry = if (orderType.isPending) entryPriceText.toDoubleOrNull() else null
        if (orderType.isPending && (entry == null || entry <= 0.0)) {
            validationError = "Enter a target price for your ${orderType.label} order"
            return
        }
        val sl = slText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        if (slText.trim().isNotEmpty() && (sl == null || sl <= 0.0)) {
            validationError = "Stop Loss must be a valid positive price"
            return
        }
        val tp = tpText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        if (tpText.trim().isNotEmpty() && (tp == null || tp <= 0.0)) {
            validationError = "Take Profit must be a valid positive price"
            return
        }
        validationError = null
        if (autoProtectWithHedgeBot && orderType == OrderExecutionType.MARKET) {
            onSubmitHedgeProtectedOrder(activeSymbol, direction, lot, sl, tp)
        } else {
            onSubmitManualOrder(activeSymbol, direction, lot, orderType, entry, sl, tp)
        }
    }

    val pnlColor = when {
        account.floatingPnlUsd > 0.0 -> BullishEmerald
        account.floatingPnlUsd < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }

    var showToast by remember { mutableStateOf(false) }
    var lastToastMsg by remember { mutableStateOf("") }
    var lastToastSuccess by remember { mutableStateOf(true) }
    LaunchedEffect(state.lastOrderFeedback) {
        val fb = state.lastOrderFeedback
        if (fb != null) {
            lastToastMsg = "${fb.direction} ${fb.symbol} • ${fb.message}"
            lastToastSuccess = !fb.isError
            showToast = true
            delay(3000L)
            showToast = false
        }
    }

    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    var showPreviewDialog by remember { mutableStateOf(false) }

    var rootTopLeft by remember { mutableStateOf(Offset.Zero) }
    var sliderBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    var targetSlotBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    var executionPhase by remember { mutableStateOf(TradeExecutionPhase.IDLE) }
    var pendingDockPosition by remember { mutableStateOf<LivePosition?>(null) }

    val glideProgress = remember { Animatable(0f) }
    val dockExpandProgress = remember { Animatable(0f) }

    LaunchedEffect(executionPhase, pendingDockPosition?.id, reducedMotion) {
        val pending = pendingDockPosition
        when (executionPhase) {
            TradeExecutionPhase.IDLE -> {
                glideProgress.snapTo(0f)
                dockExpandProgress.snapTo(0f)
            }
            TradeExecutionPhase.MORPHING_TO_CHIP -> {
                if (pending == null || reducedMotion) {
                    pendingDockPosition = null
                    executionPhase = TradeExecutionPhase.IDLE
                    return@LaunchedEffect
                }
                glideProgress.snapTo(0f)
                dockExpandProgress.snapTo(0f)
                delay(220L)
                executionPhase = TradeExecutionPhase.GLIDING_TO_SLOT
            }
            TradeExecutionPhase.GLIDING_TO_SLOT -> {
                glideProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 360,
                        easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
                    )
                )
                executionPhase = TradeExecutionPhase.DOCKING_INTO_CARD
            }
            TradeExecutionPhase.DOCKING_INTO_CARD -> {
                dockExpandProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.80f,
                        stiffness = Spring.StiffnessMedium
                    )
                )
                pendingDockPosition = null
                executionPhase = TradeExecutionPhase.IDLE
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootTopLeft = coords.localToRoot(Offset.Zero)
            }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .align(Alignment.TopCenter)
                .testTag("manual_trade_screen"),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        // 1a. Fail-Closed Disconnected Exness Guard Banner (+ Preview Animation launcher)
        if (!exnessReady) {
            item(key = "exness_disconnected_guard_banner") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BearishCrimsonContainer,
                    border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_exness_disconnected_banner")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = BearishCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Exness API Disconnected",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = BearishCrimson
                                )
                                Text(
                                    text = "Connect in Settings to trade live, or preview the 2026 slide animation below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showPreviewDialog = true },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, TradeFlowColors.EmeraldPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .testTag("manual_preview_animation_btn")
                            ) {
                                Text(
                                    "Preview Animation",
                                    color = TradeFlowColors.EmeraldPrimary,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                            Button(
                                onClick = onOpenAccountDashboard,
                                colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson),
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .testTag("manual_open_exness_settings_btn")
                            ) {
                                Text("Settings", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // 1. Amber Max Positions / Safety Banner (matching reference mockup)
        val maxOpenAllowed = state.autoTradingConfig.maxOpenPositions.coerceAtLeast(1)
        val atMaxPositions = state.openBrokerPositions.size >= maxOpenAllowed
        if (atMaxPositions || state.tradingLock.emergencyStopActive) {
            item(key = "trade_limit_warning_banner") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (state.tradingLock.emergencyStopActive) BearishCrimsonContainer else GoldAmberContainer,
                    border = BorderStroke(
                        0.9.dp,
                        if (state.tradingLock.emergencyStopActive) BearishCrimson.copy(alpha = 0.55f) else GoldAmber.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = if (state.tradingLock.emergencyStopActive) BearishCrimson else GoldAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (state.tradingLock.emergencyStopActive) {
                                "Emergency stop active — new orders paused"
                            } else {
                                "Max open positions reached (${state.openBrokerPositions.size}/$maxOpenAllowed)"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.tradingLock.emergencyStopActive) BearishCrimson else GoldAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Order Execution Feedback Banner (shown cleanly only after an order action)
        state.lastOrderFeedback?.let { feedback ->
            item(key = "order_feedback_banner") {
                val ok = !feedback.isError
                val outcomeLabel = when (feedback.outcome) {
                    BrokerExecutionOutcome.EXECUTED -> "Filled"
                    BrokerExecutionOutcome.PENDING_PLACED -> "Pending Placed"
                    BrokerExecutionOutcome.REJECTED -> "Rejected"
                    BrokerExecutionOutcome.FAILED -> "Failed"
                }
                Surface(
                    color = if (ok) BullishEmeraldContainer else BearishCrimsonContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.8.dp, if (ok) BullishEmerald.copy(alpha = 0.6f) else BearishCrimson.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_order_feedback_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = if (ok) BullishEmerald else BearishCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "${feedback.direction} ${feedback.symbol} • $outcomeLabel",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (ok) BullishEmerald else BearishCrimson
                                )
                                Text(
                                    text = feedback.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismissOrderFeedback,
                            modifier = Modifier.testTag("manual_order_feedback_dismiss_button")
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Dismiss",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Reference Order Ticket (Clean Symbol Header, Gradient Bid/Ask, Stepper, Dual CTAs)
        item(key = "manual_order_ticket") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Clean Pair Search Bar + Selected Pair Headline
                Surface(
                    onClick = { showWatchlistPicker = true },
                    shape = RoundedCornerShape(14.dp),
                    color = palette.inputSurface,
                    border = BorderStroke(1.dp, palette.hairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("manual_pair_search_bar")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search pair",
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Search pair (XAUUSD, BTC...)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textMuted,
                            modifier = Modifier.weight(1f)
                        )
                        LiveSpreadBadgeLeaf(
                            activeSymbol = activeSymbol,
                            fallbackSpreadPts = liveQuote?.spreadPoints,
                            exnessLiveQuotesFlow = exnessLiveQuotesFlow,
                            liveChartQuotesFlow = liveChartQuotesFlow
                        )
                    }
                }

                if (state.marketInstruments.isNotEmpty()) {
                    LiveWatchlistStrip(
                        instruments = state.marketInstruments,
                        activeSymbol = activeSymbol,
                        onSelectSymbol = onSelectChartSymbol,
                        onOpenFullWatchlist = { showWatchlistPicker = true },
                        testTagPrefix = "trade_watchlist"
                    )
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(instrumentOptions, key = { it }) { sym ->
                            val selected = sym.equals(activeSymbol, ignoreCase = true)
                            Surface(
                                shape = CircleShape,
                                color = if (selected) BullishEmerald.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(
                                    if (selected) 1.2.dp else 0.9.dp,
                                    if (selected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .heightIn(min = 42.dp)
                                    .clip(CircleShape)
                                    .clickable { onSelectChartSymbol(sym) }
                                    .testTag("manual_symbol_chip_$sym")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        text = sym,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // V3.0 Scoped Live Segmented Direction Pill Strip (SELL [bid] | BUY [ask])
                // Collects hot WS quote StateFlows locally so ticks NEVER recompose the full Trade screen.
                LiveBidAskStripLeaf(
                    activeSymbol = activeSymbol,
                    selectedDirection = selectedDirection,
                    fallbackBid = liveQuote?.bid,
                    fallbackAsk = liveQuote?.ask,
                    exnessLiveQuotesFlow = exnessLiveQuotesFlow,
                    liveChartQuotesFlow = liveChartQuotesFlow,
                    onSelectDirection = { selectedDirection = it }
                )

                // Segmented Sizing Toggle (subtle emerald-tinted active segment)
                SegmentedPillSwitch(
                    options = listOf("Fixed Lots", "Risk % Calc"),
                    selectedIndex = sizingMode,
                    onSelect = { sizingMode = it },
                    activeStyle = SegmentPillStyle.EMERALD_TINTED,
                    testTagPrefix = "manual_sizing_mode"
                )

                // Lot Size Stepper Card / Risk % Card
                if (sizingMode == 0) {
                    TerminalCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val decInteraction = remember { MutableInteractionSource() }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .size(48.dp)
                                    .tactilePressScale(decInteraction, targetScale = 0.95f, enableHaptic = true)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(interactionSource = decInteraction, indication = null) {
                                        val next = (lotValue - 0.01).coerceAtLeast(0.01)
                                        lotText = String.format(Locale.US, "%.2f", next)
                                    }
                                    .testTag("manual_lot_decrement")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Remove,
                                        contentDescription = "Decrease lot size",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = lotText,
                                onValueChange = { lotText = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                ).tabular(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("manual_lot_input")
                            )

                            val incInteraction = remember { MutableInteractionSource() }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .size(48.dp)
                                    .tactilePressScale(incInteraction, targetScale = 0.95f, enableHaptic = true)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(interactionSource = incInteraction, indication = null) {
                                        val next = (lotValue + 0.01).coerceAtMost(100.0)
                                        lotText = String.format(Locale.US, "%.2f", next)
                                    }
                                    .testTag("manual_lot_increment")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Increase lot size",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        val estMarginText = if (exnessReady && account.leverage > 0 && estimate.estimatedMarginUsd > 0.0) {
                            "$${String.format(Locale.US, "%.2f", estimate.estimatedMarginUsd)}"
                        } else {
                            "--"
                        }
                        Text(
                            text = "Est. Margin $estMarginText · ${orderType.label}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QUICK_LOTS.forEach { preset ->
                                val active = lotText.trim() == preset
                                val chipInteraction = remember { MutableInteractionSource() }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) BullishEmerald.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(
                                        if (active) 1.2.dp else 0.8.dp,
                                        if (active) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .tactilePressScale(chipInteraction, targetScale = 0.95f, enableHaptic = true)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(interactionSource = chipInteraction, indication = null) { lotText = preset }
                                        .testTag("manual_lot_preset_$preset")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = preset,
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    TerminalCard {
                        OutlinedTextField(
                            value = riskPercentText,
                            onValueChange = { riskPercentText = it },
                            label = { Text("Risk % of Equity") },
                            supportingText = {
                                val slBasis = if (slParsed != null) "using custom SL" else "using ${state.autoTradingConfig.defaultStopLossPoints.toInt()}pt default SL"
                                Text("Risk $${String.format(Locale.US, "%.2f", riskAmountUsd)} → ${String.format(Locale.US, "%.2f", riskCalculatedLot)} lot ($slBasis)")
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_risk_percent_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("0.5", "1.0", "2.0", "3.0").forEach { preset ->
                                val active = riskPercentText.trim() == preset
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) BullishEmerald.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(
                                        if (active) 1.2.dp else 0.8.dp,
                                        if (active) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { riskPercentText = preset }
                                        .testTag("manual_risk_preset_$preset")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "$preset%",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = if (active) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = BullishEmeraldContainer.copy(alpha = 0.6f),
                            border = BorderStroke(0.8.dp, BullishEmerald.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Calculated Size",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BullishEmerald
                                )
                                val riskMarginText = if (exnessReady && account.leverage > 0 && estimate.estimatedMarginUsd > 0.0) {
                                    "$${String.format(Locale.US, "%.2f", estimate.estimatedMarginUsd)}"
                                } else {
                                    "--"
                                }
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", riskCalculatedLot)} lot • $riskMarginText",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                validationError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = BearishCrimson
                    )
                }

                // Auto-Protect with HedgeBot toggle card
                FintechCard(cornerRadius = 18.dp, contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = palette.royalBlueSoft,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Shield,
                                        contentDescription = "HedgeBot protection",
                                        tint = palette.royalBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Auto-Protect with HedgeBot",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = if (orderType == OrderExecutionType.MARKET) {
                                        "Links this manual trade as Leg 1"
                                    } else {
                                        "Available for Market orders"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        Switch(
                            checked = autoProtectWithHedgeBot && orderType == OrderExecutionType.MARKET,
                            onCheckedChange = { autoProtectWithHedgeBot = it },
                            enabled = orderType == OrderExecutionType.MARKET,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = if (palette.isDark) OnBullishEmerald else Color.White,
                                checkedTrackColor = palette.emerald,
                                uncheckedThumbColor = if (palette.isDark) Color(0xFFC2C6D6) else Color.White,
                                uncheckedTrackColor = if (palette.isDark) Color(0xFF32353C) else palette.hairline
                            ),
                            modifier = Modifier.testTag("manual_auto_protect_switch")
                        )
                    }
                }

                // Select Account Card
                FintechCard(cornerRadius = 18.dp, contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenAccountDashboard),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ExnessBadge(size = 38.dp, cornerRadius = 10.dp)
                            Column {
                                Text(
                                    text = if (exnessReady) "Exness Account" else "Exness Disconnected",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                                LiveAccountFreeMarginLine(
                                    exnessReady = exnessReady,
                                    exnessModeBadge = exnessModeBadge,
                                    fallbackFreeMargin = account.freeMargin,
                                    liveEquityFlow = liveEquityFlow,
                                    isQuoteStreamingFlow = isQuoteStreamingFlow
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Filled.AccountBalanceWallet,
                            contentDescription = "Manage Exness account",
                            tint = palette.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // 2026 Liquid-Glass Slide to BUY / SELL Bar with morph -> glide -> dock choreography
                val activeDirLabel = if (orderType == OrderExecutionType.MARKET) {
                    selectedDirection
                } else if (orderType == OrderExecutionType.BUY_LIMIT || orderType == OrderExecutionType.BUY_STOP) {
                    "BUY"
                } else {
                    "SELL"
                }
                val isBuyDir = activeDirLabel == "BUY"
                val slidePrimary = if (isBuyDir) TradeFlowColors.EmeraldPrimary else TradeFlowColors.CoralLoss
                val slideBright = if (isBuyDir) TradeFlowColors.EmeraldBright else Color(0xFFF43F5E)
                val slideDeep = if (isBuyDir) TradeFlowColors.EmeraldDeep else Color(0xFFDC2626)
                LiveOrderSubmitPill(
                    activeDirLabel = activeDirLabel,
                    orderType = orderType,
                    lotValue = lotValue,
                    activeSymbol = activeSymbol,
                    exnessReady = exnessReady,
                    emergencyStopActive = state.tradingLock.emergencyStopActive,
                    isSubmittingFallback = state.isSubmittingManualOrder,
                    autoProtectWithHedgeBot = autoProtectWithHedgeBot,
                    primaryColor = slidePrimary,
                    brightColor = slideBright,
                    deepColor = slideDeep,
                    executionPhase = executionPhase,
                    pendingOrderSideFlow = pendingOrderSideFlow,
                    onBoundsChanged = { rect -> sliderBoundsInRoot = rect },
                    onConfirmed = {
                        validateAndSubmit(activeDirLabel)
                        if (executionPhase == TradeExecutionPhase.IDLE && exnessReady) {
                            val liveEntry = liveQuote?.lastPrice?.takeIf { it > 0.0 } ?: entryOverride ?: 0.0
                            pendingDockPosition = LivePosition(
                                symbol = activeSymbol,
                                side = if (isBuyDir) TradeSide.BUY else TradeSide.SELL,
                                volumeLots = lotValue,
                                entryPrice = liveEntry,
                                marginUsedUsd = estimate.estimatedMarginUsd,
                                pnlUsd = 0.0
                            )
                            activeBookTab = 0
                            executionPhase = TradeExecutionPhase.MORPHING_TO_CHIP
                        }
                    }
                )
            }
        }

        // 3. Expandable Advanced Order Options (SL / TP / Pending Order Types / Estimates)
        item(key = "manual_advanced_order_options") {
            val slTpSummary = buildString {
                append(orderType.label)
                if (slValue != null) append(" • SL set")
                if (tpValue != null) append(" • TP set")
            }
            ExpandableSectionCard(
                title = "Stop Loss, Take Profit & Pending",
                subtitle = slTpSummary,
                icon = Icons.Filled.Tune,
                iconTint = DiagnosticCyan,
                expanded = showAdvancedOrderOptions,
                onToggle = { showAdvancedOrderOptions = !showAdvancedOrderOptions },
                badgeText = if (orderType.isPending || slValue != null || tpValue != null) "Active" else "Optional",
                badgeColor = if (orderType.isPending || slValue != null || tpValue != null) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                headerTestTag = "manual_advanced_options_toggle"
            ) {
                Text(
                    text = "Order Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(OrderExecutionType.entries, key = { it.name }) { type ->
                        FilterChip(
                            selected = orderType == type,
                            onClick = {
                                orderType = type
                                validationError = null
                                if (type.isPending && entryPriceText.isBlank() && liveQuote != null) {
                                    entryPriceText = SmartAlertEngine.formatPrice(liveQuote.lastPrice)
                                }
                            },
                            label = { Text(type.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("manual_order_type_${type.name}")
                        )
                    }
                }

                if (orderType.isPending) {
                    OutlinedTextField(
                        value = entryPriceText,
                        onValueChange = { entryPriceText = it },
                        label = { Text("Target Trigger Price") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_entry_price_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = slText,
                        onValueChange = { slText = it },
                        label = { Text("Stop Loss") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_sl_input")
                    )
                    OutlinedTextField(
                        value = tpText,
                        onValueChange = { tpText = it },
                        label = { Text("Take Profit") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("manual_tp_input")
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val advMarginText = if (exnessReady && account.leverage > 0 && estimate.estimatedMarginUsd > 0.0) {
                            "$${String.format(Locale.US, "%.2f", estimate.estimatedMarginUsd)} USD"
                        } else {
                            "--"
                        }
                        KeyValueRow("Estimated Margin", advMarginText, DiagnosticCyan)
                        estimate.estimatedTpPnlUsd?.let {
                            KeyValueRow("Est. P/L at TP", String.format(Locale.US, "%+.2f USD", it), if (it >= 0) BullishEmerald else BearishCrimson)
                        }
                        estimate.estimatedSlPnlUsd?.let {
                            KeyValueRow("Est. P/L at SL", String.format(Locale.US, "%+.2f USD", it), if (it >= 0) BullishEmerald else BearishCrimson)
                        }
                    }
                }
            }
        }

        // 4. Clean Segmented Switcher: Open Trades vs Pending Orders (with rolling odometer counts)
        item(key = "positions_pending_switch") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        onClick = { activeBookTab = 0 },
                        shape = RoundedCornerShape(12.dp),
                        color = if (activeBookTab == 0) TradeFlowColors.EmeraldPrimary else palette.cardSurface,
                        border = if (activeBookTab == 0) null else BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("manual_book_tab_0")
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tint = if (activeBookTab == 0) Color.White else palette.textSecondary
                            Text("Open (", color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            AnimatedRollingNumber(
                                value = state.openBrokerPositions.size.toString(),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = tint
                            )
                            Text(")", color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        onClick = { activeBookTab = 1 },
                        shape = RoundedCornerShape(12.dp),
                        color = if (activeBookTab == 1) TradeFlowColors.EmeraldPrimary else palette.cardSurface,
                        border = if (activeBookTab == 1) null else BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("manual_book_tab_1")
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tint = if (activeBookTab == 1) Color.White else palette.textSecondary
                            Text("Pending (", color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            AnimatedRollingNumber(
                                value = state.pendingBrokerOrders.size.toString(),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = tint
                            )
                            Text(")", color = tint, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                // Invisible anchor marking the exact docking landing slot directly below Open/Pending tabs
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .onGloballyPositioned { coords ->
                            val pos = coords.localToRoot(Offset.Zero)
                            targetSlotBoundsInRoot = Rect(
                                offset = pos,
                                size = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                            )
                        }
                )
                if (activeBookTab == 0 && state.openBrokerPositions.size > 1) {
                    OutlinedButton(
                        onClick = { showCloseAllConfirm = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.8.dp, BearishCrimson.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 42.dp)
                            .testTag("manual_close_all_button")
                    ) {
                        Text(
                            text = "Close All Open Trades (${state.openBrokerPositions.size})",
                            color = BearishCrimson,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        if (activeBookTab == 0) {
            if (state.openBrokerPositions.isEmpty()) {
                item(key = "no_open_positions_empty") {
                    EmptyStateCard(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        title = "No open trades",
                        description = "Slide BUY or SELL above to execute directly through the connected Exness API.",
                        accentColor = BullishEmerald
                    )
                }
            } else {
                items(state.openBrokerPositions, key = { it.id }) { pos ->
                    OpenPositionCard(
                        pos = pos,
                        liveMarksFlow = liveMarksFlow,
                        pendingClosingIdsFlow = pendingClosingIdsFlow,
                        onModifySlTp = { modifyDialogPos = pos },
                        onPartialClose = { partialClosePos = pos },
                        onClose = { onClosePosition(pos.id) }
                    )
                }
            }
        } else {
            if (state.pendingBrokerOrders.isEmpty()) {
                item(key = "no_pending_orders_empty") {
                    EmptyStateCard(
                        icon = Icons.Filled.Schedule,
                        title = "No pending orders",
                        description = "Expand Stop Loss, Take Profit & Pending above to place a Limit or Stop order.",
                        accentColor = GoldAmber
                    )
                }
            } else {
                items(state.pendingBrokerOrders, key = { it.orderId }) { order ->
                    PendingOrderCard(
                        order = order,
                        timeText = timeFmt.format(Instant.ofEpochMilli(order.createdAtEpochMs)),
                        onCancel = { onCancelPendingOrder(order.orderId) }
                    )
                }
            }
        }
        }

        // Shared root overlay: floating glass chip glides along cubic-bezier arc and expands into LivePositionCard
        val dockPos = pendingDockPosition
        val showDockOverlay = dockPos != null &&
            (executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT ||
                executionPhase == TradeExecutionPhase.DOCKING_INTO_CARD) &&
            sliderBoundsInRoot.width > 0f &&
            targetSlotBoundsInRoot.width > 0f
        if (showDockOverlay) {
            val isBuyDock = dockPos.side == TradeSide.BUY
            val dockPrimary = if (isBuyDock) TradeFlowColors.EmeraldPrimary else TradeFlowColors.CoralLoss
            val dockBright = if (isBuyDock) TradeFlowColors.EmeraldBright else Color(0xFFF43F5E)
            val dockDeep = if (isBuyDock) TradeFlowColors.EmeraldDeep else Color(0xFFDC2626)

            val startCenter = sliderBoundsInRoot.center - rootTopLeft
            val targetTopCenter = Offset(
                x = (targetSlotBoundsInRoot.left + targetSlotBoundsInRoot.right) / 2f,
                y = targetSlotBoundsInRoot.top + with(density) { 42.dp.toPx() }
            ) - rootTopLeft
            val p1 = Offset(
                x = startCenter.x + with(density) { 48.dp.toPx() },
                y = startCenter.y + (targetTopCenter.y - startCenter.y) * 0.28f
            )
            val p2 = Offset(
                x = targetTopCenter.x - with(density) { 16.dp.toPx() },
                y = startCenter.y + (targetTopCenter.y - startCenter.y) * 0.78f
            )
            val glideT = glideProgress.value.coerceIn(0f, 1f)
            val expandT = dockExpandProgress.value.coerceIn(0f, 1f)
            val currentCenter = cubicBezierOffset(glideT, startCenter, p1, p2, targetTopCenter)
            val midFlightScale = 1f + sin(glideT * PI).toFloat() * 0.04f
            val chipWidthPx = with(density) { 220.dp.toPx() }
            val fullWidthPx = targetSlotBoundsInRoot.width.coerceAtLeast(chipWidthPx)
            val widthDp = with(density) { (chipWidthPx + (fullWidthPx - chipWidthPx) * expandT).toDp() }
            val heightDp = lerp(48.dp, 74.dp, expandT)

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (currentCenter.x - with(density) { widthDp.toPx() } / 2f).roundToInt(),
                            y = (currentCenter.y - with(density) { heightDp.toPx() } / 2f).roundToInt()
                        )
                    }
                    .width(widthDp)
                    .height(heightDp)
                    .graphicsLayer {
                        val s = if (executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT) midFlightScale else 1f
                        scaleX = s
                        scaleY = s
                        rotationZ = if (executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT) {
                            -sin(glideT * PI).toFloat() * 2.5f
                        } else {
                            0f
                        }
                    }
            ) {
                if (expandT < 0.99f) {
                    FloatingExecutionGlassChip(
                        symbol = dockPos.symbol,
                        label = "${dockPos.side.label} ${dockPos.formattedVolume} ${dockPos.symbol}",
                        cornerRadiusDp = lerp(24.dp, 16.dp, expandT),
                        reducedMotion = reducedMotion,
                        showCheckmark = true,
                        primaryColor = dockPrimary,
                        brightColor = dockBright,
                        deepColor = dockDeep,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = (1f - expandT * 1.15f).coerceIn(0f, 1f) }
                    )
                }
                if (expandT > 0.01f) {
                    LivePositionCard(
                        position = dockPos,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = expandT }
                    )
                }
            }
        }

        TradeConfirmationToast(
            visible = showToast,
            message = lastToastMsg,
            isSuccess = lastToastSuccess,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    // Interactive Liquid-Glass Preview Sandbox (works even before connecting Exness API keys)
    if (showPreviewDialog) {
        Dialog(
            onDismissRequest = { showPreviewDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val previewVm = remember { TradeViewModel(autoStartTicker = true) }
                TradeExecutionRoute(viewModel = previewVm)
                Surface(
                    onClick = { showPreviewDialog = false },
                    shape = CircleShape,
                    color = TradeFlowColors.ExnessNavy.copy(alpha = 0.88f),
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 68.dp)
                        .testTag("close_preview_animation_btn")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close preview",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Close Preview",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }

    // Modify SL / TP Dialog
    modifyDialogPos?.let { pos ->
        var editSl by remember(pos.id) { mutableStateOf(pos.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "") }
        var editTp by remember(pos.id) { mutableStateOf(pos.takeProfit?.let { SmartAlertEngine.formatPrice(it) } ?: "") }
        AlertDialog(
            onDismissRequest = { modifyDialogPos = null },
            title = { Text("Edit SL / TP • ${pos.symbol}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${pos.direction} ${String.format(Locale.US, "%.2f", pos.lotSize)} lots @ ${SmartAlertEngine.formatPrice(pos.entryPrice)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                    OutlinedTextField(
                        value = editSl,
                        onValueChange = { editSl = it },
                        label = { Text("Stop Loss (blank to clear)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editTp,
                        onValueChange = { editTp = it },
                        label = { Text("Take Profit (blank to clear)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onModifyPositionSlTp(
                            pos.id,
                            editSl.trim().toDoubleOrNull()?.takeIf { it > 0.0 },
                            editTp.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
                        )
                        modifyDialogPos = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { modifyDialogPos = null }) { Text("Cancel") }
            }
        )
    }

    // Partial Close Dialog
    partialClosePos?.let { pos ->
        var closeLotText by remember(pos.id) {
            mutableStateOf(String.format(Locale.US, "%.2f", (pos.lotSize / 2.0).coerceAtLeast(0.01)))
        }
        AlertDialog(
            onDismissRequest = { partialClosePos = null },
            title = { Text("Partial Close • ${pos.symbol}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Open size: ${String.format(Locale.US, "%.2f", pos.lotSize)} lots",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = closeLotText,
                        onValueChange = { closeLotText = it },
                        label = { Text("Lots to close") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val lot = closeLotText.toDoubleOrNull() ?: 0.0
                        if (lot >= 0.01) onPartialClosePosition(pos.id, lot)
                        partialClosePos = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Close Partial")
                }
            },
            dismissButton = {
                TextButton(onClick = { partialClosePos = null }) { Text("Cancel") }
            }
        )
    }

    if (showCloseAllConfirm) {
        AlertDialog(
            onDismissRequest = { showCloseAllConfirm = false },
            title = { Text("Close All Open Trades?") },
            text = {
                Text("This will close all ${state.openBrokerPositions.size} open position(s) at live market prices.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCloseAllConfirm = false
                        onCloseAllPositions()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson, contentColor = OnBearishCrimson),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Close All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloseAllConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showWatchlistPicker) {
        WatchlistPickerDialog(
            instruments = state.marketInstruments,
            activeSymbol = activeSymbol,
            onSelectSymbol = { sym ->
                onSelectChartSymbol(sym)
                showWatchlistPicker = false
            },
            onToggleFavorite = onToggleFavorite,
            onDismiss = { showWatchlistPicker = false }
        )
    }
}

@Composable
private fun CompactStatItem(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    alignEnd: Boolean = false
) {
    Column(
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

private fun resolveLiveBidAskAndSpread(
    activeSymbol: String,
    exnessQuotes: Map<String, ExnessQuote>?,
    chartQuotes: Map<String, LiveQuoteTick>?,
    fallbackBid: Double?,
    fallbackAsk: Double?,
    fallbackSpreadPts: Double?
): Triple<Double?, Double?, Double?> {
    val upper = activeSymbol.trim().uppercase(Locale.US)
    val exMatch = exnessQuotes?.get(upper)
        ?: exnessQuotes?.entries?.firstOrNull { InstrumentSymbolResolver.isSameInstrument(it.key, upper) }?.value
    if (exMatch != null && exMatch.bidDouble > 0.0 && exMatch.askDouble > 0.0) {
        val sp = exMatch.spreadPoints.toDoubleOrNull()
        return Triple(exMatch.bidDouble, exMatch.askDouble, sp ?: fallbackSpreadPts)
    }
    val chartMatch = chartQuotes?.get(upper)
        ?: chartQuotes?.entries?.firstOrNull { InstrumentSymbolResolver.isSameInstrument(it.key, upper) }?.value
    if (chartMatch != null && chartMatch.bid > 0.0 && chartMatch.ask > 0.0) {
        val pt = MarginCalculator.pointSize(upper, (chartMatch.bid + chartMatch.ask) / 2.0)
        val sp = if (pt > 0.0) ((chartMatch.ask - chartMatch.bid) / pt).coerceAtLeast(0.0) else fallbackSpreadPts
        return Triple(chartMatch.bid, chartMatch.ask, sp)
    }
    return Triple(fallbackBid, fallbackAsk, fallbackSpreadPts)
}

@Composable
private fun LiveSpreadBadgeLeaf(
    activeSymbol: String,
    fallbackSpreadPts: Double?,
    exnessLiveQuotesFlow: StateFlow<Map<String, ExnessQuote>>?,
    liveChartQuotesFlow: StateFlow<Map<String, LiveQuoteTick>>?
) {
    val palette = SideCandleTheme.palette
    val exMap = exnessLiveQuotesFlow?.collectAsStateWithLifecycle()?.value
    val chartMap = liveChartQuotesFlow?.collectAsStateWithLifecycle()?.value
    val (_, _, spreadPts) = resolveLiveBidAskAndSpread(
        activeSymbol = activeSymbol,
        exnessQuotes = exMap,
        chartQuotes = chartMap,
        fallbackBid = null,
        fallbackAsk = null,
        fallbackSpreadPts = fallbackSpreadPts
    )
    StatusBadge(
        label = spreadPts?.let { "${String.format(Locale.US, "%.1f", it)} pts" } ?: "Live",
        containerColor = palette.cardSurface,
        contentColor = palette.textSecondary,
        borderColor = palette.hairline
    )
}

@Composable
private fun LiveBidAskStripLeaf(
    activeSymbol: String,
    selectedDirection: String,
    fallbackBid: Double?,
    fallbackAsk: Double?,
    exnessLiveQuotesFlow: StateFlow<Map<String, ExnessQuote>>?,
    liveChartQuotesFlow: StateFlow<Map<String, LiveQuoteTick>>?,
    onSelectDirection: (String) -> Unit
) {
    val palette = SideCandleTheme.palette
    val exMap = exnessLiveQuotesFlow?.collectAsStateWithLifecycle()?.value
    val chartMap = liveChartQuotesFlow?.collectAsStateWithLifecycle()?.value
    val (bid, ask, _) = resolveLiveBidAskAndSpread(
        activeSymbol = activeSymbol,
        exnessQuotes = exMap,
        chartQuotes = chartMap,
        fallbackBid = fallbackBid,
        fallbackAsk = fallbackAsk,
        fallbackSpreadPts = null
    )
    val bidFlash = rememberPriceFlash(bid)
    val askFlash = rememberPriceFlash(ask)

    Surface(
        shape = CircleShape,
        color = palette.inputSurface,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val sellSelected = selectedDirection == "SELL"
            val sellSelectedBg = if (palette.isDark) Color(0xFF7F1D1D) else palette.coral
            val sellSelectedFg = if (palette.isDark) Color(0xFFFECACA) else Color.White
            Surface(
                onClick = { onSelectDirection("SELL") },
                shape = CircleShape,
                color = if (sellSelected) sellSelectedBg else Color.Transparent,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .testTag("manual_direction_sell_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            onDrawBehind {
                                val a = bidFlash.alpha.value
                                if (!sellSelected && a > 0.01f) {
                                    val tint = if (bidFlash.isUptick.value) palette.emerald else palette.coral
                                    drawRect(color = tint, alpha = a * 0.16f)
                                }
                            }
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "SELL  ",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (sellSelected) sellSelectedFg else palette.textSecondary
                    )
                    OdometerText(
                        text = bid?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                        color = if (sellSelected) sellSelectedFg else palette.coral
                    )
                }
            }

            val buySelected = selectedDirection == "BUY"
            val buySelectedBg = if (palette.isDark) Color(0xFF064E3B) else palette.emerald
            val buySelectedFg = if (palette.isDark) Color(0xFFA7F3D0) else Color.White
            Surface(
                onClick = { onSelectDirection("BUY") },
                shape = CircleShape,
                color = if (buySelected) buySelectedBg else Color.Transparent,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .testTag("manual_direction_buy_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            onDrawBehind {
                                val a = askFlash.alpha.value
                                if (!buySelected && a > 0.01f) {
                                    val tint = if (askFlash.isUptick.value) palette.emerald else palette.coral
                                    drawRect(color = tint, alpha = a * 0.16f)
                                }
                            }
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "BUY  ",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (buySelected) buySelectedFg else palette.textSecondary
                    )
                    OdometerText(
                        text = ask?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                        color = if (buySelected) buySelectedFg else palette.emerald
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveAccountFreeMarginLine(
    exnessReady: Boolean,
    exnessModeBadge: String,
    fallbackFreeMargin: Double,
    liveEquityFlow: StateFlow<LiveEquityOverlay?>?,
    isQuoteStreamingFlow: StateFlow<Boolean>?
) {
    val palette = SideCandleTheme.palette
    val overlay = liveEquityFlow?.collectAsStateWithLifecycle()?.value
    val isStreaming = isQuoteStreamingFlow?.collectAsStateWithLifecycle()?.value == true
    val freeMargin = overlay?.freeMargin ?: fallbackFreeMargin
    val streamTag = if (exnessReady && isStreaming) " · WS Live" else ""
    if (exnessReady) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$exnessModeBadge$streamTag · Free ",
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = palette.textSecondary,
                maxLines = 1
            )
            AnimatedRollingNumber(
                value = "$${String.format(Locale.US, "%,.2f", freeMargin)}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary
            )
        }
    } else {
        Text(
            text = "Tap to open Settings → Exness Connection",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = palette.coral
        )
    }
}

@Composable
private fun LiveOrderSubmitPill(
    activeDirLabel: String,
    orderType: OrderExecutionType,
    lotValue: Double,
    activeSymbol: String,
    exnessReady: Boolean,
    emergencyStopActive: Boolean,
    isSubmittingFallback: Boolean,
    autoProtectWithHedgeBot: Boolean,
    primaryColor: Color,
    brightColor: Color,
    deepColor: Color,
    executionPhase: TradeExecutionPhase,
    pendingOrderSideFlow: StateFlow<String?>?,
    onBoundsChanged: (Rect) -> Unit,
    onConfirmed: () -> Unit
) {
    val pendingSide = pendingOrderSideFlow?.collectAsStateWithLifecycle()?.value
    val isSubmitting = isSubmittingFallback || pendingSide != null
    val isBuyDir = activeDirLabel == "BUY"
    val formattedLots = String.format(Locale.US, "%.2f", lotValue)
    val slideLabel = when {
        !exnessReady -> "Connect Exness in Settings to Trade"
        pendingSide != null -> "Submitting $pendingSide…"
        isSubmittingFallback -> "Submitting Order…"
        orderType == OrderExecutionType.MARKET -> "Slide to $activeDirLabel $formattedLots $activeSymbol"
        else -> "Slide to $activeDirLabel (${orderType.label})"
    }
    val chipLabel = if (autoProtectWithHedgeBot && orderType == OrderExecutionType.MARKET) {
        "PROTECTED $activeDirLabel $formattedLots"
    } else {
        "$activeDirLabel $formattedLots $activeSymbol"
    }
    LiquidSlideToTradeButton(
        label = slideLabel,
        chipLabel = chipLabel,
        symbol = activeSymbol,
        executionPhase = executionPhase,
        enabled = exnessReady && !isSubmitting && !emergencyStopActive,
        primaryColor = primaryColor,
        brightColor = brightColor,
        deepColor = deepColor,
        onBoundsChanged = onBoundsChanged,
        onConfirmed = onConfirmed,
        modifier = Modifier.testTag(if (isBuyDir) "manual_buy_button" else "manual_sell_button")
    )
}

@Composable
private fun OpenPositionCard(
    pos: BrokerPositionEntity,
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>? = null,
    pendingClosingIdsFlow: StateFlow<Set<Long>>? = null,
    onModifySlTp: () -> Unit,
    onPartialClose: () -> Unit,
    onClose: () -> Unit
) {
    val isBuy = pos.direction.equals("BUY", ignoreCase = true)
    val marksMap = liveMarksFlow?.collectAsStateWithLifecycle()?.value
    val liveMark = marksMap?.get(pos.id)
    val currentPrice = liveMark?.currentPrice ?: pos.currentPrice
    val floatingPnlUsd = liveMark?.floatingPnlUsd ?: pos.floatingPnlUsd
    val isPendingClose = pendingClosingIdsFlow?.collectAsStateWithLifecycle()?.value?.contains(pos.id) == true
    val pnlColor by animateColorAsState(
        targetValue = when {
            floatingPnlUsd > 0.0 -> TradeFlowColors.EmeraldPrimary
            floatingPnlUsd < 0.0 -> TradeFlowColors.CoralLoss
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "open_pos_pnl_color"
    )
    val borderCol = when {
        isPendingClose -> GoldAmber.copy(alpha = 0.55f)
        floatingPnlUsd > 0.0 -> TradeFlowColors.EmeraldPrimary.copy(alpha = 0.35f)
        floatingPnlUsd < 0.0 -> TradeFlowColors.CoralLoss.copy(alpha = 0.35f)
        else -> TradeFlowColors.BorderLight
    }
    TerminalCard(
        borderColor = borderCol
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(40.dp)
                ) {
                    CryptoIcon(symbol = pos.symbol, size = 34.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 2.dp, y = 2.dp)
                            .border(1.5.dp, Color.White, RoundedCornerShape(5.dp))
                            .background(Color.White, RoundedCornerShape(5.dp))
                    ) {
                        ExnessBadge(size = 16.dp, cornerRadius = 4.dp)
                    }
                }
                Column {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${pos.symbol} ·",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isPendingClose) "CLOSING…" else "${pos.direction} ${String.format(Locale.US, "%.2f", pos.lotSize)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = when {
                                isPendingClose -> GoldAmber
                                isBuy -> TradeFlowColors.EmeraldPrimary
                                else -> TradeFlowColors.CoralLoss
                            }
                        )
                    }
                    Text(
                        text = "Entry: ${SmartAlertEngine.formatPrice(pos.entryPrice)} → ${SmartAlertEngine.formatPrice(currentPrice)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!isPendingClose) {
                    PulsingLiveDot(label = "LIVE", showPill = true)
                } else {
                    StatusBadge(
                        label = "CLOSING",
                        containerColor = GoldAmberContainer,
                        contentColor = GoldAmber
                    )
                }
                AnimatedRollingNumber(
                    value = formatSignedCurrency(floatingPnlUsd),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = pnlColor
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SL ${pos.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}  •  TP ${pos.takeProfit?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = pos.strategyName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onModifySlTp,
                enabled = !isPendingClose,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .testTag("manual_pos_modify_${pos.id}")
            ) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit SL/TP", modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("SL/TP", style = MaterialTheme.typography.labelSmall)
            }
            if (pos.lotSize >= 0.02) {
                OutlinedButton(
                    onClick = onPartialClose,
                    enabled = !isPendingClose,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("manual_pos_partial_${pos.id}")
                ) {
                    Text("Partial", style = MaterialTheme.typography.labelSmall)
                }
            }
            Button(
                onClick = onClose,
                enabled = !isPendingClose,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BearishCrimson,
                    contentColor = OnBearishCrimson,
                    disabledContainerColor = BearishCrimson.copy(alpha = 0.55f),
                    disabledContentColor = OnBearishCrimson.copy(alpha = 0.9f)
                ),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .testTag("manual_pos_close_${pos.id}")
            ) {
                if (isPendingClose) {
                    CircularProgressIndicator(
                        strokeWidth = 1.8.dp,
                        color = OnBearishCrimson,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Closing…", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                } else {
                    Text("Close", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PendingOrderCard(
    order: BrokerPendingOrder,
    timeText: String,
    onCancel: () -> Unit
) {
    val isBuy = order.direction.equals("BUY", ignoreCase = true)
    TerminalCard(borderColor = GoldAmber.copy(alpha = 0.45f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = order.orderType.label,
                        containerColor = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                        contentColor = if (isBuy) BullishEmerald else BearishCrimson
                    )
                    Text(
                        text = "${order.symbol} • ${String.format(Locale.US, "%.2f", order.lotSize)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Trigger @ ${SmartAlertEngine.formatPrice(order.entryPrice)} • $timeText",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.8.dp, BearishCrimson.copy(alpha = 0.65f)),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag("cancel_pending_${order.orderId}")
            ) {
                Icon(Icons.Filled.Cancel, contentDescription = "Cancel", tint = BearishCrimson, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cancel", color = BearishCrimson, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
