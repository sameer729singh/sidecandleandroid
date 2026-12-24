package com.sidecandle.app.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.DiagnosticCyanContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.alerts.TradingAlertType
import com.sidecandle.app.analytics.EquityTimeframe
import com.sidecandle.app.analytics.HistoryAnalyticsCalculator
import com.sidecandle.app.broker.TradeOrigin
import com.sidecandle.app.cloud.JournalTagCatalog
import com.sidecandle.app.cloud.TradeHistoryBackup
import com.sidecandle.app.cloud.TradeJournalEntry
import com.sidecandle.app.cloud.sanitizeFirestoreDocId
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.BrokerSignalEntity
import com.sidecandle.app.db.TradeHistoryEntity
import com.sidecandle.app.db.TradeSnapshotEntity
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.ui.alerts.AlertDetailDialog
import com.sidecandle.app.ui.broker.LivePositionCard
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.SegmentedPillSwitch
import com.sidecandle.app.ui.components.StaggeredFadeSlideItem
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.rememberCountUpDouble
import com.sidecandle.app.ui.components.rememberCountUpInt
import com.sidecandle.app.ui.components.tabular
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class TradeDateFilter(val label: String) {
    ALL("All"),
    TODAY("Today"),
    LAST_7D("7 Days"),
    LAST_30D("30 Days")
}

private enum class TradeModeFilter(val label: String) {
    ALL("All"),
    MANUAL("Manual"),
    AUTO("Auto")
}

private data class JournalEditTarget(
    val tradeKey: String,
    val symbol: String,
    val direction: String,
    val pnlSummary: String?
)

