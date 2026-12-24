package com.sidecandle.app.ui.customstrategy

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeStatus
import com.sidecandle.app.customstrategy.CustomStrategyTemplate
import com.sidecandle.app.customstrategy.CustomStrategyTemplates
import com.sidecandle.app.customstrategy.StrategyExecutionMode
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun LiveTradingConfirmationDialog(
    strategyName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = "Live trading confirmation",
                tint = BearishCrimson
            )
        },
        title = { Text("Enable Live Trading Mode?") },
        text = {
            Text(
                text = "You are switching '$strategyName' to LIVE TRADING mode.\n\n" +
                    "Safety enforcement:\n" +
                    "• Broker authorization & Side Candle Risk Manager (max lot size, Stop Loss, Take Profit, daily loss limit, and DEMO/REAL lock) remain strictly enforced and can never be bypassed by custom code.\n" +
                    "• We strongly recommend validating performance in Backtest and Paper Trading mode first."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BearishCrimson,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.testTag("confirm_live_mode_button")
            ) {
                Text("Confirm Live Mode")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Stay in Alert Only")
            }
        }
    )
}

/**
 * Dashboard "My Strategies" hub card showing custom coded strategies, live signal pills,
 * quick enable switches, and one-tap shortcuts to create, browse 8 templates, or open monitor.
 */
