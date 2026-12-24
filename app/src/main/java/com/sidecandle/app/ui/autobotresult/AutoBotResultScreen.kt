package com.sidecandle.app.ui.autobotresult

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.StatusBadge
import java.util.Locale
import kotlin.math.abs

/**
 * Lite "Auto Bot Result" screen showing combined demo P/L, All | Profit | Loss filter chips,
 * and a fast LazyColumn of bots. Tapping any bot opens a detail bottom sheet with stats,
 * last 5 trades, Start/Stop confirmation, View All Trades dialog, and Bot Settings dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoBotResultScreen(
    viewModel: AutoBotResultViewModel = viewModel(),
    totalAccountEquityUsd: Double? = null,
    accountBalanceUsd: Double? = null,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Lightweight modal dialog states launched from inside the bot detail bottom sheet
    var showStartStopConfirm by remember { mutableStateOf(false) }
    var showAllTradesDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    val profitCount = remember(state.allBots) { state.allBots.count { it.isProfit } }
    val lossCount = remember(state.allBots) { state.allBots.count { !it.isProfit } }
    val startingEqBase = remember(state.source, accountBalanceUsd, state.totalProfitLossUsd) {
        if (state.source == BotResultSource.LIVE && accountBalanceUsd != null) {
            (accountBalanceUsd - state.totalProfitLossUsd).coerceAtLeast(100.0)
        } else {
            10_000.0
        }
    }
    val portfolioMetrics = remember(state.allBots, startingEqBase) {
        BotPerformanceAnalytics.computePortfolio(state.allBots, startingBalanceUsd = startingEqBase)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("auto_bot_result_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        if (state.isLoading) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = BullishEmerald)
                Text(
                    text = "Loading demo bot results...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 0. Live Bots | Demo Source Toggle (when connected to Side Candle paper broker)
                if (state.hasLiveSource) {
                    item(key = "source_toggle") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BotResultSource.entries.forEach { src ->
                                val selected = state.source == src
                                val (selBg, selFg) = when (src) {
                                    BotResultSource.LIVE -> DiagnosticCyanContainer to DiagnosticCyan
                                    BotResultSource.DEMO -> GoldAmberContainer to GoldAmber
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.selectSource(src) },
                                    label = {
                                        Text(
                                            text = src.label,
                                            maxLines = 1,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = selBg,
                                        selectedLabelColor = selFg
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("bot_result_source_${src.name.lowercase(Locale.US)}")
                                )
                            }
                        }
                    }
                }

                // 1. Combined Total Profit / Loss summary line (+ synced Total Equity in Live mode)
                item(key = "total_pnl_summary") {
                    TotalPnlSummaryCard(
                        totalPnlUsd = state.totalProfitLossUsd,
                        botCount = state.allBots.size,
                        source = state.source,
                        totalAccountEquityUsd = totalAccountEquityUsd,
                        accountBalanceUsd = accountBalanceUsd
                    )
                }

                // 1b. Interactive Portfolio Equity Curve & Pro Performance Analytics
                item(key = "portfolio_equity_curve") {
                    BotEquityCurveCard(
                        title = if (state.source == BotResultSource.LIVE) "Portfolio Equity Curve" else "Demo Portfolio Equity Curve",
                        subtitle = "Tap or drag curve to inspect each trade",
                        metrics = portfolioMetrics,
                        testTagPrefix = "portfolio_equity_curve"
                    )
                }

                // 2. Three filter chips: All | Profit | Loss
                item(key = "filter_chips") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BotResultFilter.entries.forEach { filter ->
                            val count = when (filter) {
                                BotResultFilter.ALL -> state.allBots.size
                                BotResultFilter.PROFIT -> profitCount
                                BotResultFilter.LOSS -> lossCount
                            }
                            val selected = state.selectedFilter == filter
                            val (selBg, selFg) = when (filter) {
                                BotResultFilter.ALL -> DiagnosticCyanContainer to DiagnosticCyan
                                BotResultFilter.PROFIT -> BullishEmeraldContainer to BullishEmerald
                                BotResultFilter.LOSS -> BearishCrimsonContainer to BearishCrimson
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.selectFilter(filter) },
                                label = {
                                    Text(
                                        text = "${filter.label} ($count)",
                                        maxLines = 1,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = selBg,
                                    selectedLabelColor = selFg
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("bot_result_filter_${filter.name.lowercase(Locale.US)}")
                            )
                        }
                    }
                }

                // 3. Bot list (or friendly empty state)
                if (state.filteredBots.isEmpty()) {
                    item(key = "empty_bots") {
                        EmptyStateCard(
                            icon = Icons.Filled.SmartToy,
                            title = "No Bots in ${state.selectedFilter.label}",
                            description = "No demo bots currently match this filter.",
                            accentColor = DiagnosticCyan,
                            action = if (state.selectedFilter != BotResultFilter.ALL) {
                                {
                                    FilledTonalButton(
                                        onClick = { viewModel.selectFilter(BotResultFilter.ALL) },
                                        shape = CircleShape,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Show All Bots")
                                    }
                                }
                            } else {
                                null
                            }
                        )
                    }
                } else {
                    items(state.filteredBots, key = { it.id }) { bot ->
                        BotResultRow(
                            bot = bot,
                            onClick = { viewModel.selectBot(bot.id) }
                        )
                    }
                }
            }
        }
    }

    // Detail Bottom Sheet when a bot row is tapped
    val selectedBot = state.selectedBot
    if (selectedBot != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                showStartStopConfirm = false
                showAllTradesDialog = false
                showSettingsDialog = false
                viewModel.dismissBotDetail()
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            BotDetailSheetContent(
                bot = selectedBot,
                onRequestToggleRunning = { showStartStopConfirm = true },
                onViewAllTrades = { showAllTradesDialog = true },
                onOpenSettings = { showSettingsDialog = true },
                onClose = { viewModel.dismissBotDetail() }
            )
        }

        // 1. Start / Stop Confirmation Dialog
        if (showStartStopConfirm) {
            val actionVerb = if (selectedBot.isRunning) "Stop" else "Start"
            AlertDialog(
                onDismissRequest = { showStartStopConfirm = false },
                title = { Text("$actionVerb ${selectedBot.name}?") },
                text = {
                    val modeLabel = if (state.source == BotResultSource.LIVE) "paper trading" else "demo execution"
                    Text(
                        if (selectedBot.isRunning) {
                            "This will stop $modeLabel for '${selectedBot.name}'."
                        } else {
                            "This will start $modeLabel for '${selectedBot.name}' using ${selectedBot.lotSize} lot."
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.confirmToggleBotRunning(selectedBot.id)
                            showStartStopConfirm = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selectedBot.isRunning) BearishCrimson else BullishEmerald,
                            contentColor = if (selectedBot.isRunning) OnBearishCrimson else OnBullishEmerald
                        ),
                        modifier = Modifier.testTag("confirm_bot_toggle_button")
                    ) {
                        Text(actionVerb)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showStartStopConfirm = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // 2. View All Trades Modal Dialog
        if (showAllTradesDialog) {
            AllTradesModalDialog(
                bot = selectedBot,
                onDismiss = { showAllTradesDialog = false }
            )
        }

        // 3. Bot Settings Modal Dialog (Lot Size, Max Daily Loss, Trailing Stop, Breakeven & Alerts)
        if (showSettingsDialog) {
            BotSettingsModalDialog(
                bot = selectedBot,
                onDismiss = { showSettingsDialog = false },
                onSave = { lot, maxLoss, trailPts, beTriggerPts, beOffsetPts, notifyFills ->
                    viewModel.saveBotRiskSettings(
                        botId = selectedBot.id,
                        lotSize = lot,
                        maxDailyLoss = maxLoss,
                        trailingStopPoints = trailPts,
                        breakevenTriggerPoints = beTriggerPts,
                        breakevenOffsetPoints = beOffsetPts,
                        notifyOnTradeFill = notifyFills
                    )
                    showSettingsDialog = false
                }
            )
        }
    }
}

@Composable
private fun TotalPnlSummaryCard(
    totalPnlUsd: Double,
    botCount: Int,
    source: BotResultSource,
    totalAccountEquityUsd: Double? = null,
    accountBalanceUsd: Double? = null
) {
    val isPositive = totalPnlUsd >= 0.0
    val accent = if (isPositive) BullishEmerald else BearishCrimson
    val arrow = if (isPositive) "▲" else "▼"
    val isLive = source == BotResultSource.LIVE

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_bot_result_summary")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Total Combined P/L",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusBadge(
                            label = if (isLive) "LIVE SYNCED" else "DEMO ONLY",
                            containerColor = if (isLive) DiagnosticCyanContainer else GoldAmberContainer,
                            contentColor = if (isLive) DiagnosticCyan else GoldAmber
                        )
                    }
                    Text(
                        text = if (isLive) {
                            "$botCount live paper bot(s) • Synced to Total Equity"
                        } else {
                            "$botCount demo bots • Isolated from Total Equity"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "$arrow ${formatSignedUsd(totalPnlUsd)}",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }

            if (isLive && totalAccountEquityUsd != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_bot_result_total_equity"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Total Account Equity",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (accountBalanceUsd != null) {
                            Text(
                                text = "Balance $${String.format(Locale.US, "%,.2f", accountBalanceUsd)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = "$${String.format(Locale.US, "%,.2f", totalAccountEquityUsd)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = DiagnosticCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun BotResultRow(
    bot: Bot,
    onClick: () -> Unit
) {
    val isProfit = bot.isProfit
    val pnlColor = if (isProfit) BullishEmerald else BearishCrimson
    val arrow = if (isProfit) "▲" else "▼"

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("bot_result_row_${bot.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Subtle running / stopped status dot
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (bot.isRunning) BullishEmerald else MaterialTheme.colorScheme.outline)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = bot.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val protectionTag = buildList {
                        if (bot.breakevenTriggerPoints > 0.0) add("BE")
                        if (bot.trailingStopPoints > 0.0) add("Trail")
                    }.joinToString("+")
                    val subtitleText = buildString {
                        append(if (bot.isRunning) "Running" else "Stopped")
                        append(" • ${bot.totalTrades} trades")
                        if (protectionTag.isNotEmpty()) append(" • $protectionTag")
                    }
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BotMiniSparkline(trades = bot.trades)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = arrow,
                        style = MaterialTheme.typography.titleMedium,
                        color = pnlColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = formatSignedUsd(bot.totalProfitLoss),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = pnlColor
                    )
                }
            }
        }
    }
}

@Composable
private fun BotDetailSheetContent(
    bot: Bot,
    onRequestToggleRunning: () -> Unit,
    onViewAllTrades: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit
) {
    val pnlColor = if (bot.isProfit) BullishEmerald else BearishCrimson
    val arrow = if (bot.isProfit) "▲" else "▼"
    val botMetrics = remember(bot.trades) {
        BotPerformanceAnalytics.compute(bot.trades, startingBalanceUsd = 10_000.0, newestFirst = true)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header: Bot name + running badge + Total P/L
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = bot.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        label = if (bot.isRunning) "RUNNING" else "STOPPED",
                        containerColor = if (bot.isRunning) BullishEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = if (bot.isRunning) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        showDot = bot.isRunning
                    )
                    StatusBadge(
                        label = "${bot.lotSize} lot • Loss $${bot.maxDailyLoss.toInt()}",
                        containerColor = DiagnosticCyanContainer,
                        contentColor = DiagnosticCyan
                    )
                }
                if (bot.trailingStopPoints > 0.0 || bot.breakevenTriggerPoints > 0.0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (bot.breakevenTriggerPoints > 0.0) {
                            StatusBadge(
                                label = "BE @ ${bot.breakevenTriggerPoints.toInt()}pt (+${bot.breakevenOffsetPoints.toInt()})",
                                containerColor = GoldAmberContainer,
                                contentColor = GoldAmber
                            )
                        }
                        if (bot.trailingStopPoints > 0.0) {
                            StatusBadge(
                                label = "TRAIL ${bot.trailingStopPoints.toInt()}pt",
                                containerColor = BullishEmeraldContainer,
                                contentColor = BullishEmerald
                            )
                        }
                    }
                }
            }
            Text(
                text = "$arrow ${formatSignedUsd(bot.totalProfitLoss)}",
                style = MaterialTheme.typography.titleLarge,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = pnlColor
            )
        }

        // 4 compact stats: Total Trades | Wins | Losses | Win Rate
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatPill(label = "Trades", value = bot.totalTrades.toString(), modifier = Modifier.weight(1f))
            StatPill(label = "Wins", value = bot.wins.toString(), valueColor = BullishEmerald, modifier = Modifier.weight(1f))
            StatPill(label = "Losses", value = bot.losses.toString(), valueColor = BearishCrimson, modifier = Modifier.weight(1f))
            StatPill(label = "Win Rate", value = "${bot.winRatePercent}%", valueColor = DiagnosticCyan, modifier = Modifier.weight(1f))
        }

        // Per-Bot Equity Curve & Pro Analytics
        BotEquityCurveCard(
            title = "Bot Equity & Risk Analytics",
            subtitle = "Scrub curve for trade-by-trade P/L",
            metrics = botMetrics,
            testTagPrefix = "detail_bot_equity_curve"
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Last 5 Trades
        Text(
            text = "Last 5 Trades",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        if (bot.lastFiveTrades.isEmpty()) {
            Text(
                text = "No trades recorded yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                bot.lastFiveTrades.forEach { trade ->
                    TradeRowItem(trade = trade)
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // 4 Action Buttons: Start/Stop, View All Trades, Bot Settings, Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRequestToggleRunning,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (bot.isRunning) BearishCrimson else BullishEmerald,
                    contentColor = if (bot.isRunning) OnBearishCrimson else OnBullishEmerald
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("sheet_start_stop_bot_button")
            ) {
                Icon(
                    imageVector = if (bot.isRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = if (bot.isRunning) "Stop bot" else "Start bot",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (bot.isRunning) "Stop Bot" else "Start Bot", fontWeight = FontWeight.Bold)
            }

            FilledTonalButton(
                onClick = onViewAllTrades,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("sheet_view_all_trades_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ReceiptLong,
                    contentDescription = "View all trades",
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("View All Trades", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("sheet_bot_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Bot settings",
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Bot Settings")
            }

            OutlinedButton(
                onClick = onClose,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("sheet_close_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close bot detail",
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Close")
            }
        }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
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
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TradeRowItem(trade: Trade) {
    val isBuy = trade.side == TradeSide.BUY
    val pnlColor = if (trade.profitLossUsd >= 0.0) BullishEmerald else BearishCrimson

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBadge(
                    label = trade.side.label,
                    containerColor = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                    contentColor = if (isBuy) BullishEmerald else BearishCrimson
                )
                Column {
                    Text(
                        text = trade.symbol,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = trade.timestampLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = formatSignedUsd(trade.profitLossUsd),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = pnlColor
            )
        }
    }
}

@Composable
private fun AllTradesModalDialog(
    bot: Bot,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("${bot.name} — All Trades (${bot.totalTrades})")
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(bot.trades, key = { it.id }) { trade ->
                    TradeRowItem(trade = trade)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_all_trades_dialog_button")
            ) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun BotSettingsModalDialog(
    bot: Bot,
    onDismiss: () -> Unit,
    onSave: (
        lotSize: Double,
        maxDailyLoss: Double,
        trailingStopPoints: Double,
        breakevenTriggerPoints: Double,
        breakevenOffsetPoints: Double,
        notifyOnTradeFill: Boolean
    ) -> Unit
) {
    var lotText by remember(bot.id) { mutableStateOf(bot.lotSize.toString()) }
    var maxLossText by remember(bot.id) { mutableStateOf(bot.maxDailyLoss.toInt().toString()) }
    var trailingText by remember(bot.id) {
        mutableStateOf(if (bot.trailingStopPoints > 0.0) bot.trailingStopPoints.toInt().toString() else "0")
    }
    var beTriggerText by remember(bot.id) {
        mutableStateOf(if (bot.breakevenTriggerPoints > 0.0) bot.breakevenTriggerPoints.toInt().toString() else "0")
    }
    var beOffsetText by remember(bot.id) {
        mutableStateOf(bot.breakevenOffsetPoints.toInt().toString())
    }
    var notifyOnFill by remember(bot.id) { mutableStateOf(bot.notifyOnTradeFill) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${bot.name} Risk & Alerts") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Configure position sizing, daily risk guard, trailing stop, auto-breakeven, and instant fill alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = lotText,
                        onValueChange = { lotText = it },
                        label = { Text("Lot Size") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bot_settings_lot_input")
                    )
                    OutlinedTextField(
                        value = maxLossText,
                        onValueChange = { maxLossText = it },
                        label = { Text("Daily Loss ($)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bot_settings_max_loss_input")
                    )
                }
                OutlinedTextField(
                    value = trailingText,
                    onValueChange = { trailingText = it },
                    label = { Text("Trailing Stop (pts, 0 = Off)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bot_settings_trailing_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = beTriggerText,
                        onValueChange = { beTriggerText = it },
                        label = { Text("BE Trigger (pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bot_settings_be_trigger_input")
                    )
                    OutlinedTextField(
                        value = beOffsetText,
                        onValueChange = { beOffsetText = it },
                        label = { Text("BE Lock (+pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bot_settings_be_offset_input")
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Trade-Fill & Protection Alerts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Notify on entry, breakeven lock, trail SL, TP & SL hit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = notifyOnFill,
                        onCheckedChange = { notifyOnFill = it },
                        modifier = Modifier.testTag("bot_settings_notify_fill_switch")
                    )
                }
                errorText?.let { err ->
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = BearishCrimson
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lot = lotText.toDoubleOrNull()
                    val maxLoss = maxLossText.toDoubleOrNull()
                    val trail = trailingText.trim().ifEmpty { "0" }.toDoubleOrNull()
                    val beTrig = beTriggerText.trim().ifEmpty { "0" }.toDoubleOrNull()
                    val beOff = beOffsetText.trim().ifEmpty { "0" }.toDoubleOrNull()
                    if (lot == null || lot <= 0.0 || maxLoss == null || maxLoss <= 0.0 ||
                        trail == null || trail < 0.0 || beTrig == null || beTrig < 0.0 || beOff == null || beOff < 0.0
                    ) {
                        errorText = "Enter valid numbers (lot & daily loss > 0; points >= 0)."
                    } else {
                        onSave(lot, maxLoss, trail, beTrig, beOff, notifyOnFill)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = BullishEmerald,
                    contentColor = OnBullishEmerald
                ),
                modifier = Modifier.testTag("save_bot_settings_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatSignedUsd(amount: Double): String {
    val sign = if (amount >= 0.0) "+" else "-"
    return String.format(Locale.US, "%s$%.2f", sign, abs(amount))
}
