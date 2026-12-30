package com.sidecandle.app.ui.broker

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ripple
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.SideCandleTheme
import com.example.ui.theme.SourceCodeProFontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.broker.BrokerPendingOrder
import com.sidecandle.app.broker.LiveEquityOverlay
import com.sidecandle.app.broker.LivePositionMark
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.ui.SideCandleUiState
import kotlinx.coroutines.flow.StateFlow
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MiniSparkline
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.OdometerText
import com.sidecandle.app.ui.components.SegmentedPillSwitch
import com.sidecandle.app.ui.components.SoftPillBadge
import com.sidecandle.app.ui.components.SplitCurrencyText
import com.sidecandle.app.ui.components.StaggeredFadeSlideItem
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.rememberPriceFlash
import com.sidecandle.app.ui.components.tactilePressScale
import com.sidecandle.app.ui.components.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun LivePositionsScreen(
    state: SideCandleUiState,
    onRefreshPositions: () -> Unit,
    onRefreshPositionsSilent: () -> Unit = onRefreshPositions,
    onModifySlTp: (positionId: Long, newSl: Double?, newTp: Double?) -> Unit,
    onClosePosition: (positionId: Long) -> Unit,
    onCloseAllPositions: () -> Unit,
    onPartialClosePosition: (positionId: Long, closeVolume: Double) -> Unit = { _, _ -> },
    onMoveToBreakeven: (positionId: Long) -> Unit = {},
    onCloseProfitablePositions: () -> Unit = {},
    onCloseLosingPositions: () -> Unit = {},
    onOpenChartForSymbol: (String) -> Unit = {},
    onCancelPendingOrder: (orderId: String) -> Unit = {},
    onOpenManualTrade: () -> Unit = {},
    onCloseHedgeBasketPair: (basketId: String) -> Unit = {},
    onEditHedgeRules: () -> Unit = {},
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>? = null,
    liveEquityFlow: StateFlow<LiveEquityOverlay?>? = null,
    pendingClosingIdsFlow: StateFlow<Set<Long>>? = null,
    modifier: Modifier = Modifier
) {
    val account = state.brokerAccount
    val openPositions = state.openBrokerPositions
    val pendingOrders = state.pendingBrokerOrders
    val totalFloating = state.totalFloatingPnlUsd
    val targetFloatingColor = when {
        totalFloating > 0.0 -> BullishEmerald
        totalFloating < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val floatingColor by animateColorAsState(
        targetValue = targetFloatingColor,
        animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
        label = "positions_total_pnl_color"
    )

    val palette = SideCandleTheme.palette
    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Open, 1 = Pending
    var activeFilter by rememberSaveable { mutableStateOf(OpenTradesFilter.ALL) }
    var modifyTarget by remember { mutableStateOf<BrokerPositionEntity?>(null) }
    var partialCloseTarget by remember { mutableStateOf<BrokerPositionEntity?>(null) }
    var detailTarget by remember { mutableStateOf<BrokerPositionEntity?>(null) }
    var unhedgeGuardTarget by remember { mutableStateOf<BrokerPositionEntity?>(null) }
    var showCloseAllConfirm by remember { mutableStateOf(false) }
    val (groupedBaskets, standalonePositions) = remember(openPositions) {
        val grouped = linkedMapOf<String, MutableList<BrokerPositionEntity>>()
        val standalone = mutableListOf<BrokerPositionEntity>()
        for (pos in openPositions) {
            val bId = pos.basketId?.takeIf { it.isNotBlank() }
            if (bId != null) {
                grouped.getOrPut(bId) { mutableListOf() }.add(pos)
            } else {
                standalone.add(pos)
            }
        }
        grouped to standalone
    }
    val hedgedCount = remember(groupedBaskets) {
        groupedBaskets.values.sumOf { it.size }
    }
    val botsCount = remember(openPositions) {
        openPositions.count { !it.origin.equals("MANUAL", ignoreCase = true) && it.magicNumber != 0 }
    }
    val manualCount = remember(openPositions) {
        openPositions.count { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
    }
    val visibleBaskets = remember(groupedBaskets, activeFilter) {
        when (activeFilter) {
            OpenTradesFilter.ALL, OpenTradesFilter.HEDGED -> groupedBaskets
            OpenTradesFilter.BOTS -> groupedBaskets.filterValues { legs ->
                legs.any { !it.origin.equals("MANUAL", ignoreCase = true) && it.magicNumber != 0 }
            }
            OpenTradesFilter.MANUAL -> groupedBaskets.filterValues { legs ->
                legs.any { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
            }
        }
    }
    val visibleStandalone = remember(standalonePositions, activeFilter) {
        when (activeFilter) {
            OpenTradesFilter.ALL -> standalonePositions
            OpenTradesFilter.HEDGED -> emptyList()
            OpenTradesFilter.BOTS -> standalonePositions.filter { !it.origin.equals("MANUAL", ignoreCase = true) && it.magicNumber != 0 }
            OpenTradesFilter.MANUAL -> standalonePositions.filter { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
        }
    }
    val pnlSeries = remember(state.closedBrokerPositions, totalFloating) {
        val recentClosed = state.closedBrokerPositions
            .sortedBy { it.closedAtEpochMs ?: it.updatedAtEpochMs }
            .takeLast(6)
        if (recentClosed.isNotEmpty()) {
            var running = 0.0
            val pts = mutableListOf(0.0)
            recentClosed.forEach { p ->
                running += (p.realizedPnlUsd ?: 0.0)
                pts.add(running)
            }
            pts.add(running + totalFloating)
            pts.takeLast(7)
        } else {
            listOf(0.0, totalFloating * 0.25, totalFloating * 0.15, totalFloating * 0.55, totalFloating * 0.8, totalFloating)
        }
    }
    val dayPct = remember(account.equity, totalFloating) {
        if (account.equity > 0.0) (totalFloating / account.equity) * 100.0 else 0.0
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp)
            .testTag("positions_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Open Trades Headline, Live Floating P&L Area Chart & Dual Action Row
        item(key = "positions_hero_summary") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LivePositionsHeroMetrics(
                    balance = account.balance,
                    fallbackEquity = account.equity,
                    fallbackFreeMargin = account.freeMargin,
                    fallbackFloatingPnl = totalFloating,
                    liveEquityFlow = liveEquityFlow
                )

                FloatingPnlAreaChart(
                    points = pnlSeries,
                    labels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"),
                    currentPnlUsd = totalFloating
                )

                // Dual Actions: + New Trade & Close All (N)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = onOpenManualTrade,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.heroNavyStart,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("positions_new_trade_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New Trade", fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = { showCloseAllConfirm = true },
                        enabled = openPositions.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BearishCrimsonContainer,
                            contentColor = BearishCrimson,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        ),
                        border = if (openPositions.isNotEmpty()) {
                            BorderStroke(0.9.dp, BearishCrimson.copy(alpha = 0.55f))
                        } else {
                            null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("positions_close_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (openPositions.isNotEmpty()) "Close All (${openPositions.size})" else "Close All",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 2. Clean Segmented Switch + Filter Pills
        item(key = "positions_segment_switch") {
            LaunchedEffect(activeTab, account.connected) {
                if (account.connected) {
                    onRefreshPositionsSilent()
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SegmentedPillSwitch(
                    options = listOf(
                        "Open (${openPositions.size})",
                        "Pending (${pendingOrders.size})"
                    ),
                    selectedIndex = activeTab,
                    onSelect = { activeTab = it },
                    testTagPrefix = "positions_tab"
                )
                if (activeTab == 0 && openPositions.isNotEmpty()) {
                    OpenFilterPillsRow(
                        selected = activeFilter,
                        allCount = openPositions.size,
                        hedgedCount = hedgedCount,
                        botsCount = botsCount,
                        manualCount = manualCount,
                        onSelect = { activeFilter = it }
                    )
                }
            }
        }

        val syncError = account.lastOrderSyncError?.takeIf { it.isNotBlank() }
        if (syncError != null && (
                (activeTab == 0 && openPositions.isNotEmpty()) ||
                (activeTab == 1 && pendingOrders.isNotEmpty())
            )
        ) {
            item(key = "positions_sync_error_banner") {
                OrderSyncErrorBanner(errorMessage = syncError, onRetry = onRefreshPositions)
            }
        }

        // 3. Active List Content with staggered entrance & smooth close collapse
        if (activeTab == 0) {
            if (openPositions.isEmpty()) {
                item(key = "positions_empty") {
                    if (syncError != null) {
                        OrderSyncErrorStateCard(
                            errorMessage = syncError,
                            onRetry = onRefreshPositions
                        )
                    } else {
                        EmptyStateCard(
                            icon = Icons.Filled.Layers,
                            title = "No Open Positions",
                            description = "Open a Buy or Sell trade on the Trade tab or turn on Auto Trading. Live P/L, SL/TP editing, and quick close controls appear here.",
                            accentColor = BullishEmerald,
                            action = {
                                Button(
                                    onClick = onOpenManualTrade,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BullishEmerald,
                                        contentColor = OnBullishEmerald
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("positions_empty_open_trade_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Open Trade", fontWeight = FontWeight.Bold)
                                }
                            }
                        )
                    }
                }
            } else if (visibleBaskets.isEmpty() && visibleStandalone.isEmpty()) {
                item(key = "positions_filter_empty") {
                    EmptyStateCard(
                        icon = Icons.Filled.Shield,
                        title = "No ${activeFilter.label} Trades",
                        description = "Switch back to All to view your active open positions and hedges.",
                        accentColor = palette.royalBlue
                    )
                }
            } else {
                visibleBaskets.forEach { (bId, legs) ->
                    item(key = "basket_card_$bId") {
                        val manualCountInBasket = legs.count { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
                        val botCountInBasket = legs.size - manualCountInBasket
                        val buyLots = legs.filter { it.direction.equals("BUY", ignoreCase = true) }.sumOf { it.lotSize }
                        val sellLots = legs.filter { it.direction.equals("SELL", ignoreCase = true) }.sumOf { it.lotSize }
                        val isHedged = buyLots > 0.0 && sellLots > 0.0
                        val netExp = kotlin.math.abs(buyLots - sellLots)

                        FintechCard(
                            cornerRadius = 24.dp,
                            containerColor = palette.cardSurface,
                            contentPadding = 0.dp,
                            modifier = Modifier.testTag("hedged_basket_card_$bId")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                            ) {
                                // V3.0 slim 3dp Amber left accent bar (zero full card outline)
                                Box(
                                    modifier = Modifier
                                        .width(3.5.dp)
                                        .fillMaxHeight()
                                        .background(if (isHedged) palette.amber else palette.emerald)
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Shield,
                                                    contentDescription = "Hedged pair",
                                                    tint = if (isHedged) palette.amber else palette.emerald,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "${legs.firstOrNull()?.symbol ?: bId} · ${legs.size} Legs",
                                                    style = MaterialTheme.typography.titleSmall.tabular(),
                                                    fontWeight = FontWeight.Bold,
                                                    color = palette.textPrimary
                                                )
                                            }
                                            Text(
                                                text = "$manualCountInBasket You + $botCountInBasket Bot · Net ${String.format(Locale.US, "%.2f", netExp)} lot",
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                color = palette.textSecondary
                                            )
                                        }
                                        LiveBasketPnlHeader(
                                            legs = legs,
                                            liveMarksFlow = liveMarksFlow
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onCloseHedgeBasketPair(bId) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.inputSurface,
                                                contentColor = palette.textPrimary
                                            ),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("close_pair_button_$bId")
                                ) {
                                    Text("Close Pair (Safe)", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                        OutlinedButton(
                                            onClick = onEditHedgeRules,
                                            border = null,
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = palette.royalBlueSoft,
                                                contentColor = palette.royalBlue
                                            ),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .weight(0.75f)
                                                .heightIn(min = 48.dp)
                                                .testTag("edit_hedge_rules_button_$bId")
                                        ) {
                                            Text("Edit Rules", color = palette.royalBlue, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                    }

                                    legs.sortedBy { it.openedAtEpochMs }.forEach { leg ->
                                        val isLegHedged = legs.size > 1 && isHedged
                                        LivePositionCard(
                                            position = leg,
                                            onModifySlTp = { modifyTarget = leg },
                                            onClose = {
                                                if (isLegHedged) {
                                                    unhedgeGuardTarget = leg
                                                } else {
                                                    onClosePosition(leg.id)
                                                }
                                            },
                                            onInspect = { detailTarget = leg },
                                            onMoveToBreakeven = { onMoveToBreakeven(leg.id) },
                                            onPartialClose = { partialCloseTarget = leg },
                                            onOpenChart = { onOpenChartForSymbol(leg.symbol) },
                                            skipCloseAnimation = isLegHedged,
                                            liveMarksFlow = liveMarksFlow,
                                            pendingClosingIdsFlow = pendingClosingIdsFlow
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = visibleStandalone,
                    key = { _, pos -> "pos_${pos.id}" }
                ) { index, position ->
                    StaggeredFadeSlideItem(
                        index = index,
                        key = "pos_enter_${position.id}",
                        modifier = Modifier.animateItem()
                    ) {
                        LivePositionCard(
                            position = position,
                            onModifySlTp = { modifyTarget = position },
                            onClose = { onClosePosition(position.id) },
                            onInspect = { detailTarget = position },
                            onMoveToBreakeven = { onMoveToBreakeven(position.id) },
                            onPartialClose = { partialCloseTarget = position },
                            onOpenChart = { onOpenChartForSymbol(position.symbol) },
                            liveMarksFlow = liveMarksFlow,
                            pendingClosingIdsFlow = pendingClosingIdsFlow
                        )
                    }
                }
            }
        } else {
            if (pendingOrders.isEmpty()) {
                item(key = "pending_empty") {
                    if (syncError != null) {
                        OrderSyncErrorStateCard(
                            errorMessage = syncError,
                            onRetry = onRefreshPositions
                        )
                    } else {
                        EmptyStateCard(
                            icon = Icons.Filled.Schedule,
                            title = "No Pending Orders",
                            description = "Limit and Stop orders waiting for your target entry price will appear here with instant cancel controls.",
                            accentColor = GoldAmber,
                            action = {
                                OutlinedButton(
                                    onClick = onOpenManualTrade,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("pending_empty_open_trade_button")
                                ) {
                                    Text("Place Pending Order", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = pendingOrders,
                    key = { _, ord -> "pend_${ord.orderId}" }
                ) { index, order ->
                    StaggeredFadeSlideItem(
                        index = index,
                        key = "pend_enter_${order.orderId}",
                        modifier = Modifier.animateItem()
                    ) {
                        PendingOrderPositionCard(
                            order = order,
                            onCancel = { onCancelPendingOrder(order.orderId) }
                        )
                    }
                }
            }
        }
    }

    modifyTarget?.let { pos ->
        ModifySlTpDialog(
            position = pos,
            onDismiss = { modifyTarget = null },
            onSave = { newSl, newTp ->
                modifyTarget = null
                onModifySlTp(pos.id, newSl, newTp)
            }
        )
    }

    detailTarget?.let { pos ->
        PositionExecutionDetailsDialog(
            position = pos,
            onDismiss = { detailTarget = null }
        )
    }

    partialCloseTarget?.let { pos ->
        PartialClosePositionDialog(
            position = pos,
            onDismiss = { partialCloseTarget = null },
            onConfirmPartialClose = { closeLots ->
                partialCloseTarget = null
                onPartialClosePosition(pos.id, closeLots)
            }
        )
    }

    unhedgeGuardTarget?.let { leg ->
        val bId = leg.basketId.orEmpty()
        AlertDialog(
            onDismissRequest = { unhedgeGuardTarget = null },
            containerColor = palette.cardSurface,
            icon = {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = "Unhedge margin warning",
                    tint = palette.amber
                )
            },
            title = { Text("Unhedge Margin Warning", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Closing only ${leg.direction} ${leg.symbol} (${String.format(Locale.US, "%.2f", leg.lotSize)} lot) will break Hedge Pair $bId and expose the remaining leg(s) to full margin & directional risk.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Button(
                        onClick = {
                            unhedgeGuardTarget = null
                            onCloseHedgeBasketPair(bId)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.amber, contentColor = Color(0xFF0F172A)),
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("Close Pair (Safe)", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            unhedgeGuardTarget = null
                            onClosePosition(leg.id)
                        },
                        border = BorderStroke(1.dp, palette.coral.copy(alpha = 0.6f)),
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("Unhedge Anyway", color = palette.coral, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { unhedgeGuardTarget = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }

    if (showCloseAllConfirm) {
        val liveMarks = liveMarksFlow?.collectAsStateWithLifecycle()?.value.orEmpty()
        val liveOverlay = liveEquityFlow?.collectAsStateWithLifecycle()?.value
        val livePnlOf: (BrokerPositionEntity) -> Double = { pos ->
            liveMarks[pos.id]?.floatingPnlUsd ?: pos.floatingPnlUsd
        }
        val dialogTotalFloating = liveOverlay?.floatingPnlUsd ?: openPositions.sumOf(livePnlOf)
        val dialogFloatingColor = when {
            dialogTotalFloating > 0.0 -> BullishEmerald
            dialogTotalFloating < 0.0 -> BearishCrimson
            else -> MaterialTheme.colorScheme.onSurface
        }
        val profitablePositions = openPositions.filter { livePnlOf(it) > 0.0 }
        val losingPositions = openPositions.filter { livePnlOf(it) < 0.0 }
        val profitableSum = profitablePositions.sumOf(livePnlOf)
        val losingSum = losingPositions.sumOf(livePnlOf)

        AlertDialog(
            onDismissRequest = { showCloseAllConfirm = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = "Bulk close options",
                    tint = BearishCrimson
                )
            },
            title = { Text("Smart Bulk Close") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose which open trades to close immediately at live market prices.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Net Floating P/L (${openPositions.size})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = String.format(Locale.US, "%+,.2f USD", dialogTotalFloating),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = SourceCodeProFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = dialogFloatingColor
                            )
                        }
                    }

                    if (profitablePositions.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                showCloseAllConfirm = false
                                onCloseProfitablePositions()
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = BullishEmerald),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("positions_close_profitable_button")
                        ) {
                            Text(
                                text = "Close Profitable (${profitablePositions.size}) • ${String.format(Locale.US, "%+.2f", profitableSum)}",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (losingPositions.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                showCloseAllConfirm = false
                                onCloseLosingPositions()
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = BearishCrimson),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("positions_close_losing_button")
                        ) {
                            Text(
                                text = "Close Losing (${losingPositions.size}) • ${String.format(Locale.US, "%+.2f", losingSum)}",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCloseAllConfirm = false
                        onCloseAllPositions()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson),
                    modifier = Modifier.testTag("positions_confirm_close_all_button")
                ) {
                    Text("Close All (${openPositions.size})", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloseAllConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun PositionHeroMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    alignEnd: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.tabular(),
            fontFamily = SourceCodeProFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LivePositionsHeroMetrics(
    balance: Double,
    fallbackEquity: Double,
    fallbackFreeMargin: Double,
    fallbackFloatingPnl: Double,
    liveEquityFlow: StateFlow<LiveEquityOverlay?>?
) {
    val palette = SideCandleTheme.palette
    val overlay = liveEquityFlow?.collectAsStateWithLifecycle()?.value
    val totalFloating = overlay?.floatingPnlUsd ?: fallbackFloatingPnl
    val equity = overlay?.equity ?: fallbackEquity
    val freeMargin = overlay?.freeMargin ?: fallbackFreeMargin
    val dayPct = if (equity > 0.0) (totalFloating / equity) * 100.0 else 0.0

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SplitCurrencyText(
                amountUsd = totalFloating,
                showSign = true,
                wholeSizeSp = 32f,
                decimalSizeSp = 18f,
                wholeColor = palette.textPrimary,
                decimalColor = palette.textMuted,
                modifier = Modifier.testTag("positions_floating_pnl_text")
            )
            SoftPillBadge(
                text = "${if (dayPct >= 0.0) "↗ +" else "↘ "}${String.format(Locale.US, "%.2f", dayPct)}% today",
                contentColor = if (totalFloating >= 0.0) palette.emerald else palette.coral,
                containerColor = if (totalFloating >= 0.0) palette.emeraldSoft else palette.coralSoft
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            PositionHeroMetric(
                label = "Balance",
                value = "$${String.format(Locale.US, "%,.2f", balance)}",
                modifier = Modifier.weight(1f)
            )
            PositionHeroMetric(
                label = "Equity",
                value = "$${String.format(Locale.US, "%,.2f", equity)}",
                modifier = Modifier.weight(1f)
            )
            PositionHeroMetric(
                label = "Free Margin",
                value = "$${String.format(Locale.US, "%,.2f", freeMargin)}",
                alignEnd = true,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun LiveBasketPnlHeader(
    legs: List<BrokerPositionEntity>,
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>?
) {
    val palette = SideCandleTheme.palette
    val liveMarks = liveMarksFlow?.collectAsStateWithLifecycle()?.value
    val floatingTotal = legs.sumOf { leg ->
        liveMarks?.get(leg.id)?.floatingPnlUsd ?: leg.floatingPnlUsd
    }
    val feesTotal = legs.sumOf { it.swapUsd + it.commissionUsd }
    val netPnl = floatingTotal + feesTotal
    val targetPnlColor = if (netPnl >= 0.0) palette.emerald else palette.coral
    val pnlCol by animateColorAsState(
        targetValue = targetPnlColor,
        animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
        label = "basket_pnl_color"
    )
    val basketSpark = remember(floatingTotal) {
        listOf(0.0, floatingTotal * 0.3, floatingTotal * 0.1, floatingTotal * 0.65, floatingTotal)
    }
    val absPnl = kotlin.math.abs(netPnl)
    val pnlText = if (netPnl >= 0.0) {
        "+$${String.format(Locale.US, "%,.2f", absPnl)}"
    } else {
        "-$${String.format(Locale.US, "%,.2f", absPnl)}"
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        MiniSparkline(
            values = basketSpark,
            lineColor = pnlCol,
            modifier = Modifier
                .width(50.dp)
                .height(22.dp)
                .padding(horizontal = 4.dp)
        )
        OdometerText(
            text = pnlText,
            style = MaterialTheme.typography.titleMedium.tabular().copy(
                fontWeight = FontWeight.Bold
            ),
            color = pnlCol
        )
    }
}

@Composable
private fun LivePositionPnlLeaf(
    positionId: Long,
    fallbackPnl: Double,
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>?
) {
    val liveMark = liveMarksFlow?.collectAsStateWithLifecycle()?.value?.get(positionId)
    val floatingPnlUsd = liveMark?.floatingPnlUsd ?: fallbackPnl
    val targetPnlColor = when {
        floatingPnlUsd > 0.0 -> BullishEmerald
        floatingPnlUsd < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val pnlFlash = rememberPriceFlash(floatingPnlUsd)
    val basePnlColor by animateColorAsState(
        targetValue = targetPnlColor,
        animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
        label = "pos_pnl_color_$positionId"
    )
    val pnlColor by animateColorAsState(
        targetValue = if (pnlFlash.alpha.value > 0.08f) {
            if (pnlFlash.isUptick.value) BullishEmerald else BearishCrimson
        } else {
            basePnlColor
        },
        animationSpec = tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve),
        label = "pos_pnl_flash_color_$positionId"
    )
    val posSpark = remember(positionId, floatingPnlUsd) {
        listOf(0.0, floatingPnlUsd * 0.25, floatingPnlUsd * 0.55, floatingPnlUsd * 0.4, floatingPnlUsd)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        MiniSparkline(
            values = posSpark,
            lineColor = pnlColor,
            modifier = Modifier
                .width(42.dp)
                .height(20.dp)
                .padding(end = 6.dp)
        )
        val absPnl = kotlin.math.abs(floatingPnlUsd)
        val pnlText = if (floatingPnlUsd >= 0.0) {
            "+$${String.format(Locale.US, "%,.2f", absPnl)}"
        } else {
            "-$${String.format(Locale.US, "%,.2f", absPnl)}"
        }
        OdometerText(
            text = pnlText,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = SourceCodeProFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = pnlColor
        )
    }
}

@Composable
private fun LivePositionNowPriceCell(
    positionId: Long,
    fallbackCurrentPrice: Double,
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>?,
    modifier: Modifier = Modifier
) {
    val liveMark = liveMarksFlow?.collectAsStateWithLifecycle()?.value?.get(positionId)
    val currentPrice = liveMark?.currentPrice ?: fallbackCurrentPrice
    PriceStatCell(
        label = "Now",
        value = SmartAlertEngine.formatPrice(currentPrice),
        modifier = modifier
    )
}

@Composable
fun LivePositionCard(
    position: BrokerPositionEntity,
    onModifySlTp: () -> Unit,
    onClose: () -> Unit,
    onInspect: () -> Unit,
    onMoveToBreakeven: (() -> Unit)? = null,
    onPartialClose: (() -> Unit)? = null,
    onOpenChart: (() -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") skipCloseAnimation: Boolean = false,
    liveMarksFlow: StateFlow<Map<Long, LivePositionMark>>? = null,
    pendingClosingIdsFlow: StateFlow<Set<Long>>? = null
) {
    val isBuy = position.direction.equals("BUY", ignoreCase = true)
    val isPendingClose = pendingClosingIdsFlow?.collectAsStateWithLifecycle()?.value?.contains(position.id) == true
    var expanded by rememberSaveable(position.id) { mutableStateOf(false) }

    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }

    // Never hide the card before the broker confirms the close; show an instant pending state
    // and revert cleanly if Exness rejects or fails. Room removal animates the row out via animateItem().
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.9.dp,
            if (isPendingClose) GoldAmber.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("position_card_${position.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row: Symbol + SELL/BUY Pill + lot · strategy | Live P/L
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = position.symbol,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    val originLabel = if (isPendingClose) {
                        "Closing…"
                    } else if (position.origin.equals("MANUAL", ignoreCase = true) || position.magicNumber == 0) {
                        "You · ${position.direction.uppercase(Locale.US)}"
                    } else {
                        "Bot · ${position.direction.uppercase(Locale.US)}"
                    }
                    Surface(
                        shape = CircleShape,
                        color = when {
                            isPendingClose -> GoldAmber
                            isBuy -> BullishEmerald
                            else -> BearishCrimson
                        }
                    ) {
                        Text(
                            text = originLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isPendingClose) Color(0xFF0F172A) else Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.2f", position.lotSize)} lot · ${position.strategyName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                LivePositionPnlLeaf(
                    positionId = position.id,
                    fallbackPnl = position.floatingPnlUsd,
                    liveMarksFlow = liveMarksFlow
                )
            }

            // 3-Column Metrics with thin vertical dividers (Entry | Now | SL/TP)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PriceStatCell(
                    label = "Entry",
                    value = SmartAlertEngine.formatPrice(position.entryPrice),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .fillMaxHeight()
                        .padding(vertical = 2.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                LivePositionNowPriceCell(
                    positionId = position.id,
                    fallbackCurrentPrice = position.currentPrice,
                    liveMarksFlow = liveMarksFlow,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                )
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .fillMaxHeight()
                        .padding(vertical = 2.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                val hasSlTp = position.stopLoss != null || position.takeProfit != null
                PriceStatCell(
                    label = "SL/TP",
                    value = if (hasSlTp) "Set" else "None",
                    alignEnd = true,
                    modifier = Modifier
                        .weight(0.75f)
                        .padding(start = 10.dp)
                )
            }

            // Expandable Trade Details
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(2.dp))
                    KeyValueRow("Order ID", "#${position.brokerOrderId}")
                    KeyValueRow("Stop Loss", position.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "Not set", BearishCrimson)
                    KeyValueRow("Take Profit", position.takeProfit?.let { SmartAlertEngine.formatPrice(it) } ?: "Not set", BullishEmerald)
                    KeyValueRow("Opened", timeFormatter.format(Instant.ofEpochMilli(position.openedAtEpochMs)))
                    KeyValueRow("Status", "${position.executionStatus} • ${position.executionMethod}")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (onOpenChart != null) {
                            TextButton(
                                onClick = onOpenChart,
                                modifier = Modifier.testTag("position_chart_${position.id}")
                            ) {
                                Text("Open Chart", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        TextButton(
                            onClick = onInspect,
                            modifier = Modifier.testTag("position_details_${position.id}")
                        ) {
                            Text("View Receipt", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // 4-Pill Single-Row Action Bar (Breakeven, Partial, SL/TP, Close)
            val alreadyAtBreakeven = position.stopLoss != null &&
                kotlin.math.abs(position.stopLoss - position.entryPrice) <= 1e-6
            val liveBreakevenMark = liveMarksFlow?.collectAsStateWithLifecycle()?.value?.get(position.id)
            val livePnlForBreakeven = liveBreakevenMark?.floatingPnlUsd ?: position.floatingPnlUsd
            val canBreakeven = !isPendingClose && livePnlForBreakeven > 0.0 && !alreadyAtBreakeven
            val canPartial = !isPendingClose && position.lotSize >= 0.02

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onMoveToBreakeven != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            0.9.dp,
                            if (canBreakeven) BullishEmerald.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canBreakeven, onClick = onMoveToBreakeven)
                            .testTag("position_breakeven_${position.id}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = if (alreadyAtBreakeven) "At BE" else "Breakeven",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (canBreakeven) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (onPartialClose != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canPartial, onClick = onPartialClose)
                            .testTag("position_partial_${position.id}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = "Partial",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (canPartial) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                maxLines = 1
                            )
                        }
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isPendingClose, onClick = onModifySlTp)
                        .testTag("position_modify_${position.id}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            text = "SL/TP",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isPendingClose) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }

                val closeInteraction = remember { MutableInteractionSource() }
                Surface(
                    shape = CircleShape,
                    color = if (isPendingClose) BearishCrimsonContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        0.9.dp,
                        if (isPendingClose) BearishCrimson.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .tactilePressScale(closeInteraction, targetScale = 0.95f)
                        .clip(CircleShape)
                        .clickable(
                            enabled = !isPendingClose,
                            interactionSource = closeInteraction,
                            indication = ripple(),
                            onClick = onClose
                        )
                        .testTag("position_close_${position.id}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        if (isPendingClose) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 1.6.dp,
                                    color = BearishCrimson,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Closing…",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = BearishCrimson,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Text(
                                text = "Close",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingOrderPositionCard(
    order: BrokerPendingOrder,
    onCancel: () -> Unit
) {
    val isBuy = order.direction.equals("BUY", ignoreCase = true)
    val accent = if (isBuy) BullishEmerald else BearishCrimson
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.9.dp, GoldAmber.copy(alpha = 0.42f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_order_card_${order.orderId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(GoldAmber)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        StatusBadge(
                            label = order.orderType.label.uppercase(Locale.US),
                            containerColor = GoldAmberContainer,
                            contentColor = GoldAmber
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = order.symbol,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                            Text(
                                text = "#${order.orderId} • ${String.format(Locale.US, "%.2f", order.lotSize)} lot • ${order.strategyName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = timeFormatter.format(Instant.ofEpochMilli(order.createdAtEpochMs)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PriceStatCell(
                            label = "Trigger Price",
                            value = SmartAlertEngine.formatPrice(order.entryPrice),
                            valueColor = GoldAmber,
                            modifier = Modifier.weight(1f)
                        )
                        PriceStatCell(
                            label = "Stop Loss",
                            value = order.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                            valueColor = if (order.stopLoss != null) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        PriceStatCell(
                            label = "Take Profit",
                            value = order.takeProfit?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                            valueColor = if (order.takeProfit != null) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                            alignEnd = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.9.dp, BearishCrimson.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BearishCrimson),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pending_cancel_${order.orderId}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Cancel,
                        contentDescription = "Cancel pending order",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cancel Order", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PriceStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    alignEnd: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = SourceCodeProFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ModifySlTpDialog(
    position: BrokerPositionEntity,
    onDismiss: () -> Unit,
    onSave: (Double?, Double?) -> Unit
) {
    var slText by remember { mutableStateOf(position.stopLoss?.toString() ?: "") }
    var tpText by remember { mutableStateOf(position.takeProfit?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Edit SL / TP — ${position.symbol}")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PriceStatCell("Entry", SmartAlertEngine.formatPrice(position.entryPrice))
                        PriceStatCell("Current", SmartAlertEngine.formatPrice(position.currentPrice), alignEnd = true)
                    }
                }
                OutlinedTextField(
                    value = slText,
                    onValueChange = { slText = it },
                    label = { Text("Stop Loss (leave blank to clear)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    trailingIcon = if (slText.isNotBlank()) {
                        {
                            IconButton(onClick = { slText = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear stop loss", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("modify_sl_input")
                )
                OutlinedTextField(
                    value = tpText,
                    onValueChange = { tpText = it },
                    label = { Text("Take Profit (leave blank to clear)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    trailingIcon = if (tpText.isNotBlank()) {
                        {
                            IconButton(onClick = { tpText = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear take profit", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("modify_tp_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(slText.trim().toDoubleOrNull(), tpText.trim().toDoubleOrNull()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = BullishEmerald,
                    contentColor = OnBullishEmerald
                ),
                modifier = Modifier.testTag("modify_sltp_save_button")
            ) {
                Text("Save Levels", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PositionExecutionDetailsDialog(
    position: BrokerPositionEntity,
    onDismiss: () -> Unit
) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trade Receipt — #${position.brokerOrderId}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyValueRow("Instrument", "${position.direction} ${position.symbol}")
                KeyValueRow("Lot Size", String.format(Locale.US, "%.2f", position.lotSize))
                KeyValueRow("Entry Price", SmartAlertEngine.formatPrice(position.entryPrice))
                KeyValueRow("Current Price", SmartAlertEngine.formatPrice(position.currentPrice))
                KeyValueRow("Floating P/L", String.format(Locale.US, "%+,.2f USD", position.floatingPnlUsd))
                KeyValueRow("Engine Mode", position.executionMethod)
                KeyValueRow("Opened", formatter.format(Instant.ofEpochMilli(position.openedAtEpochMs)))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = position.brokerResponse.ifBlank { "Executed via Exness API." },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun PartialClosePositionDialog(
    position: BrokerPositionEntity,
    onDismiss: () -> Unit,
    onConfirmPartialClose: (Double) -> Unit
) {
    val maxClosable = ((position.lotSize - 0.01) * 100.0).toInt() / 100.0
    var selectedFraction by remember(position.id) { mutableStateOf(0.50) }
    var lotInput by remember(position.id) {
        val defaultLots = ((position.lotSize * 0.50) * 100.0).toInt() / 100.0
        mutableStateOf(String.format(Locale.US, "%.2f", defaultLots.coerceIn(0.01, maxClosable.coerceAtLeast(0.01))))
    }

    val parsedLots = lotInput.trim().toDoubleOrNull() ?: 0.0
    val isValid = parsedLots >= 0.01 && parsedLots < position.lotSize - 0.0001
    val ratio = (parsedLots / position.lotSize.coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
    val estimatedLockedPnl = position.floatingPnlUsd * ratio
    val remainingLots = (position.lotSize - parsedLots).coerceAtLeast(0.0)
    val lockedColor = when {
        estimatedLockedPnl > 0.0 -> BullishEmerald
        estimatedLockedPnl < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Partial Close — ${position.symbol}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Open size: ${String.format(Locale.US, "%.2f", position.lotSize)} lots • Select percentage or enter lots to lock in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.25 to "25%", 0.50 to "50%", 0.75 to "75%").forEach { (fraction, label) ->
                        val active = kotlin.math.abs(selectedFraction - fraction) < 0.01
                        val presetLots = (kotlin.math.round(position.lotSize * fraction * 100.0) / 100.0)
                            .coerceIn(0.01, maxClosable.coerceAtLeast(0.01))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) DiagnosticCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (active) DiagnosticCyan else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedFraction = fraction
                                    lotInput = String.format(Locale.US, "%.2f", presetLots)
                                }
                                .testTag("partial_preset_$label")
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) DiagnosticCyan else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", presetLots)} lot",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = SourceCodeProFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = lotInput,
                    onValueChange = {
                        selectedFraction = -1.0
                        lotInput = it
                    },
                    label = { Text("Lots to close (max ${String.format(Locale.US, "%.2f", maxClosable)})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("partial_close_lots_input")
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        KeyValueRow(
                            label = "Remaining Size",
                            value = "${String.format(Locale.US, "%.2f", remainingLots)} lots"
                        )
                        KeyValueRow(
                            label = "Est. Realized P/L",
                            value = String.format(Locale.US, "%+,.2f USD", estimatedLockedPnl),
                            valueColor = lockedColor
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (isValid) onConfirmPartialClose(parsedLots) },
                enabled = isValid,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DiagnosticCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.testTag("partial_close_confirm_button")
            ) {
                Text("Close ${String.format(Locale.US, "%.2f", parsedLots.coerceAtLeast(0.0))} Lots", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

