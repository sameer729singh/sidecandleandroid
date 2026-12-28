package com.sidecandle.app.ui.broker

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.broker.BotActivityEvent
import com.sidecandle.app.broker.NewsFilterEngine
import com.sidecandle.app.broker.PositionSizingMode
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.autobotrun.AutoBotRunMapper
import com.sidecandle.app.autobotrun.AutoBotRunStatus
import com.sidecandle.app.ui.autobotrun.AutoBotRunHeaderPill
import com.sidecandle.app.ui.components.BrokerLatencyPill
import com.sidecandle.app.ui.components.CircularLossGauge
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.OdometerText
import com.sidecandle.app.ui.components.PressHoldKillSwitch
import com.sidecandle.app.ui.components.RadarPulseDot
import com.sidecandle.app.ui.components.SoftPillBadge
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.rememberCountUpDouble
import com.sidecandle.app.ui.components.rememberCountUpInt
import com.sidecandle.app.ui.components.tabular
import com.sidecandle.app.ui.customstrategy.BotRunnerWorkspaceCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.SmartToy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AutoTradeScreen(
    state: SideCandleUiState,
    onToggleAutoTrading: (Boolean) -> Unit,
    onStartMonitoring: () -> Unit,
    onPauseMonitoring: () -> Unit,
    onResumeMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onTriggerEmergencyStop: () -> Unit,
    onResetEmergencyStop: () -> Unit,
    onSelectChartSymbol: (String) -> Unit,
    onSelectChartTimeframe: (ChartTimeframe) -> Unit,
    onSaveAutoTradingConfig: (AutoTradingConfig) -> Unit,
    onRefreshBroker: () -> Unit,
    onOpenBrokerAccount: () -> Unit,
    onOpenStrategies: () -> Unit,
    onApproveSignal: (Long) -> Unit,
    onDismissSignal: (Long) -> Unit,
    onCreateNewBot: () -> Unit = {},
    onOpenBotTemplates: () -> Unit = onOpenStrategies,
    onEditBot: (Long) -> Unit = {},
    onOpenBotMonitor: (Long) -> Unit = {},
    onStartBot: (CustomStrategyEntity) -> Unit = {},
    onPauseBot: (CustomStrategyEntity) -> Unit = {},
    onStopBot: (CustomStrategyEntity) -> Unit = {},
    onEmergencyStopAllBots: (Boolean) -> Unit = { onTriggerEmergencyStop() },
    onOpenAutoBotResult: () -> Unit = {},
    onOpenAutoBotRun: () -> Unit = {},
    onOpenEmaTrendlineBot: () -> Unit = {},
    onOpenHedgeBot: () -> Unit = {},
    onToggleNewsFilter: (Boolean) -> Unit = {},
    onChangeNewsFilterBufferMinutes: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val cfg = state.autoTradingConfig
    val monitor = state.monitorState
    val snap = state.marketSnapshot
    val isEmergency = state.tradingLock.emergencyStopActive
    val isMonitorActive = monitor.isEffectivelyActive(snap.feedHealth)
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()) }

    val realizedTodayUsd = remember(state.closedBrokerPositions, state.paperTrades) {
        val today = LocalDate.now(ZoneId.systemDefault())
        val brokerToday = state.closedBrokerPositions
            .filter { pos ->
                val closedAt = pos.closedAtEpochMs ?: pos.updatedAtEpochMs
                Instant.ofEpochMilli(closedAt).atZone(ZoneId.systemDefault()).toLocalDate() == today
            }
            .sumOf { it.realizedPnlUsd ?: 0.0 }
        val botToday = state.paperTrades
            .filter { trade ->
                trade.status.equals("CLOSED", ignoreCase = true) &&
                    Instant.ofEpochMilli(trade.closedAtEpochMs ?: trade.openedAtEpochMs)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate() == today
            }
            .sumOf { it.profitLossUsd ?: 0.0 }
        brokerToday + botToday
    }

    val pendingSignals = remember(state.brokerSignals) {
        state.brokerSignals.filter { it.approvalStatus == "DETECTED" }
    }

    val strategyOptions = remember(state.strategies, state.customStrategies) {
        buildList {
            add("All Enabled Strategies")
            addAll(state.strategies.map { it.name })
            addAll(state.customStrategies.map { it.name })
        }.distinct()
    }

    val symbolOptions = remember(state.marketInstruments) {
        (state.marketInstruments.filter { it.supportsBrokerExecution }.map { it.symbol } +
            listOf("XAUUSD", "EURUSD", "GBPUSD", "USDJPY", "BTCUSDT", "ETHUSDT")).distinct()
    }

    var executionMode by remember { mutableStateOf(cfg.executionMode) }
    var selectedStrategy by remember { mutableStateOf(cfg.selectedStrategyName) }
    var sizingMode by remember { mutableStateOf(cfg.positionSizingMode) }
    var fixedLotText by remember { mutableStateOf(cfg.fixedLotSize.toString()) }
    var riskPctText by remember { mutableStateOf(cfg.riskPercentPerTrade.toString()) }
    var slPointsText by remember { mutableStateOf(cfg.defaultStopLossPoints.toInt().toString()) }
    var tpPointsText by remember { mutableStateOf(cfg.defaultTakeProfitPoints.toInt().toString()) }
    var maxOpenText by remember { mutableStateOf(cfg.maxOpenPositions.toString()) }
    var maxDailyLossText by remember { mutableStateOf(cfg.maxDailyLossUsd.toInt().toString()) }
    var maxDailyTradesText by remember { mutableStateOf(cfg.maxDailyTrades.toString()) }
    var maxSpreadText by remember { mutableStateOf(cfg.maxSpreadPoints.toInt().toString()) }
    var sessionStartText by remember { mutableStateOf(cfg.sessionStartHourUtc.toString()) }
    var sessionEndText by remember { mutableStateOf(cfg.sessionEndHourUtc.toString()) }
    var configError by remember { mutableStateOf<String?>(null) }

    var showRulesDrawer by rememberSaveable { mutableStateOf(false) }
    var showActivityDrawer by rememberSaveable { mutableStateOf(false) }
    var showNewsFilterDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(cfg) {
        executionMode = cfg.executionMode
        selectedStrategy = cfg.selectedStrategyName
        sizingMode = cfg.positionSizingMode
        fixedLotText = cfg.fixedLotSize.toString()
        riskPctText = cfg.riskPercentPerTrade.toString()
        slPointsText = cfg.defaultStopLossPoints.toInt().toString()
        tpPointsText = cfg.defaultTakeProfitPoints.toInt().toString()
        maxOpenText = cfg.maxOpenPositions.toString()
        maxDailyLossText = cfg.maxDailyLossUsd.toInt().toString()
        maxDailyTradesText = cfg.maxDailyTrades.toString()
        maxSpreadText = cfg.maxSpreadPoints.toInt().toString()
        sessionStartText = cfg.sessionStartHourUtc.toString()
        sessionEndText = cfg.sessionEndHourUtc.toString()
    }

    val palette = SideCandleTheme.palette
    val botActive = cfg.autoTradingEnabled && !isEmergency
    val dailyLossLimit = cfg.maxDailyLossUsd.coerceAtLeast(1.0)
    val dailyLossUsed = (-realizedTodayUsd).coerceAtLeast(0.0)
    val lossFraction = (dailyLossUsed / dailyLossLimit).toFloat().coerceIn(0f, 1f)
    val lossPercent = (lossFraction * 100f).toInt()
    val botStatusSummary = remember(
        state.customStrategies,
        state.strategies,
        state.emaTrendlineState,
        state.hedgeBotState,
        state.botPauseTimers
    ) {
        val unified = AutoBotRunMapper.buildUnifiedList(
            customStrategies = state.customStrategies,
            builtInStrategies = state.strategies,
            emaTrendlineState = state.emaTrendlineState,
            pauseTimers = state.botPauseTimers,
            paperTrades = state.paperTrades,
            closedBrokerPositions = state.closedBrokerPositions,
            hedgeBotState = state.hedgeBotState,
            nowEpochMs = System.currentTimeMillis()
        )
        Triple(
            unified.count { it.status == AutoBotRunStatus.RUNNING },
            unified.count { it.status == AutoBotRunStatus.PAUSED },
            unified.count { it.status == AutoBotRunStatus.OFF }
        )
    }
    val totalBotCount = (botStatusSummary.first + botStatusSummary.second + botStatusSummary.third).coerceAtLeast(1)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 840.dp)
            .testTag("auto_trade_screen"),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. V3.0 Daily Loss Ring Gauge + 2-Column Mini Bot Grid + News Filter + Kill Switch
        item(key = "daily_loss_ring_card") {
            FintechCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Daily Loss Guard",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    SoftPillBadge(
                        text = if (isEmergency) "Paused · Stop" else "Run · ${botStatusSummary.first}",
                        contentColor = if (isEmergency) palette.coral else palette.emerald,
                        containerColor = if (isEmergency) palette.coralSoft else palette.emeraldSoft
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularLossGauge(
                        progressFraction = lossFraction,
                        percentLabel = "$lossPercent%",
                        subtitle = "Daily Loss Used",
                        size = 152.dp,
                        strokeWidth = 7.dp
                    )
                }

                Text(
                    text = "$${String.format(Locale.US, "%,.0f", dailyLossUsed)} / $${String.format(Locale.US, "%,.0f", dailyLossLimit)}",
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                // Compact Status Progress Bars
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BotStatusMiniBar("Running", botStatusSummary.first, totalBotCount, palette.royalBlue, palette.inputSurface, palette.textPrimary, palette.textSecondary)
                    BotStatusMiniBar("Paused", botStatusSummary.second, totalBotCount, palette.amber, palette.inputSurface, palette.textPrimary, palette.textSecondary)
                    BotStatusMiniBar("Off", botStatusSummary.third, totalBotCount, palette.textMuted, palette.inputSurface, palette.textPrimary, palette.textSecondary)
                }
            }
        }

        // 0b. V3.0 Side-by-Side 2-Column Mini Bot Cards (HeikinAshi | HedgeBot)
        item(key = "v3_mini_bot_grid") {
            val heikinBot = state.customStrategies.firstOrNull { it.name.contains("Heikin", ignoreCase = true) }
            val heikinRunning = heikinBot?.isEnabled == true && botActive
            val hedgeBasket = state.hedgeBotState.activeBasket
            val hedgeManaging = state.hedgeBotState.config.isEnabled || hedgeBasket != null
            val heikinPnl = remember(state.paperTrades) {
                state.paperTrades.filter { it.strategyName.contains("Heikin", ignoreCase = true) }
                    .sumOf { it.profitLossUsd ?: 0.0 }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FintechCard(
                    cornerRadius = 22.dp,
                    contentPadding = 14.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenAutoBotRun)
                        .testTag("bots_mini_card_heikin")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.emeraldSoft)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SmartToy,
                                contentDescription = "HeikinAshi",
                                tint = palette.emerald,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        SoftPillBadge(
                            text = if (heikinRunning) "RUNNING" else "OFF",
                            contentColor = if (heikinRunning) palette.emerald else palette.textMuted,
                            containerColor = if (heikinRunning) palette.emeraldSoft else palette.inputSurface
                        )
                    }
                    Text(
                        text = "HeikinAshi",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${if (heikinPnl >= 0) "+" else "-"}$${String.format(Locale.US, "%.2f", kotlin.math.abs(heikinPnl))}",
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = if (heikinPnl >= 0) palette.emerald else palette.coral
                    )
                }

                FintechCard(
                    cornerRadius = 22.dp,
                    contentPadding = 14.dp,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenHedgeBot)
                        .testTag("bots_mini_card_hedgebot")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.amberSoft)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = "HedgeBot",
                                tint = palette.amber,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        SoftPillBadge(
                            text = if (hedgeManaging) "MANAGING" else "IDLE",
                            contentColor = if (hedgeManaging) palette.amber else palette.textMuted,
                            containerColor = if (hedgeManaging) palette.amberSoft else palette.inputSurface
                        )
                    }
                    Text(
                        text = "HedgeBot",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = hedgeBasket?.let { "Pair · ${it.legs.size} legs" } ?: "Standby",
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = if (hedgeBasket != null) palette.amber else palette.textSecondary
                    )
                }
            }
        }

        // 0c. V3.0 Built-in CPI / NFP / FOMC News Filter Row
        item(key = "v3_news_filter_row") {
            val nf = state.newsFilterState
            FintechCard(
                cornerRadius = 22.dp,
                contentPadding = 14.dp,
                modifier = Modifier
                    .clickable { showNewsFilterDialog = true }
                    .testTag("bots_news_filter_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (nf.isPausedForNews) palette.amberSoft else palette.inputSurface)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CalendarMonth,
                            contentDescription = "News Filter",
                            tint = if (nf.isPausedForNews) palette.amber else palette.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "News Filter",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            SoftPillBadge(
                                text = nf.statusBadgeText,
                                contentColor = when {
                                    !nf.enabled -> palette.textMuted
                                    nf.isPausedForNews -> palette.amber
                                    else -> palette.royalBlue
                                },
                                containerColor = when {
                                    !nf.enabled -> palette.inputSurface
                                    nf.isPausedForNews -> palette.amberSoft
                                    else -> palette.royalBlueSoft
                                }
                            )
                        }
                        Text(
                            text = nf.summarySubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open news schedule",
                        tint = palette.textMuted
                    )
                }
            }
        }

        // 0d. V3.0 Calm Rose Press-and-Hold Kill Switch Capsule
        item(key = "v3_kill_switch_bar") {
            PressHoldKillSwitch(
                label = if (isEmergency) "Kill Switch Active · Hold to Reset" else "Hold to Kill Switch (Pause All Bots)",
                activeLabel = if (isEmergency) "Keep holding to unlock…" else "Keep holding to halt all bots…",
                onTriggered = {
                    if (isEmergency) onResetEmergencyStop() else onTriggerEmergencyStop()
                }
            )
        }

        // 1. Emerald-Tinted Hero Auto-Trading Control Card with 3s breathing glow when active
        item(key = "auto_hero_control") {
            val isActivelyRunning = botActive && !monitor.isPaused
            val heroBorder = if (isActivelyRunning) {
                val breathTransition = rememberInfiniteTransition(label = "auto_hero_breath")
                val breathAlpha by breathTransition.animateFloat(
                    initialValue = 0.30f,
                    targetValue = 0.78f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1500, easing = MotionTokens.EaseOutCurve),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "auto_hero_breath_alpha"
                )
                BullishEmerald.copy(alpha = breathAlpha)
            } else {
                when {
                    isEmergency -> BearishCrimson.copy(alpha = 0.65f)
                    botActive && monitor.isPaused -> GoldAmber.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
            }
            val heroBrush = when {
                isEmergency -> Brush.verticalGradient(
                    colors = listOf(BearishCrimson.copy(alpha = 0.14f), MaterialTheme.colorScheme.surfaceContainer)
                )
                botActive && monitor.isPaused -> Brush.verticalGradient(
                    colors = listOf(GoldAmber.copy(alpha = 0.11f), MaterialTheme.colorScheme.surfaceContainer)
                )
                botActive -> Brush.verticalGradient(
                    colors = listOf(BullishEmerald.copy(alpha = 0.16f), MaterialTheme.colorScheme.surfaceContainer)
                )
                else -> Brush.verticalGradient(
                    colors = listOf(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.surfaceContainer)
                )
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(if (botActive && !isEmergency) 1.2.dp else 0.9.dp, heroBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroBrush)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (isEmergency) {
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
                                    text = "Emergency Stop Active — All auto trades paused",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BearishCrimson,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onResetEmergencyStop,
                                    modifier = Modifier.testTag("auto_reset_emergency_button")
                                ) {
                                    Text("Unlock", color = BullishEmerald, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    val botRunItems = remember(
                        state.customStrategies,
                        state.strategies,
                        state.emaTrendlineState,
                        state.hedgeBotState,
                        state.botPauseTimers
                    ) {
                        AutoBotRunMapper.buildUnifiedList(
                            customStrategies = state.customStrategies,
                            builtInStrategies = state.strategies,
                            emaTrendlineState = state.emaTrendlineState,
                            pauseTimers = state.botPauseTimers,
                            paperTrades = emptyList(),
                            closedBrokerPositions = emptyList(),
                            hedgeBotState = state.hedgeBotState
                        )
                    }
                    val runningBotsCount = remember(botRunItems) {
                        botRunItems.count { it.status == AutoBotRunStatus.RUNNING }
                    }
                    val pausedBotsCount = remember(botRunItems) {
                        botRunItems.count { it.status == AutoBotRunStatus.PAUSED }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrokerLatencyPill(
                            heartbeat = state.heartbeatState,
                            onClick = onOpenBrokerAccount
                        )
                        AutoBotRunHeaderPill(
                            runningCount = runningBotsCount,
                            pausedCount = pausedBotsCount,
                            onClick = onOpenAutoBotRun
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Text(
                                text = if (botActive) "Auto-Trading Active" else "Auto-Trading Off",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (botActive) {
                                    "Watching ${snap.symbol} (${snap.timeframe.label}) · ${cfg.executionMode.label}"
                                } else {
                                    "Turn on to execute verified strategy signals"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Switch(
                            checked = botActive,
                            onCheckedChange = onToggleAutoTrading,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = if (palette.isDark) OnBullishEmerald else androidx.compose.ui.graphics.Color.White,
                                checkedTrackColor = BullishEmerald,
                                uncheckedThumbColor = if (palette.isDark) androidx.compose.ui.graphics.Color(0xFFC2C6D6) else androidx.compose.ui.graphics.Color.White,
                                uncheckedTrackColor = if (palette.isDark) androidx.compose.ui.graphics.Color(0xFF32353C) else palette.hairline
                            ),
                            modifier = Modifier.testTag("auto_trading_master_switch")
                        )
                    }

                    // Action Row: Pause Watch (amber) + Stop All (coral red)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!monitor.isMonitoringRequested) {
                            Button(
                                onClick = onStartMonitoring,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BullishEmerald,
                                    contentColor = OnBullishEmerald
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("auto_start_monitor_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Start Watch", fontWeight = FontWeight.Bold)
                            }
                        } else if (monitor.isPaused) {
                            Button(
                                onClick = onResumeMonitoring,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BullishEmerald,
                                    contentColor = OnBullishEmerald
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("auto_resume_monitor_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Surface(
                                onClick = onPauseMonitoring,
                                shape = RoundedCornerShape(10.dp),
                                color = GoldAmberContainer,
                                border = BorderStroke(0.9.dp, GoldAmber.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("auto_pause_monitor_button")
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                ) {
                                    Icon(Icons.Filled.Pause, contentDescription = null, tint = GoldAmber, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pause Watch", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = GoldAmber)
                                }
                            }
                        }

                        Button(
                            onClick = onTriggerEmergencyStop,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BearishCrimson,
                                contentColor = OnBearishCrimson
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("auto_emergency_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop All", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (monitor.isMonitoringRequested) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isMonitorActive) state.currentBotActivity else "Chart monitor paused",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onStopMonitoring,
                                modifier = Modifier.testTag("auto_stop_monitor_button")
                            ) {
                                Text("Stop Watch", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // 2. Clean 2x2 Summary Snapshot with count-up/rolling tabular metrics
        item(key = "auto_summary_grid") {
            val animatedEquity = rememberCountUpDouble(state.brokerAccount.equity, startFromZero = false)
            val animatedTodayPnl = rememberCountUpDouble(realizedTodayUsd, startFromZero = true)
            val animatedOpenTrades = rememberCountUpInt(state.brokerAccount.openPositionsCount)
            val todayPositive = realizedTodayUsd >= 0.0
            val todayColor by animateColorAsState(
                targetValue = if (realizedTodayUsd > 0.0) BullishEmerald else if (realizedTodayUsd < 0.0) BearishCrimson else MaterialTheme.colorScheme.onSurface,
                animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
                label = "auto_today_pnl_color"
            )
            val formattedToday = if (animatedTodayPnl >= 0.0) String.format(Locale.US, "+$%.2f", animatedTodayPnl)
            else String.format(Locale.US, "-$%.2f", kotlin.math.abs(animatedTodayPnl))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = onOpenBrokerAccount,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Paper Equity", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OdometerText(
                                text = "$${String.format(Locale.US, "%,.2f", animatedEquity)}",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Today's P/L", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = formattedToday,
                                    style = MaterialTheme.typography.titleLarge.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = todayColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = if (todayPositive) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                                    contentDescription = null,
                                    tint = todayColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Open Trades", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "$animatedOpenTrades / ${cfg.maxOpenPositions}",
                                style = MaterialTheme.typography.titleLarge.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Surface(
                        onClick = onOpenStrategies,
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Active Strategy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (cfg.selectedStrategyName.startsWith("All", ignoreCase = true)) "All Enabled" else cfg.selectedStrategyName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                RadarPulseDot(
                                    color = if (botActive) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    dotSize = 7.dp,
                                    active = botActive
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2a. Quick Entry to Lite "Auto Bot Result" Scoreboard Sub-Page
        item(key = "auto_bot_result_entry") {
            Surface(
                onClick = onOpenAutoBotResult,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .testTag("open_auto_bot_result_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Assessment,
                            contentDescription = "Auto Bot Result",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Auto Bot Result",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = "LIVE & DEMO",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "Live bot P/L, equity curve & demo toggle",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open Auto Bot Result",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2a-hedge. Featured HedgeBot (Manual First Trade + Live Auto-Hedge Engine)
        item(key = "hedgebot_featured_entry") {
            val hb = state.hedgeBotState
            val hbActive = hb.status == com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING ||
                hb.status == com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING
            val hbBadgeColor = when (hb.status) {
                com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING -> BullishEmerald
                com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING -> GoldAmber
                com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED -> GoldAmber
                com.sidecandle.app.hedgebot.HedgeBotStatus.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val hbBadgeBg = when (hb.status) {
                com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING -> BullishEmeraldContainer
                com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING -> if (palette.isDark) Color(0xFF422006) else GoldAmber.copy(alpha = 0.14f)
                com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED -> if (palette.isDark) Color(0xFF32353C) else GoldAmber.copy(alpha = 0.14f)
                com.sidecandle.app.hedgebot.HedgeBotStatus.OFF -> if (palette.isDark) Color(0xFF32353C) else MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val hbBadgeContent = when (hb.status) {
                com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING -> if (palette.isDark) Color(0xFFA7F3D0) else BullishEmerald
                com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING -> GoldAmber
                com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED -> if (palette.isDark) Color(0xFFC2C6D6) else GoldAmber
                com.sidecandle.app.hedgebot.HedgeBotStatus.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val hbLabel = when (hb.status) {
                com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING -> "ACTIVE"
                com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING -> "WAITING"
                com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED -> "PAUSED"
                com.sidecandle.app.hedgebot.HedgeBotStatus.OFF -> "OFF"
            }
            val basket = hb.activeBasket
            Surface(
                onClick = onOpenHedgeBot,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    if (palette.isDark) 1.dp else 0.9.dp,
                    if (hbActive) hbBadgeColor.copy(alpha = 0.4f) else if (palette.isDark) Color(0x40424754) else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 66.dp)
                    .testTag("open_hedgebot_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (hbActive) hbBadgeBg else MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "HedgeBot",
                            tint = hbBadgeColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "HedgeBot",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusBadge(
                                label = hbLabel,
                                containerColor = hbBadgeBg,
                                contentColor = hbBadgeContent,
                                pulseDot = hbActive
                            )
                        }
                        Text(
                            text = if (basket != null) {
                                "${basket.totalLegs}/${hb.config.effectiveMaxLegs} legs · ${com.sidecandle.app.hedgebot.HedgeBotEngine.formatSignedUsd(basket.netBasketPnlUsd)} · ${basket.symbol}"
                            } else {
                                "Manual Entry · Auto Hedge · ${hb.config.symbol} · ${hb.config.formatTriggerLabel()}"
                            },
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = "Open HedgeBot",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2a-new. Independent 200 EMA Trendline Breakout Bot (15m + optional 1m)
        item(key = "ema_trendline_bot_entry") {
            val etb = state.emaTrendlineState
            val etbActive = etb.isEnabled && !etb.isPaused
            Surface(
                onClick = onOpenEmaTrendlineBot,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(0.9.dp, if (etbActive) BullishEmerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 66.dp)
                    .testTag("open_ema_trendline_bot_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (etbActive) BullishEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = "200 EMA Trendline Breakout",
                            tint = if (etbActive) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "200 EMA Trendline Breakout",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusBadge(
                                label = etb.status.label.uppercase(),
                                containerColor = if (etbActive) BullishEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = if (etbActive) (if (palette.isDark) Color(0xFFA7F3D0) else BullishEmerald) else MaterialTheme.colorScheme.onSurfaceVariant,
                                pulseDot = etbActive
                            )
                        }
                        Text(
                            text = "${etb.config.symbol} · 15m · ${etb.config.executionMode.badge} · Min 1:${etb.config.minRiskRewardRatio.toInt()} R:R · ${etb.stats.totalTrades} trades",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open 200 EMA Trendline Breakout",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2b. Dedicated MT5 Bot Code Runner Workspace
        item(key = "auto_bot_code_runner") {
            BotRunnerWorkspaceCard(
                state = state,
                onCreateNewBot = onCreateNewBot,
                onOpenBotTemplates = onOpenBotTemplates,
                onEditBot = onEditBot,
                onOpenBotMonitor = onOpenBotMonitor,
                onStartBot = onStartBot,
                onPauseBot = onPauseBot,
                onStopBot = onStopBot,
                onEmergencyStopAllBots = onEmergencyStopAllBots
            )
        }

        // 3. Pending Approvals (shown right up front ONLY when signals await action)
        if (pendingSignals.isNotEmpty()) {
            item(key = "auto_pending_approvals_card") {
                TerminalCard(borderColor = GoldAmber.copy(alpha = 0.5f)) {
                    Text(
                        text = "Signals Waiting for Approval (${pendingSignals.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = GoldAmber
                    )
                    pendingSignals.take(5).forEach { sig ->
                        val isBuy = sig.direction.equals("BUY", ignoreCase = true)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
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
                                        StatusBadge(
                                            label = sig.direction,
                                            containerColor = if (isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                                            contentColor = if (isBuy) BullishEmerald else BearishCrimson
                                        )
                                        Text(
                                            text = "${sig.symbol} (${sig.timeframe})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = SmartAlertEngine.formatPrice(sig.entryPrice),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = JetBrainsMonoFontFamily
                                    )
                                }
                                Text(
                                    text = "${sig.strategyName} • ${sig.reason}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onApproveSignal(sig.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BullishEmerald,
                                            contentColor = OnBullishEmerald
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("auto_approve_signal_${sig.id}")
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Approve Trade", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { onDismissSignal(sig.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("auto_dismiss_signal_${sig.id}")
                                    ) {
                                        Text("Ignore")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Expandable Strategy & Risk Rules Drawer
        item(key = "auto_strategy_rules_expandable") {
            ExpandableSectionCard(
                title = "Strategy & Risk Rules",
                subtitle = "${cfg.executionMode.label} • ${cfg.fixedLotSize} lots • Max loss $${cfg.maxDailyLossUsd.toInt()}",
                icon = Icons.Filled.Tune,
                iconTint = DiagnosticCyan,
                expanded = showRulesDrawer,
                onToggle = { showRulesDrawer = !showRulesDrawer },
                headerTestTag = "auto_rules_expand_toggle"
            ) {
                Text("Execution Mode", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AutoTradingExecutionMode.entries, key = { it.name }) { mode ->
                        FilterChip(
                            selected = executionMode == mode,
                            onClick = { executionMode = mode },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("auto_exec_mode_${mode.name}")
                        )
                    }
                }

                Text("Strategy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(strategyOptions, key = { it }) { name ->
                        FilterChip(
                            selected = selectedStrategy == name,
                            onClick = { selectedStrategy = name },
                            label = { Text(name, maxLines = 1) }
                        )
                    }
                }

                Text("Watch Symbol & Timeframe", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(symbolOptions, key = { it }) { sym ->
                        FilterChip(
                            selected = snap.symbol.equals(sym, ignoreCase = true),
                            onClick = { onSelectChartSymbol(sym) },
                            label = { Text(sym, fontFamily = JetBrainsMonoFontFamily) }
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(ChartTimeframe.M1, ChartTimeframe.M5, ChartTimeframe.M15, ChartTimeframe.H1, ChartTimeframe.H4),
                        key = { it.code }
                    ) { tf ->
                        FilterChip(
                            selected = snap.timeframe == tf,
                            onClick = { onSelectChartTimeframe(tf) },
                            label = { Text(tf.label) }
                        )
                    }
                }

                Text("Position Sizing", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PositionSizingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sizingMode == mode,
                            onClick = { sizingMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sizingMode == PositionSizingMode.FIXED_LOT) {
                        OutlinedTextField(
                            value = fixedLotText,
                            onValueChange = { fixedLotText = it },
                            label = { Text("Fixed Lot") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        OutlinedTextField(
                            value = riskPctText,
                            onValueChange = { riskPctText = it },
                            label = { Text("Risk % / Trade") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = maxOpenText,
                        onValueChange = { maxOpenText = it },
                        label = { Text("Max Open") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = slPointsText,
                        onValueChange = { slPointsText = it },
                        label = { Text("Default SL (pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tpPointsText,
                        onValueChange = { tpPointsText = it },
                        label = { Text("Default TP (pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxDailyLossText,
                        onValueChange = { maxDailyLossText = it },
                        label = { Text("Daily Loss ($)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDailyTradesText,
                        onValueChange = { maxDailyTradesText = it },
                        label = { Text("Daily Trades") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxSpreadText,
                        onValueChange = { maxSpreadText = it },
                        label = { Text("Max Spread") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sessionStartText,
                        onValueChange = { sessionStartText = it },
                        label = { Text("Start UTC") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sessionEndText,
                        onValueChange = { sessionEndText = it },
                        label = { Text("End UTC") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                configError?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = BearishCrimson)
                }

                Button(
                    onClick = {
                        val lot = fixedLotText.toDoubleOrNull()?.coerceIn(0.01, 100.0)
                        val riskPct = riskPctText.toDoubleOrNull()?.coerceIn(0.1, 25.0)
                        val slPts = slPointsText.toDoubleOrNull()?.coerceIn(10.0, 50_000.0)
                        val tpPts = tpPointsText.toDoubleOrNull()?.coerceIn(10.0, 100_000.0)
                        val maxOpen = maxOpenText.toIntOrNull()?.coerceIn(1, 50)
                        val dailyLoss = maxDailyLossText.toDoubleOrNull()?.coerceIn(10.0, 500_000.0)
                        val dailyTrades = maxDailyTradesText.toIntOrNull()?.coerceIn(1, 500)
                        val maxSpread = maxSpreadText.toDoubleOrNull()?.coerceIn(1.0, 5000.0)
                        val startHr = sessionStartText.toIntOrNull()?.coerceIn(0, 23)
                        val endHr = sessionEndText.toIntOrNull()?.coerceIn(0, 23)
                        if (lot == null || riskPct == null || slPts == null || tpPts == null ||
                            maxOpen == null || dailyLoss == null || dailyTrades == null ||
                            maxSpread == null || startHr == null || endHr == null
                        ) {
                            configError = "Please enter valid numeric values for all fields."
                            return@Button
                        }
                        configError = null
                        onSaveAutoTradingConfig(
                            cfg.copy(
                                executionMode = executionMode,
                                accountMode = AccountMode.DEMO,
                                selectedStrategyName = selectedStrategy,
                                positionSizingMode = sizingMode,
                                fixedLotSize = lot,
                                riskPercentPerTrade = riskPct,
                                defaultStopLossPoints = slPts,
                                defaultTakeProfitPoints = tpPts,
                                maxOpenPositions = maxOpen,
                                maxDailyLossUsd = dailyLoss,
                                maxDailyTrades = dailyTrades,
                                maxSpreadPoints = maxSpread,
                                sessionStartHourUtc = startHr,
                                sessionEndHourUtc = endHr
                            )
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("auto_save_config_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Auto-Trade Rules", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 5. Expandable Recent Bot Activity Feed
        item(key = "auto_activity_expandable") {
            ExpandableSectionCard(
                title = "Recent Bot Activity",
                subtitle = state.botActivityFeed.firstOrNull()?.message ?: "No bot events yet",
                icon = Icons.Filled.History,
                iconTint = GoldAmber,
                expanded = showActivityDrawer,
                onToggle = { showActivityDrawer = !showActivityDrawer },
                badgeText = if (state.botActivityFeed.isNotEmpty()) "${state.botActivityFeed.size}" else null,
                badgeColor = DiagnosticCyan,
                headerTestTag = "auto_activity_expand_toggle"
            ) {
                if (state.botActivityFeed.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Filled.AutoAwesome,
                        title = "Quiet so far",
                        description = "Start watching a chart to see live signal checks and bot actions here.",
                        accentColor = DiagnosticCyan
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.botActivityFeed.take(15).forEach { ev ->
                            BotActivityRow(event = ev, timeFmt = timeFmt)
                        }
                    }
                }
            }
        }
    }

    if (showNewsFilterDialog) {
        NewsFilterScheduleDialog(
            state = state.newsFilterState,
            onToggleEnabled = onToggleNewsFilter,
            onSelectBufferMinutes = onChangeNewsFilterBufferMinutes,
            onDismiss = { showNewsFilterDialog = false }
        )
    }
}

@Composable
private fun BotActivityRow(
    event: BotActivityEvent,
    timeFmt: DateTimeFormatter
) {
    val badgeColor = when (event.severity.uppercase(Locale.US)) {
        "SUCCESS" -> BullishEmerald
        "ERROR" -> BearishCrimson
        "WARN" -> GoldAmber
        else -> DiagnosticCyan
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = event.stage,
                        containerColor = badgeColor.copy(alpha = 0.14f),
                        contentColor = badgeColor
                    )
                    Text(
                        text = event.symbol,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = timeFmt.format(Instant.ofEpochMilli(event.timestampEpochMs)),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = event.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun BotStatusMiniBar(
    label: String,
    count: Int,
    total: Int,
    barColor: Color,
    trackColor: Color,
    primaryText: Color,
    secondaryText: Color
) {
    val fraction = (count.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = secondaryText
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = primaryText
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(trackColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceAtLeast(if (count > 0) 0.08f else 0f))
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}

@Composable
internal fun NewsFilterScheduleDialog(
    state: com.sidecandle.app.broker.NewsFilterState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectBufferMinutes: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = SideCandleTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "News Filter Schedule",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Switch(
                    checked = state.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = if (palette.isDark) OnBullishEmerald else Color.White,
                        checkedTrackColor = BullishEmerald,
                        uncheckedThumbColor = if (palette.isDark) Color(0xFFC2C6D6) else Color.White,
                        uncheckedTrackColor = if (palette.isDark) Color(0xFF32353C) else palette.hairline
                    ),
                    modifier = Modifier.testTag("news_filter_dialog_switch")
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Auto-pauses new bot entries around recurring US CPI, NFP, and FOMC releases.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(5, 15, 30, 60).forEach { mins ->
                        val selected = state.bufferMinutes == mins
                        Surface(
                            onClick = { onSelectBufferMinutes(mins) },
                            shape = CircleShape,
                            color = if (selected) palette.royalBlue else palette.inputSurface,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "±${mins}m",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) {
                                        if (palette.isDark) Color(0xFF002E6A) else Color.White
                                    } else {
                                        palette.textSecondary
                                    }
                                )
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.upcomingEvents.take(5).forEach { ev ->
                        val isActive = state.activeEvent?.id == ev.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isActive) palette.amberSoft else palette.inputSurface)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ev.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = NewsFilterEngine.formatUtcEventTime(ev.eventTimeUtcMs),
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = palette.textSecondary
                                )
                            }
                            SoftPillBadge(
                                text = if (isActive) "ACTIVE" else ev.shortCode,
                                contentColor = if (isActive) palette.amber else palette.coral,
                                containerColor = if (isActive) palette.cardSurface else palette.coralSoft
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = palette.royalBlue, fontWeight = FontWeight.Bold)
            }
        }
    )
}
