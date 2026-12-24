package com.sidecandle.app.ui.customstrategy

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.example.ui.theme.TerminalSurfaceElevated
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.customstrategy.BacktestResult
import com.sidecandle.app.customstrategy.BacktestTradeRecord
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeStatus
import com.sidecandle.app.customstrategy.DatasetSummary
import com.sidecandle.app.customstrategy.OhlcvCsvParser
import com.sidecandle.app.customstrategy.StrategyDefaults
import com.sidecandle.app.customstrategy.StrategyExecutionMode
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.db.BacktestReportEntity
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.CustomStrategyLogEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.SideCandleViewModel
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class StudioDetailTab(val label: String) {
    LIVE_MONITOR("Live Monitor"),
    BACKTEST("Backtest"),
    PAPER_TRADING("Paper Mode")
}

@Composable
fun CustomStrategyMonitorAndBacktestScreen(
    strategyId: Long,
    state: SideCandleUiState,
    onEditCode: (Long) -> Unit,
    onToggleEnabled: (CustomStrategyEntity, Boolean) -> Unit,
    onChangeExecutionMode: (CustomStrategyEntity, StrategyExecutionMode, Boolean) -> Unit,
    onImportOhlcvCsv: (csvContent: String, symbol: String, timeframe: String, datasetLabel: String) -> Unit,
    onDeleteDataset: (String) -> Unit,
    onRunBacktest: (CustomStrategyEntity, String) -> Unit,
    onClearPaperTrades: (Long) -> Unit,
    onClearLogs: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    onStartBot: (CustomStrategyEntity) -> Unit = { onToggleEnabled(it, true) },
    onPauseBot: (CustomStrategyEntity) -> Unit = { onToggleEnabled(it, false) },
    onStopBot: (CustomStrategyEntity) -> Unit = { onToggleEnabled(it, false) },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val strategy = state.customStrategies.firstOrNull { it.id == strategyId }
    if (strategy == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            EmptyStateCard(
                icon = Icons.Filled.Sensors,
                title = "Strategy Not Found",
                description = "Select or create a custom strategy from My Strategies."
            )
        }
        return
    }

    var selectedTab by rememberSaveable { mutableStateOf(StudioDetailTab.LIVE_MONITOR) }
    var selectedDatasetLabel by rememberSaveable {
        mutableStateOf(
            state.datasetSummaries.firstOrNull()?.datasetLabel
                ?: SideCandleViewModel.CURRENT_CHART_DATASET_KEY
        )
    }
    var showLiveConfirm by rememberSaveable { mutableStateOf(false) }

    // Pending CSV import metadata modal
    var pendingCsvText by remember { mutableStateOf<String?>(null) }
    var csvSymbol by rememberSaveable { mutableStateOf(StrategyDefaults.parseInstruments(strategy.instrumentsCsv).firstOrNull() ?: "XAUUSD") }
    var csvTimeframe by rememberSaveable { mutableStateOf(strategy.timeframe) }
    var csvLabel by rememberSaveable { mutableStateOf("Imported CSV") }

    val csvPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!text.isNullOrBlank()) {
                    pendingCsvText = text
                    csvLabel = (uri.lastPathSegment?.substringAfterLast("/")?.substringBeforeLast(".") ?: "Imported CSV").take(40)
                } else {
                    onShowMessage("Selected CSV file is empty.")
                }
            }.onFailure { err ->
                onShowMessage("Could not read CSV file: ${err.message}")
            }
        }
    }

    val datasets = state.datasetSummaries
    val liveChartAvailable = state.marketSnapshot.candles.size >= 5
    val isLiveChartSelected = selectedDatasetLabel == SideCandleViewModel.CURRENT_CHART_DATASET_KEY ||
        datasets.none { it.datasetLabel == selectedDatasetLabel }
    val effectiveDataset = if (isLiveChartSelected) null else datasets.firstOrNull { it.datasetLabel == selectedDatasetLabel }
    val canRunBacktest = !state.isBacktesting && (effectiveDataset != null || liveChartAvailable)
    val strategyReports = remember(state.backtestReports, strategy.id) {
        state.backtestReports.filter { it.strategyId == strategy.id }
    }
    val strategyPaperTrades = remember(state.paperTrades, strategy.id) {
        state.paperTrades.filter { it.strategyId == strategy.id }
    }
    val strategyLogs = remember(state.customStrategyLogs, strategy.id) {
        state.customStrategyLogs.filter { it.strategyId == strategy.id }
    }

    val mode = StrategyExecutionMode.fromRaw(strategy.executionMode)
    val lang = StrategyLanguage.fromRaw(strategy.language)
    val runtimeStatus = CustomStrategyRuntimeStatus.fromRaw(strategy.runtimeStatus)
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm:ss").withZone(ZoneId.systemDefault())
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 820.dp),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // HEADER SUMMARY CARD
        item(key = "header") {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(label = lang.shortBadge, containerColor = DiagnosticCyanContainer, contentColor = DiagnosticCyan)
                            StatusBadge(label = mode.badge, containerColor = modeBadgeBg(mode), contentColor = modeBadgeFg(mode))
                            val (statusBg, statusFg) = runtimeStatusColors(runtimeStatus)
                            StatusBadge(
                                label = runtimeStatus.label.uppercase(Locale.US),
                                containerColor = statusBg,
                                contentColor = statusFg,
                                showDot = strategy.isEnabled && !strategy.isPaused
                            )
                            StatusBadge(
                                label = "v${strategy.versionNumber}",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = strategy.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${strategy.instrumentsCsv} • ${strategy.timeframe} • Max ${strategy.lotSize} lot • Max ${strategy.maxOpenTrades} trades",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onEditCode(strategy.id) },
                        modifier = Modifier.testTag("detail_edit_code_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Edit, contentDescription = "Edit bot code", tint = DiagnosticCyan)
                    }
                }

                // Start / Pause / Stop Bot Controls
                val isRunning = strategy.isEnabled && !strategy.isPaused
                val isPaused = strategy.isEnabled && strategy.isPaused
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onStartBot(strategy) },
                        enabled = !isRunning,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("monitor_start_bot_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isPaused) "Resume" else "Start", fontWeight = FontWeight.Bold)
                    }
                    FilledTonalButton(
                        onClick = { onPauseBot(strategy) },
                        enabled = isRunning,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = GoldAmberContainer,
                            contentColor = GoldAmber
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("monitor_pause_bot_button")
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pause")
                    }
                    OutlinedButton(
                        onClick = { onStopBot(strategy) },
                        enabled = strategy.isEnabled,
                        shape = CircleShape,
                        border = BorderStroke(
                            1.dp,
                            if (strategy.isEnabled) BearishCrimson.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("monitor_stop_bot_button")
                    ) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = null,
                            tint = if (strategy.isEnabled) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Stop",
                            color = if (strategy.isEnabled) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Execution Mode Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StrategyExecutionMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = {
                                if (m == StrategyExecutionMode.LIVE_TRADING && !strategy.liveModeConfirmed) {
                                    showLiveConfirm = true
                                } else {
                                    onChangeExecutionMode(strategy, m, strategy.liveModeConfirmed)
                                }
                            },
                            label = { Text(m.badge) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = modeBadgeBg(m),
                                selectedLabelColor = modeBadgeFg(m)
                            )
                        )
                    }
                }
            }
        }

        // SEGMENTED STUDIO TABS
        item(key = "tabs") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioDetailTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    FilterChip(
                        selected = selected,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BullishEmeraldContainer,
                            selectedLabelColor = BullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_tab_${tab.name.lowercase()}")
                    )
                }
            }
        }

        when (selectedTab) {
            StudioDetailTab.LIVE_MONITOR -> {
                val openBotTrades = strategyPaperTrades.filter { it.status == "OPEN" }
                val closedBotTrades = strategyPaperTrades.filter { it.status == "CLOSED" }
                val realizedPnl = closedBotTrades.mapNotNull { it.profitLossUsd }.sum()
                val livePrice = state.marketSnapshot.currentPrice
                val floatingPnl = openBotTrades.sumOf { t ->
                    val ref = if (livePrice != null &&
                        t.symbol.equals(state.marketSnapshot.symbol, ignoreCase = true)
                    ) livePrice else t.entryPrice
                    val diff = if (t.direction.equals("BUY", ignoreCase = true)) ref - t.entryPrice else t.entryPrice - ref
                    diff * t.lotSize * 100.0
                }

                item(key = "live_pnl_metrics") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCell(
                            label = "Open Positions",
                            value = "${openBotTrades.size}/${strategy.maxOpenTrades}",
                            accentColor = GoldAmber,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Floating P/L",
                            value = String.format(Locale.US, "%+.2f", floatingPnl),
                            valueColor = if (floatingPnl >= 0.0) BullishEmerald else BearishCrimson,
                            accentColor = if (floatingPnl >= 0.0) BullishEmerald else BearishCrimson,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Closed P/L",
                            value = String.format(Locale.US, "%+.2f", realizedPnl),
                            valueColor = if (realizedPnl >= 0.0) BullishEmerald else BearishCrimson,
                            accentColor = DiagnosticCyan,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item(key = "live_monitor_card") {
                    val (sigBg, sigFg) = signalColors(strategy.lastSignal)
                    TerminalCard {
                        SectionHeader(
                            title = "Live Bot Telemetry",
                            subtitle = "Isolated :strategy_sandbox • Risk Firewall Active",
                            icon = Icons.Filled.Sensors,
                            iconTint = BullishEmerald,
                            trailing = {
                                StatusBadge(label = strategy.lastSignal, containerColor = sigBg, contentColor = sigFg)
                            }
                        )
                        KeyValueRow(label = "Status", value = runtimeStatus.label)
                        KeyValueRow(label = "Instruments / TF", value = "${strategy.instrumentsCsv} • ${strategy.timeframe}")
                        KeyValueRow(label = "Market Condition", value = strategy.lastMarketCondition, valueColor = DiagnosticCyan)
                        KeyValueRow(
                            label = "Risk Limits",
                            value = "SL ${if (strategy.requireStopLoss) "Required" else "Optional"} • Max Loss $${strategy.maxDailyLossUsd.toInt()} • Spread <= ${strategy.maxSpreadPoints.toInt()}pt"
                        )
                        KeyValueRow(
                            label = "Last Execution",
                            value = strategy.lastExecutedAtEpochMs?.let { timeFormatter.format(Instant.ofEpochMilli(it)) } ?: "Not executed yet"
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        TelemetryBlock(title = "Latest Bot Note / Reason", body = strategy.lastSignalReason, accent = sigFg)
                        TelemetryBlock(title = "Checking", body = strategy.lastCheckingText, accent = DiagnosticCyan)

                        if (!strategy.lastErrorReport.isNullOrBlank()) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = BearishCrimsonContainer.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(imageVector = Icons.Filled.WarningAmber, contentDescription = null, tint = BearishCrimson, modifier = Modifier.size(18.dp))
                                    val linePrefix = strategy.lastErrorLine?.let { "Line $it • " } ?: ""
                                    Text(
                                        text = "Sandbox Error ($linePrefix${runtimeStatus.label}): ${strategy.lastErrorReport}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = BearishCrimson
                                    )
                                }
                            }
                        }
                    }
                }

                if (openBotTrades.isNotEmpty()) {
                    item(key = "live_open_positions_header") {
                        SectionHeader(
                            title = "Bot Open Positions (${openBotTrades.size})",
                            subtitle = "Virtual paper entries opened by this bot",
                            icon = Icons.Filled.Science,
                            iconTint = GoldAmber
                        )
                    }
                    items(openBotTrades, key = { "open_${it.id}" }) { trade ->
                        PaperTradeRow(trade = trade, formatter = timeFormatter)
                    }
                }

                item(key = "logs_header") {
                    SectionHeader(
                        title = "Live Log Console (${strategyLogs.size})",
                        subtitle = "self.log() output, risk firewall blocks & line-numbered faults",
                        icon = Icons.Filled.Terminal,
                        iconTint = DiagnosticCyan,
                        trailing = {
                            if (strategyLogs.isNotEmpty()) {
                                TextButton(onClick = { onClearLogs(strategy.id) }) {
                                    Text("Clear")
                                }
                            }
                        }
                    )
                }

                if (strategyLogs.isEmpty()) {
                    item(key = "logs_empty") {
                        EmptyStateCard(
                            icon = Icons.Filled.Terminal,
                            title = "Console Idle",
                            description = "Press Start to execute on_init / on_tick / on_bar on live market data, or run a Backtest to inspect execution logs."
                        )
                    }
                } else {
                    items(strategyLogs.take(40), key = { it.id }) { log ->
                        CustomStrategyLogRow(log = log, formatter = timeFormatter)
                    }
                }
            }

            StudioDetailTab.BACKTEST -> {
                item(key = "dataset_picker") {
                    TerminalCard {
                        SectionHeader(
                            title = "Historical Candle Data",
                            subtitle = "Import OHLCV CSV exports or use recorded TradingView session candles",
                            icon = Icons.Filled.Assessment,
                            iconTint = DiagnosticCyan,
                            trailing = {
                                FilledTonalButton(
                                    onClick = { csvPickerLauncher.launch(arrayOf("text/*", "text/csv", "application/octet-stream", "*/*")) },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = DiagnosticCyanContainer,
                                        contentColor = DiagnosticCyan
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("import_ohlcv_csv_button")
                                ) {
                                    Icon(imageVector = Icons.Filled.FileUpload, contentDescription = "Import CSV", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Import CSV")
                                }
                            }
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Always-available Live Chart History dataset for one-tap backtesting
                            Surface(
                                onClick = { selectedDatasetLabel = SideCandleViewModel.CURRENT_CHART_DATASET_KEY },
                                shape = MaterialTheme.shapes.small,
                                color = if (isLiveChartSelected) BullishEmeraldContainer.copy(alpha = 0.28f) else TerminalSurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (isLiveChartSelected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("select_live_chart_dataset_row")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Live Chart • ${state.marketSnapshot.symbol} (${state.marketSnapshot.timeframe.label})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${state.marketSnapshot.candles.size} loaded market candles • Ready for instant backtest",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusBadge(
                                        label = if (liveChartAvailable) "READY" else "LOADING",
                                        containerColor = if (liveChartAvailable) BullishEmeraldContainer else GoldAmberContainer,
                                        contentColor = if (liveChartAvailable) BullishEmerald else GoldAmber
                                    )
                                }
                            }

                            datasets.forEach { ds ->
                                DatasetSelectorRow(
                                    dataset = ds,
                                    selected = !isLiveChartSelected && effectiveDataset?.datasetLabel == ds.datasetLabel,
                                    onSelect = { selectedDatasetLabel = ds.datasetLabel },
                                    onDelete = { onDeleteDataset(ds.datasetLabel) }
                                )
                            }
                        }

                        Button(
                            onClick = {
                                val targetLabel = effectiveDataset?.datasetLabel
                                    ?: SideCandleViewModel.CURRENT_CHART_DATASET_KEY
                                onRunBacktest(strategy, targetLabel)
                            },
                            enabled = canRunBacktest,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BullishEmerald,
                                contentColor = OnBullishEmerald
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("run_isolated_backtest_button")
                        ) {
                            if (state.isBacktesting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = OnBullishEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Running in :strategy_sandbox...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Run Backtest", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Latest Backtest Performance Report
                val displayReport = resolveDisplayBacktest(state.latestBacktestResult, strategyReports.firstOrNull(), strategy.name)
                if (displayReport != null) {
                    item(key = "backtest_report") {
                        BacktestPerformanceReportCard(report = displayReport)
                    }
                    if (displayReport.trades.isNotEmpty()) {
                        item(key = "signal_history_header") {
                            SectionHeader(
                                title = "BUY / SELL Signal History (${displayReport.trades.size})",
                                subtitle = "Chronological simulated fills & triggering code reasons",
                                icon = Icons.Filled.Assessment,
                                iconTint = BullishEmerald
                            )
                        }
                        items(displayReport.trades.reversed().take(40)) { trade ->
                            BacktestTradeRow(trade = trade, formatter = timeFormatter)
                        }
                    }
                }
            }

            StudioDetailTab.PAPER_TRADING -> {
                val closedPaper = strategyPaperTrades.filter { it.status == "CLOSED" }
                val openPaper = strategyPaperTrades.filter { it.status == "OPEN" }
                val realizedPaperPnl = closedPaper.mapNotNull { it.profitLossUsd }.sum()

                item(key = "paper_summary") {
                    TerminalCard {
                        SectionHeader(
                            title = "Paper Trading Mode",
                            subtitle = "Test custom code on live native market prices without broker risk",
                            icon = Icons.Filled.Science,
                            iconTint = GoldAmber,
                            trailing = {
                                if (strategyPaperTrades.isNotEmpty()) {
                                    TextButton(onClick = { onClearPaperTrades(strategy.id) }) {
                                        Text("Clear")
                                    }
                                }
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricCell(
                                label = "Open Paper",
                                value = openPaper.size.toString(),
                                accentColor = GoldAmber,
                                modifier = Modifier.weight(1f)
                            )
                            MetricCell(
                                label = "Closed",
                                value = closedPaper.size.toString(),
                                accentColor = DiagnosticCyan,
                                modifier = Modifier.weight(1f)
                            )
                            MetricCell(
                                label = "Paper P/L",
                                value = String.format(Locale.US, "%+.2f", realizedPaperPnl),
                                valueColor = if (realizedPaperPnl >= 0.0) BullishEmerald else BearishCrimson,
                                accentColor = if (realizedPaperPnl >= 0.0) BullishEmerald else BearishCrimson,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (mode != StrategyExecutionMode.PAPER_TRADING) {
                            FilledTonalButton(
                                onClick = {
                                    onChangeExecutionMode(strategy, StrategyExecutionMode.PAPER_TRADING, false)
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = GoldAmberContainer,
                                    contentColor = GoldAmber
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("switch_to_paper_mode_button")
                            ) {
                                Text("Switch Strategy to Paper Trading Mode", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (strategyPaperTrades.isEmpty()) {
                    item(key = "paper_empty") {
                        EmptyStateCard(
                            icon = Icons.Filled.Science,
                            title = "No Paper Trades Recorded",
                            description = "Enable Paper Trading mode and start chart monitoring to track virtual BUY/SELL entries, SL/TP exits, and paper P/L."
                        )
                    }
                } else {
                    items(strategyPaperTrades, key = { it.id }) { trade ->
                        PaperTradeRow(trade = trade, formatter = timeFormatter)
                    }
                }
            }
        }
    }

    if (showLiveConfirm) {
        LiveTradingConfirmationDialog(
            strategyName = strategy.name,
            onDismiss = { showLiveConfirm = false },
            onConfirm = {
                onChangeExecutionMode(strategy, StrategyExecutionMode.LIVE_TRADING, true)
                showLiveConfirm = false
            }
        )
    }

    pendingCsvText?.let { rawCsv ->
        AlertDialog(
            onDismissRequest = { pendingCsvText = null },
            title = { Text("Import Historical OHLCV CSV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Tag the instrument and timeframe for this CSV dataset:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = csvLabel,
                        onValueChange = { csvLabel = it },
                        label = { Text("Dataset Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = csvSymbol,
                        onValueChange = { csvSymbol = it.uppercase(Locale.US) },
                        label = { Text("Instrument (e.g. XAUUSD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = csvTimeframe,
                        onValueChange = { csvTimeframe = it },
                        label = { Text("Timeframe (1m, 5m, 15m, 1h)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val finalLabel = csvLabel.trim().ifBlank { "$csvSymbol $csvTimeframe CSV" }
                        onImportOhlcvCsv(rawCsv, csvSymbol.trim().ifBlank { "XAUUSD" }, csvTimeframe.trim().ifBlank { "5m" }, finalLabel)
                        selectedDatasetLabel = finalLabel
                        pendingCsvText = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald)
                ) {
                    Text("Import Bars")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCsvText = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun resolveDisplayBacktest(
    latest: BacktestResult?,
    saved: BacktestReportEntity?,
    strategyName: String
): BacktestResult? {
    if (latest != null && latest.strategyName == strategyName) return latest
    if (saved == null) return null
    return BacktestResult(
        strategyName = saved.strategyName,
        symbol = saved.symbol,
        timeframe = saved.timeframe,
        datasetLabel = saved.datasetLabel,
        barsEvaluated = saved.barsEvaluated,
        totalTrades = saved.totalTrades,
        winningTrades = saved.winningTrades,
        losingTrades = saved.losingTrades,
        winRatePercent = saved.winRatePercent,
        netProfitLoss = saved.netProfitLoss,
        maxDrawdownPercent = saved.maxDrawdownPercent,
        profitFactor = saved.profitFactor,
        trades = OhlcvCsvParser.deserializeBacktestTrades(saved.signalHistorySerialized),
        equityCurve = OhlcvCsvParser.deserializeEquityCurve(saved.equityCurveSerialized)
    )
}

@Composable
private fun TelemetryBlock(
    title: String,
    body: String,
    accent: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = TerminalSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title.uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DatasetSelectorRow(
    dataset: DatasetSummary,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        onClick = onSelect,
        shape = MaterialTheme.shapes.small,
        color = if (selected) BullishEmeraldContainer.copy(alpha = 0.28f) else TerminalSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = dataset.datasetLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${dataset.symbol} (${dataset.timeframe}) • ${dataset.candleCount} bars • ${dataset.source}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete) {
                Icon(imageVector = Icons.Filled.DeleteOutline, contentDescription = "Delete dataset", tint = BearishCrimson)
            }
        }
    }
}

@Composable
private fun BacktestPerformanceReportCard(report: BacktestResult) {
    val pnlColor = if (report.netProfitLoss >= 0.0) BullishEmerald else BearishCrimson
    TerminalCard {
        SectionHeader(
            title = "Strategy Performance Report",
            subtitle = "${report.datasetLabel} • ${report.symbol} (${report.timeframe}) • ${report.barsEvaluated} bars",
            icon = Icons.Filled.Assessment,
            iconTint = pnlColor
        )

        if (report.errorMessage != null) {
            Text(
                text = report.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = BearishCrimson
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricCell(
                label = "Win Rate",
                value = String.format(Locale.US, "%.1f%%", report.winRatePercent),
                supportingText = "${report.winningTrades}W / ${report.losingTrades}L",
                accentColor = BullishEmerald,
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "Total Trades",
                value = report.totalTrades.toString(),
                supportingText = "PF ${String.format(Locale.US, "%.2f", report.profitFactor)}",
                accentColor = DiagnosticCyan,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricCell(
                label = "Net P/L",
                value = String.format(Locale.US, "%+.2f", report.netProfitLoss),
                valueColor = pnlColor,
                accentColor = pnlColor,
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "Max Drawdown",
                value = String.format(Locale.US, "%.2f%%", report.maxDrawdownPercent),
                valueColor = BearishCrimson,
                accentColor = BearishCrimson,
                modifier = Modifier.weight(1f)
            )
        }

        if (report.equityCurve.size >= 2) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                ) {
                    val pts = report.equityCurve
                    val minV = pts.min()
                    val maxV = pts.max()
                    val span = (maxV - minV).takeIf { it > 1e-6 } ?: 1.0
                    val path = Path()
                    pts.forEachIndexed { idx, v ->
                        val x = if (pts.size == 1) 0f else (idx.toFloat() / (pts.size - 1)) * size.width
                        val y = size.height - (((v - minV) / span).toFloat() * size.height)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    // Baseline
                    val baseY = size.height - (((pts.first() - minV) / span).toFloat() * size.height)
                    drawLine(
                        color = DiagnosticCyan.copy(alpha = 0.25f),
                        start = Offset(0f, baseY),
                        end = Offset(size.width, baseY),
                        strokeWidth = 1.5f
                    )
                    drawPath(
                        path = path,
                        color = pnlColor,
                        style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }
    }
}

@Composable
private fun BacktestTradeRow(
    trade: BacktestTradeRecord,
    formatter: DateTimeFormatter
) {
    val (sigBg, sigFg) = signalColors(trade.direction)
    val pnlColor = if (trade.profitLoss >= 0.0) BullishEmerald else BearishCrimson
    Surface(
        shape = MaterialTheme.shapes.small,
        color = TerminalSurfaceElevated,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(label = trade.direction, containerColor = sigBg, contentColor = sigFg)
                    Text(
                        text = "${SmartAlertEngine.formatPrice(trade.entryPrice)} -> ${SmartAlertEngine.formatPrice(trade.exitPrice)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                }
                Text(
                    text = String.format(Locale.US, "%+.2f", trade.profitLoss),
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = pnlColor,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = trade.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${formatter.format(Instant.ofEpochMilli(trade.entryTimeMs))} • Exit: ${trade.exitReason}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PaperTradeRow(
    trade: PaperTradeEntity,
    formatter: DateTimeFormatter
) {
    val (sigBg, sigFg) = signalColors(trade.direction)
    val isOpen = trade.status == "OPEN"
    val pnlColor = when {
        trade.profitLossUsd == null -> GoldAmber
        trade.profitLossUsd >= 0.0 -> BullishEmerald
        else -> BearishCrimson
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = TerminalSurfaceElevated,
        border = BorderStroke(1.dp, if (isOpen) GoldAmber.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(label = trade.direction, containerColor = sigBg, contentColor = sigFg)
                    StatusBadge(
                        label = trade.status,
                        containerColor = if (isOpen) GoldAmberContainer else DiagnosticCyanContainer,
                        contentColor = if (isOpen) GoldAmber else DiagnosticCyan
                    )
                    Text(
                        text = "${trade.symbol} (${trade.lotSize} lot)",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                }
                Text(
                    text = trade.profitLossUsd?.let { String.format(Locale.US, "%+.2f USD", it) } ?: "OPEN",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = pnlColor,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Entry ${SmartAlertEngine.formatPrice(trade.entryPrice)}" +
                    (trade.exitPrice?.let { " -> Exit ${SmartAlertEngine.formatPrice(it)}" } ?: "") +
                    (trade.stopLossPrice?.let { " • SL ${SmartAlertEngine.formatPrice(it)}" } ?: "") +
                    (trade.takeProfitPrice?.let { " • TP ${SmartAlertEngine.formatPrice(it)}" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${formatter.format(Instant.ofEpochMilli(trade.openedAtEpochMs))} • ${trade.reason}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun CustomStrategyLogRow(
    log: CustomStrategyLogEntity,
    formatter: DateTimeFormatter
) {
    val (bg, fg) = when (log.level) {
        "ERROR" -> BearishCrimsonContainer to BearishCrimson
        "WARN" -> GoldAmberContainer to GoldAmber
        "SIGNAL" -> BullishEmeraldContainer to BullishEmerald
        else -> DiagnosticCyanContainer to DiagnosticCyan
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = TerminalSurfaceElevated,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(label = log.signal, containerColor = bg, contentColor = fg)
                    Text(
                        text = "${log.instrument} (${log.timeframe})",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                }
                Text(
                    text = "${log.durationMs}ms • ${log.instructionsExecuted} ops",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = log.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = formatter.format(Instant.ofEpochMilli(log.timestampEpochMs)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
