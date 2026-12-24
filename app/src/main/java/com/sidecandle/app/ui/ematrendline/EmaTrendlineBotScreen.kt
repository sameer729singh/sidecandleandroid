package com.sidecandle.app.ui.ematrendline

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.example.ui.theme.OnBearishCrimson
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.customstrategy.DatasetSummary
import com.sidecandle.app.ematrendline.BacktestParams
import com.sidecandle.app.ematrendline.BotExecutionStatus
import com.sidecandle.app.ematrendline.EmaTrendlineConfig
import com.sidecandle.app.ematrendline.EmaTrendlineExecutionMode
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import com.sidecandle.app.ematrendline.TrendBias
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard

enum class EmaTrendlineTab(val label: String) {
    MONITOR("Monitor"),
    SETTINGS("Settings"),
    BACKTEST("Backtest"),
    HISTORY("History")
}

@Composable
fun EmaTrendlineBotScreen(
    state: EmaTrendlineRuntimeState,
    availableDatasets: List<DatasetSummary>,
    activeChartCandlesCount: Int,
    accountEquityUsd: Double,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onEmergencyStop: () -> Unit,
    onCloseAllPositions: () -> Unit,
    onUpdateConfig: (EmaTrendlineConfig) -> Unit,
    onResetConfig: () -> Unit,
    onConfirmLiveMode: () -> Unit,
    onRunBacktest: (BacktestParams, String) -> Unit,
    onCancelBacktest: () -> Unit,
    onClearHistory: () -> Unit,
    onOpenOnChart: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableStateOf(EmaTrendlineTab.MONITOR) }
    var showLiveConfirmDialog by remember { mutableStateOf(false) }
    var showCloseAllConfirm by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }

    val cfg = state.config
    val isLive = cfg.executionMode == EmaTrendlineExecutionMode.LIVE
    val isEmergency = state.emergencyStopped

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 840.dp)
            .testTag("ema_trendline_bot_screen"),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Hero Control Card
        item(key = "etb_hero") {
            TerminalCard(
                borderColor = when {
                    isEmergency -> BearishCrimson.copy(alpha = 0.72f)
                    state.status == BotExecutionStatus.IN_TRADE -> BullishEmerald.copy(alpha = 0.65f)
                    state.isEnabled && !state.isPaused -> DiagnosticCyan.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = EmaTrendlineConfig.BOT_NAME,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${cfg.symbol} • 15m${if (cfg.use1mConfirmation) " + 1m confirm" else ""} • ${cfg.trailingMode.shortLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(
                        label = state.status.label.uppercase(),
                        containerColor = when (state.status) {
                            BotExecutionStatus.IN_TRADE -> BullishEmeraldContainer
                            BotExecutionStatus.EMERGENCY_STOPPED, BotExecutionStatus.RISK_LOCKED -> BearishCrimsonContainer
                            BotExecutionStatus.PAUSED, BotExecutionStatus.PENDING_1M_CONFIRM -> GoldAmberContainer
                            BotExecutionStatus.MONITORING_BREAKOUT, BotExecutionStatus.WAITING_FOR_SETUP -> DiagnosticCyanContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = when (state.status) {
                            BotExecutionStatus.IN_TRADE -> BullishEmerald
                            BotExecutionStatus.EMERGENCY_STOPPED, BotExecutionStatus.RISK_LOCKED -> BearishCrimson
                            BotExecutionStatus.PAUSED, BotExecutionStatus.PENDING_1M_CONFIRM -> GoldAmber
                            BotExecutionStatus.MONITORING_BREAKOUT, BotExecutionStatus.WAITING_FOR_SETUP -> DiagnosticCyan
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        showDot = state.isEnabled && !state.isPaused && !isEmergency
                    )
                }

                // Mode & Bias badges row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = if (isLive) "LIVE MODE" else "PAPER FIRST",
                        containerColor = if (isLive) BearishCrimsonContainer else BullishEmeraldContainer,
                        contentColor = if (isLive) BearishCrimson else BullishEmerald
                    )
                    StatusBadge(
                        label = "BIAS: ${state.bias.label}",
                        containerColor = when (state.bias) {
                            TrendBias.BULLISH -> BullishEmeraldContainer
                            TrendBias.BEARISH -> BearishCrimsonContainer
                            TrendBias.CHOP -> GoldAmberContainer
                            TrendBias.WARMING_UP -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = when (state.bias) {
                            TrendBias.BULLISH -> BullishEmerald
                            TrendBias.BEARISH -> BearishCrimson
                            TrendBias.CHOP -> GoldAmber
                            TrendBias.WARMING_UP -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = { onOpenOnChart(cfg.symbol) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("etb_open_chart_button")
                    ) {
                        Icon(Icons.Filled.CandlestickChart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("15m Chart")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Primary control actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!state.isEnabled || state.isPaused || isEmergency) {
                        Button(
                            onClick = onStart,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BullishEmerald,
                                contentColor = OnBullishEmerald
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("etb_start_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (state.isPaused) "Resume" else "Start Bot", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onPause,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = GoldAmberContainer,
                                contentColor = GoldAmber
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("etb_pause_button")
                        ) {
                            Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pause")
                        }
                    }

                    OutlinedButton(
                        onClick = onStop,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("etb_stop_button")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop")
                    }

                    Button(
                        onClick = onEmergencyStop,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BearishCrimson,
                            contentColor = OnBearishCrimson
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("etb_emergency_stop_button")
                    ) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("E-Stop", fontWeight = FontWeight.Bold)
                    }
                }

                if (state.openTrades.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showCloseAllConfirm = true },
                        border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("etb_close_all_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, tint = BearishCrimson, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Close All Bot Positions (${state.openTrades.size})", color = BearishCrimson)
                    }
                }

                // Execution honesty note
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isLive) {
                            "Live mode requires an active connected broker backend. On-device Android execution obeys OS background limits and is not 24/7 unless your backend is running."
                        } else {
                            "Running safely in Paper Trading mode using live candles. Continuous 24/7 execution requires a running backend server."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // 2. Segmented Tabs
        item(key = "etb_tabs") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EmaTrendlineTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BullishEmeraldContainer,
                            selectedLabelColor = BullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("etb_tab_${tab.name.lowercase()}")
                    )
                }
            }
        }

        // 3. Active Tab Body
        when (selectedTab) {
            EmaTrendlineTab.MONITOR -> {
                item(key = "etb_monitor_tab") {
                    EmaTrendlineMonitorTab(state = state)
                }
            }
            EmaTrendlineTab.SETTINGS -> {
                item(key = "etb_settings_tab") {
                    EmaTrendlineSettingsTab(
                        config = cfg,
                        liveConfirmed = state.liveModeConfirmed,
                        onSave = onUpdateConfig,
                        onResetDefaults = onResetConfig,
                        onRequestLiveMode = { showLiveConfirmDialog = true }
                    )
                }
            }
            EmaTrendlineTab.BACKTEST -> {
                item(key = "etb_backtest_tab") {
                    EmaTrendlineBacktestTab(
                        state = state,
                        availableDatasets = availableDatasets,
                        activeChartCandlesCount = activeChartCandlesCount,
                        defaultEquityUsd = accountEquityUsd,
                        onRunBacktest = onRunBacktest,
                        onCancelBacktest = onCancelBacktest
                    )
                }
            }
            EmaTrendlineTab.HISTORY -> {
                item(key = "etb_history_tab") {
                    EmaTrendlineHistoryTab(
                        state = state,
                        onRequestClearHistory = { showClearHistoryConfirm = true }
                    )
                }
            }
        }
    }

    if (showLiveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLiveConfirmDialog = false },
            title = { Text("Enable Live Trading?") },
            text = {
                Text(
                    "Live mode routes validated 200 EMA Trendline Breakout signals toward your broker integration. " +
                        "Verify you tested thoroughly in Paper Trading and Backtest first, that your Trade with Exness (Demo) local desktop companion is running, " +
                        "and that risk limits (Risk %, Max Allocation %, Daily Loss %) are set safely."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLiveConfirmDialog = false
                        onConfirmLiveMode()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson, contentColor = OnBearishCrimson),
                    modifier = Modifier.testTag("etb_confirm_live_dialog_button")
                ) {
                    Text("I Understand — Enable Live")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLiveConfirmDialog = false }) { Text("Stay in Paper") }
            }
        )
    }

    if (showCloseAllConfirm) {
        AlertDialog(
            onDismissRequest = { showCloseAllConfirm = false },
            title = { Text("Close All Bot Positions?") },
            text = { Text("This closes all ${state.openTrades.size} open position(s) managed by 200 EMA Trendline Breakout at the latest market price.") },
            confirmButton = {
                Button(
                    onClick = {
                        showCloseAllConfirm = false
                        onCloseAllPositions()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson, contentColor = OnBearishCrimson),
                    modifier = Modifier.testTag("etb_confirm_close_all_button")
                ) { Text("Close All") }
            },
            dismissButton = {
                TextButton(onClick = { showCloseAllConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearHistoryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            title = { Text("Clear Bot History?") },
            text = { Text("This clears closed trade history, decision logs, and duplicate setup keys for 200 EMA Trendline Breakout only. Existing bots are unaffected.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryConfirm = false
                        onClearHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson, contentColor = OnBearishCrimson),
                    modifier = Modifier.testTag("etb_confirm_clear_history_button")
                ) { Text("Clear History") }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
