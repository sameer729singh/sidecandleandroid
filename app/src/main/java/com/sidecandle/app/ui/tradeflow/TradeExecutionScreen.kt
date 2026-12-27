package com.sidecandle.app.ui.tradeflow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Evaluates a cubic Bezier curve at parameter [t] in `0f..1f`.
 * Used for the detached floating glass chip's parabolic glide into the Open positions slot.
 */
internal fun cubicBezierOffset(
    t: Float,
    p0: Offset,
    p1: Offset,
    p2: Offset,
    p3: Offset
): Offset {
    val u = 1f - t
    val tt = t * t
    val uu = u * u
    val uuu = uu * u
    val ttt = tt * t
    val x = uuu * p0.x + 3f * uu * t * p1.x + 3f * u * tt * p2.x + ttt * p3.x
    val y = uuu * p0.y + 3f * uu * t * p1.y + 3f * u * tt * p2.y + ttt * p3.y
    return Offset(x, y)
}

/**
 * Stateful entry point wired to [TradeViewModel] using lifecycle-aware state collection.
 */
@Composable
fun TradeExecutionRoute(
    viewModel: TradeViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    DisposableEffect(viewModel) {
        onDispose {
            viewModel.cancelPendingExecution()
        }
    }

    TradeExecutionScreen(
        state = state,
        onStepVolume = viewModel::stepVolume,
        onSelectVolume = viewModel::setVolume,
        onToggleHedgeBot = viewModel::toggleHedgeBot,
        onToggleStopLossExpanded = viewModel::toggleStopLossExpanded,
        onStopLossChange = viewModel::updateStopLoss,
        onTakeProfitChange = viewModel::updateTakeProfit,
        onSelectTab = viewModel::selectTab,
        onRefreshBalance = viewModel::refreshMockBalance,
        onConfirmSlide = { viewModel.beginTradeExecution() },
        onAdvancePhase = viewModel::advanceExecutionPhase,
        onCommitDock = viewModel::commitDockedPosition,
        onPositionClick = { /* Hook for SL/TP or close position sheet */ },
        modifier = modifier
    )
}

/**
 * Complete, production-ready Material 3 trade execution screen with:
 * 1. Reusable crisp vector logos (`CryptoIcon`, `ExnessBadge`, `PulsingLiveDot`) and tabular numerals.
 * 2. Mechanical odometer `AnimatedRollingNumber` on Open tab counter, header balance, Exness Free
 *    margin, and live position P&L.
 * 3. `LiquidSlideToTradeButton` with specular top rim, 2.4s shimmer, magnetic thumb, and emerald trail.
 * 4. Shared root `Box` overlay orchestrating:
 *    - 0ms–220ms: Morph slider pill -> floating frosted emerald glass chip (animated checkmark + BTC icon)
 *    - 220ms–580ms: Cubic-bezier glide downward to top slot of Open positions list (1.04f mid-flight scale)
 *    - 580ms–820ms: Seamless expand/settle into white `LivePositionCard`
 *    - Simultaneous balance/free margin/Open(N) roll & slider re-expansion back to idle
 */