@Composable
fun DashboardMyStrategiesCard(
    customStrategies: List<CustomStrategyEntity>,
    onCreateNew: () -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenMonitor: (Long) -> Unit,
    onToggleEnabled: (CustomStrategyEntity, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeCount = customStrategies.count { it.isEnabled }
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }

    TerminalCard(modifier = modifier) {
        SectionHeader(
            title = "My Strategies",
            subtitle = if (customStrategies.isEmpty()) {
                "Write Python or Pine strategies • 8 templates ready"
            } else {
                "$activeCount active of ${customStrategies.size} coded strategies • Isolated sandbox"
            },
            icon = Icons.Filled.Code,
            iconTint = DiagnosticCyan,
            trailing = {
                FilledTonalButton(
                    onClick = onCreateNew,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = BullishEmeraldContainer,
                        contentColor = BullishEmerald
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dashboard_new_custom_strategy_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Create custom strategy",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Code")
                }
            }
        )

        if (customStrategies.isEmpty()) {
            Text(
                text = "Create your own strategy from scratch or clone one of the 8 ready-made templates (EMA, RSI, MACD, PDH/PDL, Liquidity Sweep, S/R, Heikin Ashi, Price Action).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                customStrategies.take(3).forEach { strat ->
                    val mode = StrategyExecutionMode.fromRaw(strat.executionMode)
                    val (sigBg, sigFg) = signalColors(strat.lastSignal)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = TerminalSurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (strat.isEnabled) BullishEmerald.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onOpenMonitor(strat.id) }
                            .testTag("dashboard_custom_strategy_${strat.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusBadge(
                                        label = strat.lastSignal,
                                        containerColor = sigBg,
                                        contentColor = sigFg
                                    )
                                    StatusBadge(
                                        label = mode.badge,
                                        containerColor = modeBadgeBg(mode),
                                        contentColor = modeBadgeFg(mode)
                                    )
                                    Text(
                                        text = strat.timeframe,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = DiagnosticCyan
                                    )
                                }
                                Text(
                                    text = strat.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${strat.instrumentsCsv} • ${strat.lastSignalReason}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                strat.lastExecutedAtEpochMs?.let { ts ->
                                    Text(
                                        text = "Last run ${timeFormatter.format(Instant.ofEpochMilli(ts))} • ${strat.lastMarketCondition}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = strat.isEnabled,
                                onCheckedChange = { onToggleEnabled(strat, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = OnBullishEmerald,
                                    checkedTrackColor = BullishEmerald
                                ),
                                modifier = Modifier.testTag("dashboard_custom_toggle_${strat.id}")
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenTemplates,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_open_templates_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = "Browse 8 templates",
                    tint = GoldAmber,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("8 Templates", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = onOpenStudio,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = DiagnosticCyanContainer,
                    contentColor = DiagnosticCyan
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_open_studio_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Sensors,
                    contentDescription = "Open My Strategies Studio",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("All (${customStrategies.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Full user-coded strategies list section shown inside the Strategies tab ("My Code").
 */
@Composable
fun CustomStrategiesListSection(
    customStrategies: List<CustomStrategyEntity>,
    onCreateNew: () -> Unit,
    onEditStrategy: (Long) -> Unit,
    onOpenMonitorAndBacktest: (Long) -> Unit,
    onDuplicateStrategy: (CustomStrategyEntity) -> Unit,
    onToggleEnabled: (CustomStrategyEntity, Boolean) -> Unit,
    onDeleteStrategy: (CustomStrategyEntity) -> Unit,
    onImportStrategyText: (String, String) -> Unit,
    onOpenTemplates: () -> Unit,
    onRenameStrategy: (CustomStrategyEntity, String) -> Unit = { _, _ -> },
    onStartBot: (CustomStrategyEntity) -> Unit = { onToggleEnabled(it, true) },
    onPauseBot: (CustomStrategyEntity) -> Unit = { onToggleEnabled(it, false) },
    onStopBot: (CustomStrategyEntity) -> Unit = { onToggleEnabled(it, false) }
) {
    val context = LocalContext.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<CustomStrategyEntity?>(null) }
    var pendingRename by remember { mutableStateOf<CustomStrategyEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!text.isNullOrBlank()) {
                    onImportStrategyText(text, uri.lastPathSegment ?: "ImportedStrategy")
                }
            }
        }
    }

    val filtered = remember(customStrategies, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) customStrategies
        else customStrategies.filter {
            it.name.lowercase(Locale.US).contains(q) ||
                it.instrumentsCsv.lowercase(Locale.US).contains(q) ||
                it.description.lowercase(Locale.US).contains(q)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onCreateNew,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BullishEmerald,
                    contentColor = OnBullishEmerald
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("create_custom_strategy_button")
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("New Strategy", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                shape = CircleShape,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("import_custom_strategy_file_button")
            ) {
                Icon(imageVector = Icons.Filled.FileUpload, contentDescription = "Import strategy file", tint = DiagnosticCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Import")
            }
        }

        if (customStrategies.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search custom strategies or symbol...") },
                leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_strategies_search_input")
            )
        }

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Filled.Code,
                title = if (customStrategies.isEmpty()) "No Custom Strategies Yet" else "No Matches",
                description = if (customStrategies.isEmpty()) {
                    "Write your own strategy in Python-style API or Pine Script compat mode, or clone one of the 8 ready-made templates."
                } else {
                    "Try a different search term or create a new custom strategy."
                },
                accentColor = DiagnosticCyan,
                action = if (customStrategies.isEmpty()) {
                    {
                        FilledTonalButton(
                            onClick = onOpenTemplates,
                            shape = CircleShape
                        ) {
                            Text("Browse 8 Templates")
                        }
                    }
                } else null
            )
        } else {
            filtered.forEach { strat ->
                CustomStrategyItemCard(
                    strategy = strat,
                    onEdit = { onEditStrategy(strat.id) },
                    onOpenMonitor = { onOpenMonitorAndBacktest(strat.id) },
                    onDuplicate = { onDuplicateStrategy(strat) },
                    onRenameRequest = {
                        pendingRename = strat
                        renameText = strat.name
                    },
                    onStart = { onStartBot(strat) },
                    onPause = { onPauseBot(strat) },
                    onStop = { onStopBot(strat) },
                    onDeleteRequest = { pendingDelete = strat }
                )
            }
        }
    }

    pendingRename?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text("Rename Bot") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Bot Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_bot_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = renameText.trim()
                        if (cleaned.isNotEmpty()) {
                            onRenameStrategy(target, cleaned)
                        }
                        pendingRename = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                    modifier = Modifier.testTag("confirm_rename_bot_button")
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete '${target.name}'?") },
            text = { Text("This removes the bot code, version snapshots, backtest reports, paper trades, and sandbox logs.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteStrategy(target)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CustomStrategyItemCard(
    strategy: CustomStrategyEntity,
    onEdit: () -> Unit,
    onOpenMonitor: () -> Unit,
    onDuplicate: () -> Unit,
    onRenameRequest: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    val lang = StrategyLanguage.fromRaw(strategy.language)
    val mode = StrategyExecutionMode.fromRaw(strategy.executionMode)
    val status = CustomStrategyRuntimeStatus.fromRaw(strategy.runtimeStatus)
    val (statusBg, statusFg) = runtimeStatusColors(status)
    val isRunning = strategy.isEnabled && !strategy.isPaused
    val isPaused = strategy.isEnabled && strategy.isPaused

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = status.label.uppercase(Locale.US),
                        containerColor = statusBg,
                        contentColor = statusFg,
                        showDot = isRunning
                    )
                    StatusBadge(label = lang.shortBadge, containerColor = DiagnosticCyanContainer, contentColor = DiagnosticCyan)
                    StatusBadge(label = mode.badge, containerColor = modeBadgeBg(mode), contentColor = modeBadgeFg(mode))
                    StatusBadge(
                        label = "v${strategy.versionNumber}",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = strategy.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${strategy.instrumentsCsv} • ${strategy.timeframe} • Max ${strategy.lotSize} lot • SL ${if (strategy.requireStopLoss) "Required" else "Optional"}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (strategy.description.isNotBlank()) {
            Text(
                text = strategy.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (strategy.lastBacktestTotalTrades != null && strategy.lastBacktestWinRate != null) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = TerminalSurfaceElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Backtest: ${strategy.lastBacktestTotalTrades} trades • ${String.format(Locale.US, "%.1f", strategy.lastBacktestWinRate)}% win",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = BullishEmerald
                    )
                    Text(
                        text = String.format(Locale.US, "%+.2f P/L", strategy.lastBacktestNetPnl ?: 0.0),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = if ((strategy.lastBacktestNetPnl ?: 0.0) >= 0.0) BullishEmerald else BearishCrimson
                    )
                }
            }
        }

        if (!strategy.lastErrorReport.isNullOrBlank()) {
            val linePrefix = strategy.lastErrorLine?.let { "Line $it: " } ?: ""
            Text(
                text = "Error $linePrefix${strategy.lastErrorReport}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = BearishCrimson,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Start / Pause / Stop Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onStart,
                enabled = !isRunning,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BullishEmerald,
                    contentColor = OnBullishEmerald
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("strategy_start_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text(if (isPaused) "Resume" else "Start", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(
                onClick = onPause,
                enabled = isRunning,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = GoldAmberContainer,
                    contentColor = GoldAmber
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("strategy_pause_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("Pause", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onStop,
                enabled = strategy.isEnabled,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("strategy_stop_${strategy.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Stop,
                    contentDescription = null,
                    tint = if (strategy.isEnabled) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    "Stop",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (strategy.isEnabled) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = onEdit,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = DiagnosticCyanContainer,
                    contentColor = DiagnosticCyan
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("edit_custom_strategy_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Code")
            }
            FilledTonalButton(
                onClick = onOpenMonitor,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = BullishEmeraldContainer,
                    contentColor = BullishEmerald
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("monitor_custom_strategy_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.Assessment, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Console")
            }
            IconButton(
                onClick = onRenameRequest,
                modifier = Modifier.testTag("rename_custom_strategy_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename bot", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = onDuplicate,
                modifier = Modifier.testTag("duplicate_custom_strategy_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.ContentCopy, contentDescription = "Duplicate bot", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = onDeleteRequest,
                modifier = Modifier.testTag("delete_custom_strategy_${strategy.id}")
            ) {
                Icon(imageVector = Icons.Filled.DeleteOutline, contentDescription = "Delete bot", tint = BearishCrimson)
            }
        }
    }
}

/**
 * 8 Ready-Made Strategy Templates gallery with expandable code preview and one-tap cloning.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StrategyTemplatesGallerySection(
    onUseTemplate: (CustomStrategyTemplate) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CustomStrategyTemplates.ALL.forEach { tpl ->
            var codeExpanded by rememberSaveable(tpl.id) { mutableStateOf(false) }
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
                            StatusBadge(
                                label = tpl.category.uppercase(Locale.US),
                                containerColor = DiagnosticCyanContainer,
                                contentColor = DiagnosticCyan
                            )
                            StatusBadge(
                                label = tpl.recommendedTimeframe,
                                containerColor = GoldAmberContainer,
                                contentColor = GoldAmber
                            )
                        }
                        Text(
                            text = tpl.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = { codeExpanded = !codeExpanded }) {
                        Icon(
                            imageVector = if (codeExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (codeExpanded) "Hide template code" else "Preview template code"
                        )
                    }
                }

                Text(
                    text = tpl.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    tpl.indicatorsUsed.forEach { ind ->
                        StatusBadge(
                            label = ind,
                            containerColor = TerminalSurfaceElevated,
                            contentColor = BullishEmerald
                        )
                    }
                }

                AnimatedVisibility(visible = codeExpanded) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tpl.code,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Button(
                    onClick = { onUseTemplate(tpl) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BullishEmerald,
                        contentColor = OnBullishEmerald
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("use_template_${tpl.id}")
                ) {
                    Icon(imageVector = Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy & Customize Template", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

internal fun signalColors(signal: String) = when (signal.uppercase(Locale.US)) {
    "BUY" -> BullishEmeraldContainer to BullishEmerald
    "SELL" -> BearishCrimsonContainer to BearishCrimson
    "ERROR" -> BearishCrimsonContainer to BearishCrimson
    else -> DiagnosticCyanContainer to DiagnosticCyan
}

internal fun modeBadgeBg(mode: StrategyExecutionMode) = when (mode) {
    StrategyExecutionMode.ALERT_ONLY -> DiagnosticCyanContainer
    StrategyExecutionMode.PAPER_TRADING -> GoldAmberContainer
    StrategyExecutionMode.LIVE_TRADING -> BearishCrimsonContainer
}

internal fun modeBadgeFg(mode: StrategyExecutionMode) = when (mode) {
    StrategyExecutionMode.ALERT_ONLY -> DiagnosticCyan
    StrategyExecutionMode.PAPER_TRADING -> GoldAmber
    StrategyExecutionMode.LIVE_TRADING -> BearishCrimson
}