@Composable
fun HistoryScreen(
    trades: List<TradeHistoryEntity>,
    brokerSignals: List<BrokerSignalEntity>,
    openBrokerPositions: List<BrokerPositionEntity>,
    closedBrokerPositions: List<BrokerPositionEntity>,
    alerts: List<TradingAlertEntity>,
    todayAlertsCount: Int,
    todayBuyAlertsCount: Int,
    todaySellAlertsCount: Int,
    pendingDetailAlertId: Long?,
    onConsumePendingDetailAlertId: () -> Unit,
    onExportCsv: () -> Unit,
    onOpenAlertSettings: () -> Unit,
    onAcknowledgeAlert: (Long) -> Unit,
    onDismissAlert: (Long) -> Unit,
    onDeleteAlert: (Long) -> Unit,
    onClearAllAlerts: () -> Unit,
    onOpenChartForSymbol: (String) -> Unit,
    onApproveSignal: (Long) -> Unit = {},
    onDismissSignal: (Long) -> Unit = {},
    onOpenLivePositions: () -> Unit = {},
    onClosePosition: (Long) -> Unit = {},
    journalByTradeKey: Map<String, TradeJournalEntry> = emptyMap(),
    cloudTradeBackups: List<TradeHistoryBackup> = emptyList(),
    isCloudSyncing: Boolean = false,
    onSaveJournalEntry: (
        tradeKey: String,
        symbol: String,
        direction: String,
        setupTags: List<String>,
        disciplineTags: List<String>,
        rating: Int,
        notes: String
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onDeleteJournalEntry: (tradeKey: String) -> Unit = {},
    onSyncCloudNow: () -> Unit = {},
    currentEquityUsd: Double = 10_000.0,
    tradeSnapshotsByKey: Map<String, TradeSnapshotEntity> = emptyMap(),
    onJumpToAutoBots: () -> Unit = {},
    closedHedgeBaskets: List<com.sidecandle.app.db.HedgeBasketEntity> = emptyList(),
    modifier: Modifier = Modifier
) {
    // 0 = Trades, 1 = Signals, 2 = Alerts, 3 = Analytics
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var equityExpanded by rememberSaveable { mutableStateOf(true) }
    var equityTimeframeName by rememberSaveable { mutableStateOf(EquityTimeframe.ALL.name) }
    val equityTimeframe = runCatching { EquityTimeframe.valueOf(equityTimeframeName) }.getOrDefault(EquityTimeframe.ALL)
    var showTradeFilters by rememberSaveable { mutableStateOf(false) }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedTypeName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedInstrument by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedStrategy by rememberSaveable { mutableStateOf<String?>(null) }
    var tradeDateFilterName by rememberSaveable { mutableStateOf(TradeDateFilter.ALL.name) }
    var tradeModeFilterName by rememberSaveable { mutableStateOf(TradeModeFilter.ALL.name) }
    var tradeInstrumentFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var setupTagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectedAlertId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    var journalEditTarget by remember { mutableStateOf<JournalEditTarget?>(null) }

    val tradeDateFilter = runCatching { TradeDateFilter.valueOf(tradeDateFilterName) }.getOrDefault(TradeDateFilter.ALL)
    val tradeModeFilter = runCatching { TradeModeFilter.valueOf(tradeModeFilterName) }.getOrDefault(TradeModeFilter.ALL)

    fun tradeKeyForPosition(pos: BrokerPositionEntity): String =
        sanitizeFirestoreDocId(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "trd")

    val tradeInstruments = remember(closedBrokerPositions, cloudTradeBackups, trades, openBrokerPositions) {
        (closedBrokerPositions.map { it.symbol } +
            cloudTradeBackups.map { it.symbol } +
            trades.map { it.symbol } +
            openBrokerPositions.map { it.symbol })
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }

    fun matchesDate(epochMs: Long): Boolean {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dt = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        return when (tradeDateFilter) {
            TradeDateFilter.ALL -> true
            TradeDateFilter.TODAY -> dt == today
            TradeDateFilter.LAST_7D -> !dt.isBefore(today.minusDays(7))
            TradeDateFilter.LAST_30D -> !dt.isBefore(today.minusDays(30))
        }
    }

    fun matchesMode(strategyName: String): Boolean {
        val isManual = strategyName.contains("Manual", ignoreCase = true) ||
            strategyName.equals(TradeOrigin.MANUAL.name, ignoreCase = true)
        return when (tradeModeFilter) {
            TradeModeFilter.ALL -> true
            TradeModeFilter.MANUAL -> isManual
            TradeModeFilter.AUTO -> !isManual
        }
    }

    fun matchesSetupTag(tradeKey: String): Boolean {
        val tag = setupTagFilter ?: return true
        val entry = journalByTradeKey[tradeKey] ?: return false
        return entry.setupTags.any { it.equals(tag, ignoreCase = true) }
    }

    val filteredClosedPositions = remember(closedBrokerPositions, tradeDateFilter, tradeModeFilter, tradeInstrumentFilter, setupTagFilter, journalByTradeKey) {
        closedBrokerPositions.filter { pos ->
            matchesDate(pos.closedAtEpochMs ?: pos.updatedAtEpochMs) &&
                matchesMode(pos.strategyName) &&
                (tradeInstrumentFilter == null || pos.symbol.equals(tradeInstrumentFilter, ignoreCase = true)) &&
                matchesSetupTag(tradeKeyForPosition(pos))
        }
    }

    val localClosedKeys = remember(closedBrokerPositions) {
        closedBrokerPositions.map { tradeKeyForPosition(it) }.toSet()
    }

    val restoredCloudBackups = remember(cloudTradeBackups, localClosedKeys, tradeDateFilter, tradeModeFilter, tradeInstrumentFilter, setupTagFilter, journalByTradeKey) {
        cloudTradeBackups.filter { backup ->
            val key = sanitizeFirestoreDocId(backup.brokerOrderId.ifBlank { backup.id }, "trd")
            key !in localClosedKeys &&
                matchesDate(backup.closedAtEpochMs) &&
                matchesMode(backup.strategyName) &&
                (tradeInstrumentFilter == null || backup.symbol.equals(tradeInstrumentFilter, ignoreCase = true)) &&
                matchesSetupTag(key)
        }
    }

    val filteredLegacyTrades = remember(trades, tradeDateFilter, tradeModeFilter, tradeInstrumentFilter, setupTagFilter) {
        if (setupTagFilter != null) emptyList()
        else trades.filter { tr ->
            matchesDate(tr.executedAtEpochMs) &&
                matchesMode(tr.strategyName) &&
                (tradeInstrumentFilter == null || tr.symbol.equals(tradeInstrumentFilter, ignoreCase = true))
        }
    }

    LaunchedEffect(pendingDetailAlertId, alerts) {
        if (pendingDetailAlertId != null && alerts.any { it.id == pendingDetailAlertId }) {
            selectedTab = 2
            inspectedAlertId = pendingDetailAlertId
            onConsumePendingDetailAlertId()
        }
    }

    val selectedType = selectedTypeName?.let { TradingAlertType.fromRaw(it) }
    val availableInstruments = remember(alerts) {
        alerts.map { it.instrument }.filter { it.isNotBlank() && it != "--" }.distinct().sorted()
    }
    val availableStrategies = remember(alerts) {
        alerts.map { it.strategyName }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filteredAlerts = remember(alerts, searchQuery, selectedType, selectedInstrument, selectedStrategy) {
        val q = searchQuery.trim().lowercase(Locale.US)
        alerts.filter { alert ->
            val typeOk = selectedType == null || TradingAlertType.fromRaw(alert.alertType) == selectedType
            val instOk = selectedInstrument == null || alert.instrument == selectedInstrument
            val stratOk = selectedStrategy == null || alert.strategyName == selectedStrategy
            val queryOk = q.isBlank() ||
                alert.title.lowercase(Locale.US).contains(q) ||
                alert.instrument.lowercase(Locale.US).contains(q) ||
                alert.strategyName.lowercase(Locale.US).contains(q) ||
                alert.reason.lowercase(Locale.US).contains(q)
            typeOk && instOk && stratOk && queryOk
        }
    }

    val inspectedAlert = remember(inspectedAlertId, alerts) {
        inspectedAlertId?.let { id -> alerts.firstOrNull { it.id == id } }
    }

    val closedPnl = remember(filteredClosedPositions, restoredCloudBackups, filteredLegacyTrades) {
        if (filteredClosedPositions.isNotEmpty() || restoredCloudBackups.isNotEmpty()) {
            filteredClosedPositions.mapNotNull { it.realizedPnlUsd }.sum() +
                restoredCloudBackups.sumOf { it.realizedPnlUsd }
        } else {
            filteredLegacyTrades.mapNotNull { it.profitLossUsd }.sum()
        }
    }
    val totalClosedCount = if (filteredClosedPositions.isNotEmpty() || restoredCloudBackups.isNotEmpty()) {
        filteredClosedPositions.size + restoredCloudBackups.size
    } else {
        filteredLegacyTrades.size
    }
    val winsCount = if (filteredClosedPositions.isNotEmpty() || restoredCloudBackups.isNotEmpty()) {
        filteredClosedPositions.count { (it.realizedPnlUsd ?: 0.0) > 0.0 } +
            restoredCloudBackups.count { it.realizedPnlUsd > 0.0 }
    } else {
        filteredLegacyTrades.count { (it.profitLossUsd ?: 0.0) > 0.0 }
    }
    val winRatePct = if (totalClosedCount > 0) (winsCount * 100.0) / totalClosedCount else 0.0
    val closedPnlColor = when {
        closedPnl > 0.0 -> BullishEmerald
        closedPnl < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }

    val activeFilterCount = listOf(
        tradeDateFilter != TradeDateFilter.ALL,
        tradeModeFilter != TradeModeFilter.ALL,
        tradeInstrumentFilter != null,
        setupTagFilter != null
    ).count { it }

    val normalizedAllTrades = remember(closedBrokerPositions, cloudTradeBackups, trades) {
        HistoryAnalyticsCalculator.normalizeTrades(
            closedPositions = closedBrokerPositions,
            cloudBackups = cloudTradeBackups,
            legacyTrades = trades,
            keyProvider = { tradeKeyForPosition(it) },
            backupKeyProvider = { sanitizeFirestoreDocId(it.brokerOrderId.ifBlank { it.id }, "trd") }
        )
    }
    val analyticsSummary = remember(normalizedAllTrades, equityTimeframe, currentEquityUsd) {
        HistoryAnalyticsCalculator.compute(
            allTrades = normalizedAllTrades,
            timeframe = equityTimeframe,
            currentEquityUsd = currentEquityUsd
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 840.dp),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. V3.0 Strategy Contribution Donut, Equity/Drawdown Toggle Curve & Strategies Breakdown
        item(key = "v3_insights_overview") {
            InsightsOverviewSection(
                closedPositions = closedBrokerPositions,
                onPauseBotHint = onJumpToAutoBots
            )
        }

        // 1. Clean 3-Column KPI Header matching reference (Win Rate | Closed | Open) with count-up
        item(key = "history_summary_header") {
            val animWinRate = rememberCountUpDouble(winRatePct, startFromZero = true)
            val animClosed = rememberCountUpInt(totalClosedCount)
            val animOpen = rememberCountUpInt(openBrokerPositions.size)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(vertical = 18.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Win Rate",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = String.format(Locale.US, "%.0f%%", animWinRate),
                            style = MaterialTheme.typography.headlineSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = if (winRatePct >= 50.0 || totalClosedCount == 0) BullishEmerald else BullishEmerald
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(0.8.dp)
                            .fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Closed",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$animClosed",
                            style = MaterialTheme.typography.headlineSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(0.8.dp)
                            .fillMaxHeight()
                            .padding(vertical = 4.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Open",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$animOpen",
                            style = MaterialTheme.typography.headlineSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // 2. 4-Option Segmented Pill Switch (Trades | Signals | Alerts | Analytics)
        item(key = "history_segment_switcher") {
            SegmentedPillSwitch(
                options = listOf(
                    "Trades",
                    "Signals",
                    "Alerts",
                    "Analytics"
                ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                testTagPrefix = "history_segment"
            )
        }

        when (selectedTab) {
            // TAB 0: TRADES (Open + Closed + Compact Filter Pill)
            0 -> {
                item(key = "trade_filters_expandable") {
                    val filterSummary = buildString {
                        append("Filter: ")
                        append(tradeInstrumentFilter ?: "All Pairs")
                        append(" · ")
                        append(
                            when {
                                tradeModeFilter != TradeModeFilter.ALL -> tradeModeFilter.label
                                tradeDateFilter != TradeDateFilter.ALL -> tradeDateFilter.label
                                else -> "All Status"
                            }
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { showTradeFilters = !showTradeFilters },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(
                                    0.9.dp,
                                    if (activeFilterCount > 0 || showTradeFilters) BullishEmerald.copy(alpha = 0.55f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("history_filters_toggle")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Tune,
                                        contentDescription = "Filter trades",
                                        tint = if (activeFilterCount > 0) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = filterSummary,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val chevronRot by animateFloatAsState(
                                        targetValue = if (showTradeFilters) 180f else 0f,
                                        animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
                                        label = "history_filter_chevron"
                                    )
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp).rotate(chevronRot)
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                IconButton(
                                    onClick = onSyncCloudNow,
                                    modifier = Modifier.testTag("history_cloud_sync_button")
                                ) {
                                    Icon(
                                        imageVector = if (isCloudSyncing) Icons.Filled.CloudSync else Icons.Filled.CloudDone,
                                        contentDescription = "Sync trade journal and history to cloud",
                                        tint = if (isCloudSyncing) GoldAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onExportCsv,
                                    modifier = Modifier.testTag("export_csv_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = stringResource(R.string.action_export_csv),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showTradeFilters,
                            enter = fadeIn(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)) +
                                expandVertically(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)),
                            exit = fadeOut(tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve)) +
                                shrinkVertically(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve))
                        ) {
                            TerminalCard {
                        Text("Period", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            TradeDateFilter.entries.forEach { df ->
                                FilterChip(
                                    selected = tradeDateFilter == df,
                                    onClick = { tradeDateFilterName = df.name },
                                    label = { Text(df.label) }
                                )
                            }
                        }

                        Text("Source", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TradeModeFilter.entries.forEach { mf ->
                                FilterChip(
                                    selected = tradeModeFilter == mf,
                                    onClick = { tradeModeFilterName = mf.name },
                                    label = { Text(mf.label) }
                                )
                            }
                        }

                        if (tradeInstruments.isNotEmpty()) {
                            Text("Symbol", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = tradeInstrumentFilter == null,
                                    onClick = { tradeInstrumentFilter = null },
                                    label = { Text("All") }
                                )
                                tradeInstruments.forEach { sym ->
                                    FilterChip(
                                        selected = tradeInstrumentFilter == sym,
                                        onClick = { tradeInstrumentFilter = sym },
                                        label = { Text(sym, fontFamily = JetBrainsMonoFontFamily) }
                                    )
                                }
                            }
                        }

                        Text("Journal Setup Tag", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            FilterChip(
                                selected = setupTagFilter == null,
                                onClick = { setupTagFilter = null },
                                label = { Text("All Setups") }
                            )
                            JournalTagCatalog.SETUP_TAGS.forEach { tag ->
                                FilterChip(
                                    selected = setupTagFilter == tag,
                                    onClick = { setupTagFilter = if (setupTagFilter == tag) null else tag },
                                    label = { Text(tag) }
                                )
                            }
                            }
                        }
                        }
                    }
                }

                if (openBrokerPositions.isNotEmpty()) {
                    item(key = "open_trades_section_label") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Open Trades (${openBrokerPositions.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = DiagnosticCyan
                            )
                            OutlinedButton(
                                onClick = onOpenLivePositions,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("history_open_positions_manager_button")
                            ) {
                                Text("Manage All", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    items(openBrokerPositions, key = { "open_${it.id}" }) { pos ->
                        LivePositionCard(
                            position = pos,
                            onModifySlTp = onOpenLivePositions,
                            onClose = { onClosePosition(pos.id) },
                            onInspect = onOpenLivePositions
                        )
                    }
                }

                if (closedHedgeBaskets.isNotEmpty()) {
                    item(key = "hedge_baskets_section_label") {
                        Text(
                            text = "Hedged Basket Cycles (${closedHedgeBaskets.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = GoldAmber
                        )
                    }
                    items(closedHedgeBaskets, key = { "hb_closed_${it.basketId}" }) { hb ->
                        var expanded by remember(hb.basketId) { mutableStateOf(false) }
                        val durationSec = ((hb.closedAtEpochMs - hb.openedAtEpochMs) / 1000L).coerceAtLeast(0L)
                        val durText = if (durationSec >= 3600) "${durationSec / 3600}h ${(durationSec % 3600) / 60}m"
                        else if (durationSec >= 60) "${durationSec / 60}m ${durationSec % 60}s"
                        else "${durationSec}s"
                        val pnlCol = if (hb.netPnlUsd >= 0.0) BullishEmerald else BearishCrimson
                        val journalKey = hb.journalKey.ifBlank { "basket_${hb.basketId}" }
                        val hPalette = com.example.ui.theme.SideCandleTheme.palette
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = hPalette.cardSurface,
                            border = BorderStroke(1.dp, hPalette.hairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded = !expanded }
                                .testTag("history_hedge_basket_${hb.basketId}")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${hb.basketId} · ${hb.symbol} (${hb.manualLegCount} You + ${hb.botLegCount} Bot)",
                                            style = MaterialTheme.typography.labelLarge.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = hPalette.textPrimary
                                        )
                                        Text(
                                            text = "${hb.closeReason} · $durText${if (hb.closeByUsed) " · Close By" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "${if (hb.netPnlUsd >= 0.0) "+" else ""}$${String.format(Locale.US, "%.2f", hb.netPnlUsd)}",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = pnlCol
                                    )
                                }
                                if (expanded) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                    Text(
                                        text = "Leg 1: ${hb.leg1Direction} ${String.format(Locale.US, "%.2f", hb.leg1LotSize)} @ ${hb.leg1EntryPrice} (#${hb.leg1TicketId.takeLast(6)})",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                    Text(
                                        text = "Spread: $${String.format(Locale.US, "%.2f", hb.totalSpreadUsd)} · Swap: $${String.format(Locale.US, "%.2f", hb.totalSwapUsd)} · Comm: $${String.format(Locale.US, "%.2f", hb.totalCommissionUsd)}",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(
                                        onClick = {
                                            journalEditTarget = JournalEditTarget(
                                                tradeKey = journalKey,
                                                symbol = hb.symbol,
                                                direction = "BASKET",
                                                pnlSummary = String.format(Locale.US, "%+.2f USD", hb.netPnlUsd)
                                            )
                                        }
                                    ) {
                                        Text(
                                            text = if (journalByTradeKey[journalKey] != null) "Edit Basket Journal Note" else "Add Basket Journal Note",
                                            color = GoldAmber
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (filteredClosedPositions.isEmpty() && restoredCloudBackups.isEmpty() && filteredLegacyTrades.isEmpty()) {
                    if (openBrokerPositions.isEmpty()) {
                        item(key = "trades_empty") {
                            EmptyStateCard(
                                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                                title = if (setupTagFilter != null) "No trades with \"$setupTagFilter\" tag" else "No trade history yet",
                                description = if (setupTagFilter != null) {
                                    "Add journal notes and setup tags to your closed trades to review performance by setup."
                                } else {
                                    "Your completed manual and automated paper trades will appear here with realized P/L and cloud-synced journal notes."
                                },
                                accentColor = DiagnosticCyan
                            )
                        }
                    }
                } else {
                    item(key = "closed_trades_section_label") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Closed Trades ($totalClosedCount)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (journalByTradeKey.isNotEmpty()) {
                                Text(
                                    text = "${journalByTradeKey.size} journaled",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GoldAmber
                                )
                            }
                        }
                    }
                    if (filteredClosedPositions.isNotEmpty() || restoredCloudBackups.isNotEmpty()) {
                        itemsIndexed(filteredClosedPositions, key = { _, pos -> "closed_${pos.id}" }) { idx, pos ->
                            val tradeKey = tradeKeyForPosition(pos)
                            StaggeredFadeSlideItem(index = idx, key = "closed_anim_${pos.id}_$tradeDateFilterName") {
                                ClosedPositionRowCard(
                                    pos = pos,
                                    journalEntry = journalByTradeKey[tradeKey],
                                    onEditJournal = {
                                        journalEditTarget = JournalEditTarget(
                                            tradeKey = tradeKey,
                                            symbol = pos.symbol,
                                            direction = pos.direction,
                                            pnlSummary = String.format(Locale.US, "%+.2f USD", pos.realizedPnlUsd ?: 0.0)
                                        )
                                    }
                                )
                            }
                        }
                        itemsIndexed(restoredCloudBackups, key = { _, b -> "cloud_${b.brokerOrderId.ifBlank { b.id }}" }) { idx, backup ->
                            val tradeKey = sanitizeFirestoreDocId(backup.brokerOrderId.ifBlank { backup.id }, "trd")
                            StaggeredFadeSlideItem(index = idx, key = "cloud_anim_${tradeKey}_$tradeDateFilterName") {
                                CloudBackupTradeRowCard(
                                    backup = backup,
                                    journalEntry = journalByTradeKey[tradeKey],
                                    onEditJournal = {
                                        journalEditTarget = JournalEditTarget(
                                            tradeKey = tradeKey,
                                            symbol = backup.symbol,
                                            direction = backup.direction,
                                            pnlSummary = String.format(Locale.US, "%+.2f USD", backup.realizedPnlUsd)
                                        )
                                    }
                                )
                            }
                        }
                    } else {
                        itemsIndexed(filteredLegacyTrades, key = { _, tr -> "legacy_${tr.id}" }) { idx, tr ->
                            StaggeredFadeSlideItem(index = idx, key = "legacy_anim_${tr.id}_$tradeDateFilterName") {
                                LegacyTradeRowCard(tr)
                            }
                        }
                    }
                }
            }

            // TAB 1: SIGNALS
            1 -> {
                if (brokerSignals.isEmpty()) {
                    item(key = "signals_empty") {
                        EmptyStateCard(
                            icon = Icons.Filled.AutoGraph,
                            title = "No strategy signals yet",
                            description = "Start signal monitoring on the Chart tab to detect live BUY and SELL setups.",
                            accentColor = BullishEmerald
                        )
                    }
                } else {
                    itemsIndexed(brokerSignals, key = { _, sig -> "sig_${sig.id}" }) { idx, sig ->
                        StaggeredFadeSlideItem(index = idx, key = "sig_anim_${sig.id}") {
                            BrokerSignalHistoryCard(
                                signal = sig,
                                onApprove = { onApproveSignal(sig.id) },
                                onDismiss = { onDismissSignal(sig.id) }
                            )
                        }
                    }
                }
            }

            // TAB 2: ALERTS
            2 -> {
                alertHistoryItems(
                    allAlerts = alerts,
                    filteredAlerts = filteredAlerts,
                    todayTotal = todayAlertsCount,
                    todayBuy = todayBuyAlertsCount,
                    todaySell = todaySellAlertsCount,
                    searchQuery = searchQuery,
                    selectedType = selectedType,
                    selectedInstrument = selectedInstrument,
                    selectedStrategy = selectedStrategy,
                    availableInstruments = availableInstruments,
                    availableStrategies = availableStrategies,
                    onSearchQueryChange = { searchQuery = it },
                    onSelectType = { selectedTypeName = it?.name },
                    onSelectInstrument = { selectedInstrument = it },
                    onSelectStrategy = { selectedStrategy = it },
                    onOpenAlertSettings = onOpenAlertSettings,
                    onRequestClearAll = { showClearAllConfirm = true },
                    onOpenDetail = { inspectedAlertId = it.id },
                    onDeleteAlert = onDeleteAlert
                )
            }

            // TAB 3: ANALYTICS
            else -> {
                historyAnalyticsItems(
                    summary = analyticsSummary,
                    onJumpToAutoBots = onJumpToAutoBots
                )
            }
        }
    }

    if (inspectedAlert != null) {
        AlertDetailDialog(
            alert = inspectedAlert,
            onDismissDialog = { inspectedAlertId = null },
            onAcknowledge = onAcknowledgeAlert,
            onDismissAlert = onDismissAlert,
            onViewChart = { onOpenChartForSymbol(inspectedAlert.instrument) },
            onDelete = onDeleteAlert
        )
    }

    if (showClearAllConfirm) {
        ClearAlertsConfirmDialog(
            count = alerts.size,
            onDismiss = { showClearAllConfirm = false },
            onConfirm = {
                showClearAllConfirm = false
                onClearAllAlerts()
            }
        )
    }

    journalEditTarget?.let { target ->
        val existing = journalByTradeKey[target.tradeKey]
        TradeJournalEditorDialog(
            tradeKey = target.tradeKey,
            symbol = target.symbol,
            direction = target.direction,
            pnlSummary = target.pnlSummary,
            existingEntry = existing,
            snapshot = tradeSnapshotsByKey[target.tradeKey],
            onSave = { setupTags, disciplineTags, rating, notes ->
                journalEditTarget = null
                onSaveJournalEntry(
                    target.tradeKey,
                    target.symbol,
                    target.direction,
                    setupTags,
                    disciplineTags,
                    rating,
                    notes
                )
            },
            onDelete = if (existing != null) {
                {
                    journalEditTarget = null
                    onDeleteJournalEntry(target.tradeKey)
                }
            } else {
                null
            },
            onDismiss = { journalEditTarget = null }
        )
    }
}

@Composable
private fun ClosedPositionRowCard(
    pos: BrokerPositionEntity,
    journalEntry: TradeJournalEntry?,
    onEditJournal: () -> Unit
) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }
    val isBuy = pos.direction.equals("BUY", ignoreCase = true)
    val pnl = pos.realizedPnlUsd ?: 0.0
    val pnlColor = when {
        pnl > 0.0 -> BullishEmerald
        pnl < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val formattedPnl = if (pnl >= 0.0) String.format(Locale.US, "+$%.2f", pnl)
    else String.format(Locale.US, "-$%.2f", kotlin.math.abs(pnl))

    TerminalCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = pos.symbol,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                        shape = CircleShape
                    ) {
                        Text(
                            text = pos.direction.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isBuy) BullishEmerald else BearishCrimson,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.2f", pos.lotSize)} lots",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = formattedPnl,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = pnlColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${SmartAlertEngine.formatPrice(pos.entryPrice)} → ${pos.exitPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatter.format(Instant.ofEpochMilli(pos.closedAtEpochMs ?: pos.updatedAtEpochMs)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            TradeJournalFooter(
                journalEntry = journalEntry,
                tradeTagId = "closed_${pos.id}",
                onEditJournal = onEditJournal
            )
        }
    }
}

@Composable
private fun CloudBackupTradeRowCard(
    backup: TradeHistoryBackup,
    journalEntry: TradeJournalEntry?,
    onEditJournal: () -> Unit
) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }
    val isBuy = backup.direction.equals("BUY", ignoreCase = true)
    val pnl = backup.realizedPnlUsd
    val pnlColor = when {
        pnl > 0.0 -> BullishEmerald
        pnl < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val formattedPnl = if (pnl >= 0.0) String.format(Locale.US, "+$%.2f", pnl)
    else String.format(Locale.US, "-$%.2f", kotlin.math.abs(pnl))

    TerminalCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = backup.symbol,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                        shape = CircleShape
                    ) {
                        Text(
                            text = backup.direction.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isBuy) BullishEmerald else BearishCrimson,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.2f", backup.lotSize)} lots",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = "Restored from cloud backup",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = formattedPnl,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = pnlColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${SmartAlertEngine.formatPrice(backup.entryPrice)} → ${SmartAlertEngine.formatPrice(backup.exitPrice)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatter.format(Instant.ofEpochMilli(backup.closedAtEpochMs)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            TradeJournalFooter(
                journalEntry = journalEntry,
                tradeTagId = "cloud_${backup.brokerOrderId.ifBlank { backup.id }}",
                onEditJournal = onEditJournal
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TradeJournalFooter(
    journalEntry: TradeJournalEntry?,
    tradeTagId: String,
    onEditJournal: () -> Unit
) {
    if (journalEntry != null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (journalEntry.ratingInt > 0) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(journalEntry.ratingInt.coerceIn(1, 5)) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = null,
                                tint = GoldAmber,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Journaled",
                        style = MaterialTheme.typography.labelSmall,
                        color = GoldAmber
                    )
                }

                Surface(
                    onClick = onEditJournal,
                    shape = CircleShape,
                    color = BullishEmeraldContainer,
                    border = BorderStroke(0.8.dp, BullishEmerald.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("journal_edit_$tradeTagId")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Edit trade journal",
                            tint = BullishEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "Journal ✓",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = BullishEmerald
                        )
                    }
                }
            }

            if (journalEntry.setupTags.isNotEmpty() || journalEntry.disciplineTags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    journalEntry.setupTags.forEach { tag ->
                        StatusBadge(
                            label = tag,
                            containerColor = BullishEmeraldContainer,
                            contentColor = BullishEmerald
                        )
                    }
                    journalEntry.disciplineTags.forEach { tag ->
                        StatusBadge(
                            label = tag,
                            containerColor = GoldAmberContainer,
                            contentColor = GoldAmber
                        )
                    }
                }
            }

            if (journalEntry.notes.isNotBlank()) {
                Text(
                    text = journalEntry.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onEditJournal,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("journal_add_$tradeTagId")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Add trade journal note",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        "Journal",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LegacyTradeRowCard(trade: TradeHistoryEntity) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }
    val isBuy = trade.direction.equals("BUY", ignoreCase = true)
    val pnl = trade.profitLossUsd ?: 0.0
    val pnlColor = when {
        pnl > 0.0 -> BullishEmerald
        pnl < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val formattedPnl = if (pnl >= 0.0) String.format(Locale.US, "+$%.2f", pnl)
    else String.format(Locale.US, "-$%.2f", kotlin.math.abs(pnl))

    TerminalCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = trade.symbol,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    color = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                    shape = CircleShape
                ) {
                    Text(
                        text = trade.direction.uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isBuy) BullishEmerald else BearishCrimson,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = "${String.format(Locale.US, "%.2f", trade.lotSize)} lots",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = formattedPnl,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = pnlColor
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = trade.strategyName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = formatter.format(Instant.ofEpochMilli(trade.executedAtEpochMs)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BrokerSignalHistoryCard(
    signal: BrokerSignalEntity,
    onApprove: () -> Unit,
    onDismiss: () -> Unit
) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }
    val isBuy = signal.direction.equals("BUY", ignoreCase = true)
    val accent = if (isBuy) BullishEmerald else BearishCrimson
    val badgeBg = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer
    val canApprove = signal.approvalStatus == "DETECTED" || signal.approvalStatus == "REJECTED"

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = signal.symbol,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        color = badgeBg,
                        shape = CircleShape
                    ) {
                        Text(
                            text = signal.direction.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = signal.timeframe,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusBadge(
                    label = signal.approvalStatus,
                    containerColor = when (signal.approvalStatus) {
                        "EXECUTED" -> BullishEmeraldContainer
                        "REJECTED" -> BearishCrimsonContainer
                        else -> GoldAmberContainer
                    },
                    contentColor = when (signal.approvalStatus) {
                        "EXECUTED" -> BullishEmerald
                        "REJECTED" -> BearishCrimson
                        else -> GoldAmber
                    }
                )
            }

            Text(
                text = "${signal.strategyName} · ${signal.reason}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                thickness = 0.8.dp
            )

            KeyValueRow("Entry / Lot", "${SmartAlertEngine.formatPrice(signal.entryPrice)} · ${String.format(Locale.US, "%.2f", signal.lotSize)}")
            KeyValueRow("Time", formatter.format(Instant.ofEpochMilli(signal.triggeredAtEpochMs)))

            if (canApprove) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onApprove,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("history_approve_signal_${signal.id}")
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Approve Trade", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("history_dismiss_signal_${signal.id}")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