@Composable
fun TradeExecutionScreen(
    state: TradeUiState,
    onStepVolume: (Double) -> Unit,
    onSelectVolume: (Double) -> Unit,
    onToggleHedgeBot: (Boolean) -> Unit,
    onToggleStopLossExpanded: () -> Unit,
    onStopLossChange: (String) -> Unit,
    onTakeProfitChange: (String) -> Unit,
    onSelectTab: (Int) -> Unit,
    onRefreshBalance: () -> Unit,
    onConfirmSlide: () -> Unit,
    onAdvancePhase: (TradeExecutionPhase) -> Unit,
    onCommitDock: () -> Unit,
    onPositionClick: (LivePosition) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()
    val scrollState = rememberScrollState()

    var rootTopLeft by remember { mutableStateOf(Offset.Zero) }
    var sliderBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    var targetSlotBoundsInRoot by remember { mutableStateOf(Rect.Zero) }

    val glideProgress = remember { Animatable(0f) }
    val dockExpandProgress = remember { Animatable(0f) }

    // Orchestrates the 3-stage liquid-glass morph -> glide -> dock sequence
    LaunchedEffect(state.executionPhase, state.pendingDockPosition?.id, reducedMotion) {
        val pending = state.pendingDockPosition
        when (state.executionPhase) {
            TradeExecutionPhase.IDLE -> {
                glideProgress.snapTo(0f)
                dockExpandProgress.snapTo(0f)
            }

            TradeExecutionPhase.MORPHING_TO_CHIP -> {
                if (pending == null) {
                    onAdvancePhase(TradeExecutionPhase.IDLE)
                    return@LaunchedEffect
                }
                if (reducedMotion) {
                    onCommitDock()
                    return@LaunchedEffect
                }
                glideProgress.snapTo(0f)
                dockExpandProgress.snapTo(0f)
                // 0ms – 220ms: allow in-place glass chip morph & checkmark draw-on to complete
                delay(220L)
                onAdvancePhase(TradeExecutionPhase.GLIDING_TO_SLOT)
            }

            TradeExecutionPhase.GLIDING_TO_SLOT -> {
                // 220ms – 580ms (360ms): cubic-bezier glide from slider down to Open positions top slot
                glideProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 360,
                        easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
                    )
                )
                onAdvancePhase(TradeExecutionPhase.DOCKING_INTO_CARD)
            }

            TradeExecutionPhase.DOCKING_INTO_CARD -> {
                // 580ms – 820ms (240ms): expand chip into full-width white LivePositionCard
                dockExpandProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.80f,
                        stiffness = Spring.StiffnessMedium
                    )
                )
                // Simultaneous commit: rolls Open (0)->(1), rolls balances down, re-expands slider
                onCommitDock()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TradeFlowColors.SurfaceScreen)
            .onGloballyPositioned { coords ->
                rootTopLeft = coords.localToRoot(Offset.Zero)
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Top Header: Brand icon + "Trade" | EXNESS LIVE pill + rolling balance + refresh
            TradeTopBar(
                balanceFormatted = state.formattedHeaderBalance,
                isLive = state.isLiveConnected,
                onRefresh = onRefreshBalance
            )

            // Main scrollable trade content
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Volume Stepper Card
                VolumeSelectorCard(
                    volumeFormatted = state.formattedVolume,
                    baseAsset = state.baseAsset,
                    marginFormatted = state.formattedMargin,
                    presets = state.lotPresets,
                    selectedLots = state.volumeLots,
                    onDecrement = { onStepVolume(-0.01) },
                    onIncrement = { onStepVolume(0.01) },
                    onSelectPreset = onSelectVolume
                )

                // Auto-Protect with HedgeBot toggle card
                HedgeBotProtectCard(
                    checked = state.autoProtectHedgeBot,
                    onCheckedChange = onToggleHedgeBot
                )

                // Exness Account card with navy EX badge & rolling Free margin
                ExnessAccountSummaryCard(
                    accountLabel = state.accountLabel,
                    subtitle = state.accountSubtitle,
                    freeMarginFormatted = state.formattedFreeMargin
                )

                // 2026 Liquid-Glass Slide-to-Buy Pill Button
                LiquidSlideToTradeButton(
                    label = state.slideLabel,
                    chipLabel = state.chipLabel,
                    symbol = state.symbol,
                    executionPhase = state.executionPhase,
                    onConfirmed = onConfirmSlide,
                    onBoundsChanged = { rect -> sliderBoundsInRoot = rect }
                )

                // Expandable Stop Loss, Take Profit Card
                OptionalSlTpCard(
                    expanded = state.isStopLossExpanded,
                    stopLoss = state.stopLossInput,
                    takeProfit = state.takeProfitInput,
                    onToggle = onToggleStopLossExpanded,
                    onStopLossChange = onStopLossChange,
                    onTakeProfitChange = onTakeProfitChange
                )

                // Open (N) / Pending (0) Tab Row
                PositionsTabRow(
                    selectedTab = state.selectedTab,
                    openCount = state.openPositions.size,
                    pendingCount = state.pendingCount,
                    onSelectTab = onSelectTab
                )

                // Top-slot anchor for slider-to-position docking animation
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            val pos = coords.localToRoot(Offset.Zero)
                            targetSlotBoundsInRoot = Rect(
                                offset = pos,
                                size = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                            )
                        }
                ) {
                    if (state.selectedTab == 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Reserve subtle slot height while a new card is gliding/docking
                            val showDockingSpacer = state.executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT ||
                                state.executionPhase == TradeExecutionPhase.DOCKING_INTO_CARD
                            AnimatedVisibility(
                                visible = showDockingSpacer && state.openPositions.isEmpty(),
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Spacer(modifier = Modifier.height(74.dp))
                            }

                            if (state.openPositions.isEmpty() && !showDockingSpacer) {
                                EmptyPositionsPlaceholder(text = "Slide BUY above to open a live position")
                            } else {
                                state.openPositions.forEach { position ->
                                    LivePositionCard(
                                        position = position,
                                        onClick = { onPositionClick(position) }
                                    )
                                }
                            }
                        }
                    } else {
                        EmptyPositionsPlaceholder(text = "No pending orders")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }

            // Bottom Navigation Chrome matching mockup
            TradeBottomBar()
        }

        // Shared Root Overlay Layer: detached gliding glass chip -> expanding LivePositionCard
        val pendingPosition = state.pendingDockPosition
        val showOverlay = pendingPosition != null &&
            (state.executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT ||
                state.executionPhase == TradeExecutionPhase.DOCKING_INTO_CARD) &&
            sliderBoundsInRoot.width > 0f &&
            targetSlotBoundsInRoot.width > 0f

        if (showOverlay) {
            val startCenter = sliderBoundsInRoot.center - rootTopLeft
            val targetTopCenter = Offset(
                x = (targetSlotBoundsInRoot.left + targetSlotBoundsInRoot.right) / 2f,
                y = targetSlotBoundsInRoot.top + with(density) { 38.dp.toPx() }
            ) - rootTopLeft

            // Control points bend subtly right-then-down for a natural magnetic arc
            val p1 = Offset(
                x = startCenter.x + with(density) { 54.dp.toPx() },
                y = startCenter.y + (targetTopCenter.y - startCenter.y) * 0.28f
            )
            val p2 = Offset(
                x = targetTopCenter.x - with(density) { 18.dp.toPx() },
                y = startCenter.y + (targetTopCenter.y - startCenter.y) * 0.78f
            )

            val glideT = glideProgress.value.coerceIn(0f, 1f)
            val expandT = dockExpandProgress.value.coerceIn(0f, 1f)
            val currentCenter = cubicBezierOffset(glideT, startCenter, p1, p2, targetTopCenter)
            val midFlightScale = 1f + sin(glideT * PI).toFloat() * 0.04f
            val horizontalWidthDp = with(density) {
                val chipWidthPx = 220.dp.toPx()
                val fullWidthPx = targetSlotBoundsInRoot.width.coerceAtLeast(chipWidthPx)
                (chipWidthPx + (fullWidthPx - chipWidthPx) * expandT).toDp()
            }
            val overlayHeightDp = lerp(48.dp, 74.dp, expandT)

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset {
                        val widthPx = with(density) { horizontalWidthDp.toPx() }
                        val heightPx = with(density) { overlayHeightDp.toPx() }
                        IntOffset(
                            x = (currentCenter.x - widthPx / 2f).roundToInt(),
                            y = (currentCenter.y - heightPx / 2f).roundToInt()
                        )
                    }
                    .width(horizontalWidthDp)
                    .height(overlayHeightDp)
                    .graphicsLayer {
                        val s = if (state.executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT) midFlightScale else 1f
                        scaleX = s
                        scaleY = s
                        // Subtle tilt mid-flight that settles flat on arrival
                        rotationZ = if (state.executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT) {
                            -sin(glideT * PI).toFloat() * 2.5f
                        } else {
                            0f
                        }
                    }
            ) {
                // Phase 2 -> Phase 3 seamless crossfade from frosted emerald chip into white LivePositionCard
                if (expandT < 0.99f) {
                    FloatingExecutionGlassChip(
                        symbol = pendingPosition.symbol,
                        label = "${pendingPosition.side.label} ${pendingPosition.formattedVolume} ${pendingPosition.symbol}",
                        cornerRadiusDp = lerp(24.dp, 16.dp, expandT),
                        reducedMotion = reducedMotion,
                        showCheckmark = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = (1f - expandT * 1.15f).coerceIn(0f, 1f) }
                    )
                }
                if (expandT > 0.01f) {
                    LivePositionCard(
                        position = pendingPosition,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = expandT }
                    )
                }
            }
        }
    }
}

