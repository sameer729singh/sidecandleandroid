package com.sidecandle.app.ui.customstrategy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBearishCrimson
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.TerminalSurfaceElevated
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeStatus
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.customstrategy.StrategyExecutionMode
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.RadarPulseDot
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.tactilePressScale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BotHeartbeatFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

/**
 * Dedicated MT5 Bot Code Runner workspace rendered inside the Auto tab.
 * Gives traders Start / Pause / Stop controls per bot, live floating P/L & open position counts,
 * line-numbered sandbox error alerts, and an Emergency Stop All dialog.
 */
@Composable
fun BotRunnerWorkspaceCard(
    state: SideCandleUiState,
    onCreateNewBot: () -> Unit,
    onOpenBotTemplates: () -> Unit,
    onEditBot: (Long) -> Unit,
    onOpenBotMonitor: (Long) -> Unit,
    onStartBot: (CustomStrategyEntity) -> Unit,
    onPauseBot: (CustomStrategyEntity) -> Unit,
    onStopBot: (CustomStrategyEntity) -> Unit,
    onEmergencyStopAllBots: (closeAllPositions: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val bots = state.customStrategies
    val runningCount = bots.count { it.isEnabled && !it.isPaused }
    val pausedCount = bots.count { it.isEnabled && it.isPaused }
    val openPaperCount = state.paperTrades.count { it.status == "OPEN" }
    val totalOpenCount = openPaperCount + state.openBrokerPositions.size
    var showEmergencyDialog by rememberSaveable { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("bot_runner_workspace_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MT5 Bot Runner",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                onClick = onCreateNewBot,
                shape = RoundedCornerShape(10.dp),
                color = BullishEmeraldContainer,
                border = BorderStroke(0.9.dp, BullishEmerald.copy(alpha = 0.45f)),
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .testTag("auto_new_bot_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "New trading bot",
                        tint = BullishEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "New Bot",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = BullishEmerald
                    )
                }
            }
        }

        if (runningCount > 0) {
            val latestBotExecMs = bots
                .filter { it.isEnabled && !it.isPaused }
                .mapNotNull { it.lastExecutedAtEpochMs }
                .maxOrNull() ?: 0L
            val heartbeatText = if (latestBotExecMs > 0L) {
                "Last bar check ${Instant.ofEpochMilli(latestBotExecMs).atZone(ZoneId.systemDefault()).format(BotHeartbeatFormatter)}"
            } else {
                "Live feed syncing • auto-resumes on restart"
            }
            val totalStreams = 1 + state.activeBackgroundStreams.size
            val streamTag = if (totalStreams > 1) {
                "$totalStreams Live Streams"
            } else {
                "${state.marketSnapshot.symbol} ${state.marketSnapshot.timeframe.label}"
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = BullishEmeraldContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bot_24_7_background_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = "24/7 BACKGROUND ON",
                        containerColor = BullishEmeraldContainer,
                        contentColor = BullishEmerald,
                        showDot = true
                    )
                    Text(
                        text = "$streamTag • $heartbeatText",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }

        if (bots.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Filled.Code,
                title = "No Trading Bots Yet",
                description = "Code a Python MT5-style bot (on_init, on_tick, on_bar), convert pasted MQL5 code, or launch one of the 3 starter bots in Paper mode.",
                accentColor = DiagnosticCyan,
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onCreateNewBot,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BullishEmerald,
                                contentColor = OnBullishEmerald
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Create Bot", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onOpenBotTemplates,
                            shape = CircleShape,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = GoldAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Templates")
                        }
                    }
                }
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                bots.forEach { bot ->
                    val botPaperTrades = state.paperTrades.filter { it.strategyId == bot.id }
                    BotRunnerRowCard(
                        bot = bot,
                        paperTrades = botPaperTrades,
                        currentMarketPrice = state.marketSnapshot.currentPrice,
                        currentMarketSymbol = state.marketSnapshot.symbol,
                        onStart = { onStartBot(bot) },
                        onPause = { onPauseBot(bot) },
                        onStop = { onStopBot(bot) },
                        onEditCode = { onEditBot(bot.id) },
                        onOpenConsole = { onOpenBotMonitor(bot.id) }
                    )
                }
            }

            if (runningCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenBotTemplates,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bots_browse_templates_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = GoldAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Templates", maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                    }

                    Surface(
                        onClick = { showEmergencyDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        color = BearishCrimsonContainer,
                        border = BorderStroke(0.9.dp, BearishCrimson.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bots_emergency_stop_button")
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = "Emergency stop all bots",
                                tint = BearishCrimson,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Stop All Bots", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BearishCrimson, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    if (showEmergencyDialog) {
        AlertDialog(
            onDismissRequest = { showEmergencyDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = "Emergency Stop",
                    tint = BearishCrimson
                )
            },
            title = { Text("Emergency Stop All Bots?") },
            text = {
                Text(
                    text = "This immediately halts all running and paused bots ($runningCount running, $pausedCount paused).\n\n" +
                        if (totalOpenCount > 0) {
                            "You currently have $totalOpenCount open position(s). Choose whether to keep them open or close all positions now."
                        } else {
                            "No open positions are currently active."
                        }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEmergencyDialog = false
                        onEmergencyStopAllBots(true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BearishCrimson,
                        contentColor = OnBearishCrimson
                    ),
                    modifier = Modifier.testTag("confirm_emergency_stop_close_all_button")
                ) {
                    Text(if (totalOpenCount > 0) "Stop & Close All" else "Stop All Bots")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (totalOpenCount > 0) {
                        TextButton(
                            onClick = {
                                showEmergencyDialog = false
                                onEmergencyStopAllBots(false)
                            },
                            modifier = Modifier.testTag("confirm_emergency_stop_keep_open_button")
                        ) {
                            Text("Stop Bots Only")
                        }
                    }
                    TextButton(onClick = { showEmergencyDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

@Composable
private fun BotRunnerRowCard(
    bot: CustomStrategyEntity,
    paperTrades: List<PaperTradeEntity>,
    currentMarketPrice: Double?,
    currentMarketSymbol: String,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onEditCode: () -> Unit,
    onOpenConsole: () -> Unit
) {
    val lang = StrategyLanguage.fromRaw(bot.language)
    val mode = StrategyExecutionMode.fromRaw(bot.executionMode)
    val status = CustomStrategyRuntimeStatus.fromRaw(bot.runtimeStatus)
    val isRunning = bot.isEnabled && !bot.isPaused
    val isPaused = bot.isEnabled && bot.isPaused

    val openTrades = paperTrades.filter { it.status == "OPEN" }
    val realizedPnl = paperTrades.filter { it.status == "CLOSED" }.mapNotNull { it.profitLossUsd }.sum()
    val floatingPnl = openTrades.sumOf { trade ->
        val refPrice = if (currentMarketPrice != null && trade.symbol.equals(currentMarketSymbol, ignoreCase = true)) {
            currentMarketPrice
        } else {
            trade.entryPrice
        }
        val mult = StrategyBacktester.computePnlMultiplier(trade.symbol, trade.lotSize)
        StrategyBacktester.computeTradePnl(trade.direction, trade.entryPrice, refPrice, mult)
    }

    val (statusBg, statusFg) = runtimeStatusColors(status)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.9.dp,
            when {
                !bot.lastErrorReport.isNullOrBlank() -> BearishCrimson.copy(alpha = 0.50f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bot_runner_card_${bot.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: status pill + bot name
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = statusBg,
                    border = BorderStroke(0.8.dp, statusFg.copy(alpha = 0.35f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        if (status == CustomStrategyRuntimeStatus.RUNNING) {
                            RadarPulseDot(color = statusFg, dotSize = 5.5.dp, active = true)
                        }
                        Text(
                            text = status.label.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusFg
                        )
                    }
                }
                Text(
                    text = bot.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // Subtitle + P/L compact row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${bot.instrumentsCsv} · ${bot.timeframe} · Max ${bot.lotSize} lot",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (openTrades.isNotEmpty() || realizedPnl != 0.0) {
                    Text(
                        text = String.format(Locale.US, "%+.2f", floatingPnl + realizedPnl),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (floatingPnl + realizedPnl >= 0.0) BullishEmerald else BearishCrimson
                    )
                }
            }

            // Line-numbered error banner if last run faulted
            if (!bot.lastErrorReport.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = BearishCrimsonContainer.copy(alpha = 0.45f),
                    border = BorderStroke(0.8.dp, BearishCrimson.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val lineTag = bot.lastErrorLine?.let { "Line $it: " } ?: ""
                    Text(
                        text = "$lineTag${bot.lastErrorReport}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = BearishCrimson,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            // Single-row 4 compact action pills matching reference: Pause/Start | Stop | Edit Code | Console
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isRunning) {
                    val pauseInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = onPause,
                        interactionSource = pauseInteraction,
                        shape = RoundedCornerShape(9.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .tactilePressScale(pauseInteraction, targetScale = 0.95f)
                            .testTag("bot_pause_${bot.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Filled.Pause, contentDescription = "Pause ${bot.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                            Text("Pause", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        }
                    }
                } else {
                    val startInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = onStart,
                        interactionSource = startInteraction,
                        shape = RoundedCornerShape(9.dp),
                        color = BullishEmeraldContainer,
                        border = BorderStroke(0.8.dp, BullishEmerald.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .tactilePressScale(startInteraction, targetScale = 0.95f)
                            .testTag("bot_start_${bot.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Start ${bot.name}", tint = BullishEmerald, modifier = Modifier.size(14.dp))
                            Text(if (isPaused) "Resume" else "Start", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = BullishEmerald, maxLines = 1)
                        }
                    }
                }

                val stopInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = { if (bot.isEnabled) onStop() },
                    interactionSource = stopInteraction,
                    shape = RoundedCornerShape(9.dp),
                    color = if (bot.isEnabled) BearishCrimsonContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.8.dp, if (bot.isEnabled) BearishCrimson.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .tactilePressScale(stopInteraction, targetScale = 0.95f)
                        .testTag("bot_stop_${bot.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = "Stop ${bot.name}",
                            tint = if (bot.isEnabled) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "Stop",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (bot.isEnabled) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            maxLines = 1
                        )
                    }
                }

                val editInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = onEditCode,
                    interactionSource = editInteraction,
                    shape = RoundedCornerShape(9.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .tactilePressScale(editInteraction, targetScale = 0.95f)
                        .testTag("bot_edit_code_${bot.id}")
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Icon(Icons.Filled.Code, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit Code", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                val consoleInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = onOpenConsole,
                    interactionSource = consoleInteraction,
                    shape = RoundedCornerShape(9.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .tactilePressScale(consoleInteraction, targetScale = 0.95f)
                        .testTag("bot_open_console_${bot.id}")
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Console", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun runtimeStatusColors(status: CustomStrategyRuntimeStatus) = when (status) {
    CustomStrategyRuntimeStatus.RUNNING -> BullishEmeraldContainer to BullishEmerald
    CustomStrategyRuntimeStatus.PAUSED -> GoldAmberContainer to GoldAmber
    CustomStrategyRuntimeStatus.AUTO_STOPPED,
    CustomStrategyRuntimeStatus.ERROR -> BearishCrimsonContainer to BearishCrimson
    CustomStrategyRuntimeStatus.IDLE,
    CustomStrategyRuntimeStatus.STOPPED -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
}