@Composable
private fun TradeTopBar(
    balanceFormatted: String,
    isLive: Boolean,
    onRefresh: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Compact dual-candle Side Candle brand glyph
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .background(Color.White, CircleShape)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(14.dp)
                            .background(TradeFlowColors.EmeraldPrimary, RoundedCornerShape(2.dp))
                    )
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(10.dp)
                            .offset(y = 2.dp)
                            .background(TradeFlowColors.CoralLoss, RoundedCornerShape(2.dp))
                    )
                }
            }
            Text(
                text = "Trade",
                color = TradeFlowColors.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = TradeFlowColors.ExnessPillBg,
                border = BorderStroke(0.8.dp, TradeFlowColors.ExnessPillText.copy(alpha = 0.2f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                if (isLive) TradeFlowColors.ExnessPillText else TradeFlowColors.TextMuted,
                                CircleShape
                            )
                    )
                    Text(
                        text = if (isLive) "EXNESS LIVE" else "OFFLINE",
                        color = TradeFlowColors.ExnessPillText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.3.sp
                    )
                }
            }

            AnimatedRollingNumber(
                value = balanceFormatted,
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = TradeFlowColors.TextPrimary
            )

            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Refresh balance",
                    tint = TradeFlowColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun VolumeSelectorCard(
    volumeFormatted: String,
    baseAsset: String,
    marginFormatted: String,
    presets: List<Double>,
    selectedLots: Double,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onSelectPreset: (Double) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = TradeFlowColors.SurfaceCard,
        border = BorderStroke(1.dp, TradeFlowColors.BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(TradeFlowColors.SurfaceInput)
                    .padding(horizontal = 4.dp)
            ) {
                IconButton(
                    onClick = onDecrement,
                    modifier = Modifier
                        .size(42.dp)
                        .background(Color.White, RoundedCornerShape(10.dp))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease lot size",
                        tint = TradeFlowColors.TextPrimary
                    )
                }

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AnimatedRollingNumber(
                        value = volumeFormatted,
                        style = TextStyle(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = TradeFlowColors.TextPrimary
                    )
                    Text(
                        text = baseAsset,
                        color = TradeFlowColors.TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                IconButton(
                    onClick = onIncrement,
                    modifier = Modifier
                        .size(42.dp)
                        .background(Color.White, RoundedCornerShape(10.dp))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase lot size",
                        tint = TradeFlowColors.TextPrimary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Est. Margin ",
                    color = TradeFlowColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                AnimatedRollingNumber(
                    value = marginFormatted,
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = TradeFlowColors.TextPrimary
                )
                Text(
                    text = " · Market Execution",
                    color = TradeFlowColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                presets.forEach { preset ->
                    val selected = kotlin.math.abs(selectedLots - preset) < 0.001
                    Surface(
                        onClick = { onSelectPreset(preset) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) TradeFlowColors.EmeraldSoftBg else TradeFlowColors.SurfaceInput,
                        border = BorderStroke(
                            width = if (selected) 1.2.dp else 0.8.dp,
                            color = if (selected) TradeFlowColors.EmeraldPrimary else TradeFlowColors.BorderLight
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = formatLots(preset),
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) TradeFlowColors.EmeraldPrimary else TradeFlowColors.TextSecondary
                                ).tabularNums()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HedgeBotProtectCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TradeFlowColors.SurfaceCard,
        border = BorderStroke(1.dp, TradeFlowColors.BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .background(TradeFlowColors.ExnessPillBg, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = TradeFlowColors.ExnessPillText,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto-Protect with HedgeBot",
                    color = TradeFlowColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Links this manual trade as Leg 1",
                    color = TradeFlowColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = TradeFlowColors.EmeraldPrimary,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0xFFCBD5E1),
                    uncheckedBorderColor = Color.Transparent
                )
            )
        }
    }
}

@Composable
private fun ExnessAccountSummaryCard(
    accountLabel: String,
    subtitle: String,
    freeMarginFormatted: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TradeFlowColors.SurfaceCard,
        border = BorderStroke(1.dp, TradeFlowColors.BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            ExnessBadge(size = 32.dp, cornerRadius = 8.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = accountLabel,
                    color = TradeFlowColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    Text(
                        text = "$subtitle · Free ",
                        color = TradeFlowColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                    AnimatedRollingNumber(
                        value = freeMarginFormatted,
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = TradeFlowColors.TextPrimary
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.AccountBalanceWallet,
                contentDescription = null,
                tint = TradeFlowColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun OptionalSlTpCard(
    expanded: Boolean,
    stopLoss: String,
    takeProfit: String,
    onToggle: () -> Unit,
    onStopLossChange: (String) -> Unit,
    onTakeProfitChange: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TradeFlowColors.SurfaceCard,
        border = BorderStroke(1.dp, TradeFlowColors.BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .background(TradeFlowColors.SurfaceInput, RoundedCornerShape(8.dp))
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = TradeFlowColors.ExnessPillText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stop Loss, Take Profit",
                        color = TradeFlowColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Market Execution",
                        color = TradeFlowColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = TradeFlowColors.SurfaceInput
                ) {
                    Text(
                        text = "Optional",
                        color = TradeFlowColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Toggle SL/TP",
                    tint = TradeFlowColors.TextSecondary
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                ) {
                    HorizontalDivider(color = TradeFlowColors.BorderLight)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = stopLoss,
                            onValueChange = onStopLossChange,
                            label = { Text("Stop Loss") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = takeProfit,
                            onValueChange = onTakeProfitChange,
                            label = { Text("Take Profit") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionsTabRow(
    selectedTab: Int,
    openCount: Int,
    pendingCount: Int,
    onSelectTab: (Int) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
    ) {
        Surface(
            onClick = { onSelectTab(0) },
            shape = RoundedCornerShape(12.dp),
            color = if (selectedTab == 0) TradeFlowColors.EmeraldPrimary else TradeFlowColors.SurfaceCard,
            border = if (selectedTab == 0) null else BorderStroke(1.dp, TradeFlowColors.BorderLight),
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val contentColor = if (selectedTab == 0) Color.White else TradeFlowColors.TextSecondary
                Text(
                    text = "Open (",
                    color = contentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                AnimatedRollingNumber(
                    value = openCount.toString(),
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = contentColor
                )
                Text(
                    text = ")",
                    color = contentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Surface(
            onClick = { onSelectTab(1) },
            shape = RoundedCornerShape(12.dp),
            color = if (selectedTab == 1) TradeFlowColors.EmeraldPrimary else TradeFlowColors.SurfaceCard,
            border = if (selectedTab == 1) null else BorderStroke(1.dp, TradeFlowColors.BorderLight),
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val contentColor = if (selectedTab == 1) Color.White else TradeFlowColors.TextSecondary
                Text(
                    text = "Pending (",
                    color = contentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                AnimatedRollingNumber(
                    value = pendingCount.toString(),
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = contentColor
                )
                Text(
                    text = ")",
                    color = contentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun EmptyPositionsPlaceholder(text: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TradeFlowColors.SurfaceCard.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, TradeFlowColors.BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            color = TradeFlowColors.TextMuted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 22.dp, horizontal = 16.dp)
        )
    }
}

@Composable
private fun TradeBottomBar() {
    Surface(
        color = TradeFlowColors.SurfaceCard,
        border = BorderStroke(0.5.dp, TradeFlowColors.BorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                BottomNavItem(icon = Icons.Outlined.Home, label = "Home", selected = false)
                BottomNavItem(icon = Icons.Outlined.CandlestickChart, label = "Chart", selected = false)
                BottomNavItem(icon = Icons.Outlined.SwapHoriz, label = "Trade", selected = true)
                BottomNavItem(icon = Icons.Outlined.WorkOutline, label = "Open", selected = false)
                BottomNavItem(icon = Icons.Outlined.SmartToy, label = "Bots", selected = false)
            }
            Text(
                text = "Slide BUY or SELL above to execute directly",
                color = TradeFlowColors.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun BottomNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.width(60.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .background(
                    if (selected) TradeFlowColors.ExnessPillBg else Color.Transparent,
                    CircleShape
                )
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) TradeFlowColors.ExnessPillText else TradeFlowColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = label,
            color = if (selected) TradeFlowColors.ExnessPillText else TradeFlowColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/**
 * Interactive preview — run in Android Studio Interactive Preview to slide BUY, watch the
 * glass chip morph/glide/dock, and see live odometer P&L & balances roll smoothly.
 */
@Preview(showBackground = true, showSystemUi = true, name = "Trade Execution Flow - Interactive")
@Composable
fun TradeExecutionScreenPreview() {
    MaterialTheme {
        val viewModel = remember { TradeViewModel(autoStartTicker = true) }
        TradeExecutionRoute(viewModel = viewModel)
    }
}

@Preview(showBackground = true, showSystemUi = true, name = "Trade Execution Flow - Docked Live Position")
@Composable
fun TradeExecutionScreenDockedPreview() {
    MaterialTheme {
        val samplePosition = LivePosition(
            symbol = "BTCUSDT",
            side = TradeSide.BUY,
            volumeLots = 0.10,
            entryPrice = 97_973.00,
            marginUsedUsd = 2.46,
            pnlUsd = 1.85
        )
        TradeExecutionScreen(
            state = TradeUiState(
                headerBalanceUsd = 9_794.54,
                exnessFreeMarginUsd = 9_794.84,
                openPositions = listOf(samplePosition)
            ),
            onStepVolume = {},
            onSelectVolume = {},
            onToggleHedgeBot = {},
            onToggleStopLossExpanded = {},
            onStopLossChange = {},
            onTakeProfitChange = {},
            onSelectTab = {},
            onRefreshBalance = {},
            onConfirmSlide = {},
            onAdvancePhase = {},
            onCommitDock = {},
            onPositionClick = {}
        )
    }
}
