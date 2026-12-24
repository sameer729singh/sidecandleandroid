package com.sidecandle.app.ui.autobotrun

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.autobotrun.AutoBotFilterTab
import com.sidecandle.app.autobotrun.AutoBotPauseDuration
import com.sidecandle.app.autobotrun.AutoBotRunItem
import com.sidecandle.app.autobotrun.AutoBotRunMapper
import com.sidecandle.app.autobotrun.AutoBotRunStatus
import com.sidecandle.app.autobotrun.AutoBotSource
import com.sidecandle.app.autobotrun.formatCountdownMmSs
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.RadarPulseDot
import com.sidecandle.app.ui.components.rememberCountUpInt
import com.sidecandle.app.ui.components.tabular
import com.sidecandle.app.ui.components.tactilePressScale
import androidx.compose.runtime.ReadOnlyComposable
import com.example.ui.theme.SideCandleTheme
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ObsidianBg: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.background
private val ObsidianCard: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.cardSurface
private val ObsidianElevated: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.inputSurface
private val ObsidianBorder: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.hairline

private sealed interface PauseSheetTarget {
    data class SingleBot(val item: AutoBotRunItem) : PauseSheetTarget
    data object AllRunning : PauseSheetTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoBotRunScreen(
    state: SideCandleUiState,
    onTurnBotOn: (AutoBotRunItem) -> Unit,
    onTurnBotOff: (AutoBotRunItem) -> Unit,
    onPauseBot: (AutoBotRunItem, AutoBotPauseDuration) -> Unit,
    onPauseAllRunning: (List<AutoBotRunItem>, AutoBotPauseDuration) -> Unit,
    onResumeBotNow: (AutoBotRunItem) -> Unit,
    onTurnAllOff: (List<AutoBotRunItem>) -> Unit,
    onOpenPositions: () -> Unit,
    onOpenHedgeBot: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val items = remember(
        state.customStrategies,
        state.strategies,
        state.emaTrendlineState,
        state.hedgeBotState,
        state.botPauseTimers,
        state.paperTrades,
        state.closedBrokerPositions,
        nowEpochMs / 1000L
    ) {
        AutoBotRunMapper.buildUnifiedList(
            customStrategies = state.customStrategies,
            builtInStrategies = state.strategies,
            emaTrendlineState = state.emaTrendlineState,
            pauseTimers = state.botPauseTimers,
            paperTrades = state.paperTrades,
            closedBrokerPositions = state.closedBrokerPositions,
            nowEpochMs = nowEpochMs,
            hedgeBotState = state.hedgeBotState
        )
    }

    val runningBots = remember(items) { items.filter { it.status == AutoBotRunStatus.RUNNING } }
    val pausedBots = remember(items) { items.filter { it.status == AutoBotRunStatus.PAUSED } }
    val offBots = remember(items) { items.filter { it.status == AutoBotRunStatus.OFF } }

    // Tick every 1 second strictly while at least one bot has a live countdown timer
    val hasActiveCountdown = pausedBots.any { (it.pauseUntilUtcMs ?: 0L) > nowEpochMs }
    LaunchedEffect(hasActiveCountdown) {
        if (!hasActiveCountdown) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            nowEpochMs = System.currentTimeMillis()
        }
    }

    var selectedTab by rememberSaveable { mutableStateOf(AutoBotFilterTab.ALL) }
    var runningExpanded by rememberSaveable { mutableStateOf(true) }
    var pausedExpanded by rememberSaveable { mutableStateOf(true) }
    var offExpanded by rememberSaveable { mutableStateOf(true) }
    var pauseSheetTarget by remember { mutableStateOf<PauseSheetTarget?>(null) }
    var showTurnAllOffConfirm by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("autobot_run_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 3-Column Status Summary Strip
                item(key = "summary_strip") {
                    AutoBotSummaryStrip(
                        runningCount = runningBots.size,
                        pausedCount = pausedBots.size,
                        offCount = offBots.size
                    )
                }

                // 2. Quick Filter Tabs with sliding pill
                item(key = "filter_tabs") {
                    AutoBotFilterSegmentedRow(
                        selected = selectedTab,
                        onSelect = { tab ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedTab = tab
                        }
                    )
                }

                // 3. Grouped Sections (All view) or Filtered List
                when (selectedTab) {
                    AutoBotFilterTab.ALL -> {
                        if (items.isEmpty()) {
                            item(key = "empty_all") {
                                AutoBotEmptyCard("No bots found yet. Create or enable a strategy in Auto & Bots.")
                            }
                        } else {
                            // Running Bots
                            item(key = "hdr_running") {
                                SectionGroupHeader(
                                    title = "Running Bots",
                                    count = runningBots.size,
                                    accentColor = BullishEmerald,
                                    expanded = runningExpanded,
                                    onToggle = { runningExpanded = !runningExpanded }
                                )
                            }
                            if (runningExpanded) {
                                if (runningBots.isEmpty()) {
                                    item(key = "empty_running_grp") {
                                        AutoBotEmptyCard("No bots are running right now.")
                                    }
                                } else {
                                    items(runningBots, key = { "all_r_${it.botKey}" }) { item ->
                                        AutoBotRunCard(
                                            item = item,
                                            nowEpochMs = nowEpochMs,
                                            onToggle = { turnOn -> if (turnOn) onTurnBotOn(item) else onTurnBotOff(item) },
                                            onPauseClick = { pauseSheetTarget = PauseSheetTarget.SingleBot(item) },
                                            onResumeNowClick = { onResumeBotNow(item) },
                                            onOpenBot = if (item.source == AutoBotSource.HEDGE_BOT) onOpenHedgeBot else null,
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(220, easing = MotionTokens.EaseOutCurve),
                                                fadeOutSpec = tween(180, easing = MotionTokens.EaseOutCurve)
                                            )
                                        )
                                    }
                                }
                            }

                            // Paused Bots
                            item(key = "hdr_paused") {
                                SectionGroupHeader(
                                    title = "Paused Bots",
                                    count = pausedBots.size,
                                    accentColor = GoldAmber,
                                    expanded = pausedExpanded,
                                    onToggle = { pausedExpanded = !pausedExpanded }
                                )
                            }
                            if (pausedExpanded) {
                                if (pausedBots.isEmpty()) {
                                    item(key = "empty_paused_grp") {
                                        AutoBotEmptyCard("No paused bots right now.")
                                    }
                                } else {
                                    items(pausedBots, key = { "all_p_${it.botKey}" }) { item ->
                                        AutoBotRunCard(
                                            item = item,
                                            nowEpochMs = nowEpochMs,
                                            onToggle = { turnOn -> if (turnOn) onTurnBotOn(item) else onTurnBotOff(item) },
                                            onPauseClick = { pauseSheetTarget = PauseSheetTarget.SingleBot(item) },
                                            onResumeNowClick = { onResumeBotNow(item) },
                                            onOpenBot = if (item.source == AutoBotSource.HEDGE_BOT) onOpenHedgeBot else null,
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(220, easing = MotionTokens.EaseOutCurve),
                                                fadeOutSpec = tween(180, easing = MotionTokens.EaseOutCurve)
                                            )
                                        )
                                    }
                                }
                            }

                            // Not Running (OFF)
                            item(key = "hdr_off") {
                                SectionGroupHeader(
                                    title = "Not Running (OFF)",
                                    count = offBots.size,
                                    accentColor = BearishCrimson.copy(alpha = 0.85f),
                                    expanded = offExpanded,
                                    onToggle = { offExpanded = !offExpanded }
                                )
                            }
                            if (offExpanded) {
                                if (offBots.isEmpty()) {
                                    item(key = "empty_off_grp") {
                                        AutoBotEmptyCard("All bots are currently active or paused.")
                                    }
                                } else {
                                    items(offBots, key = { "all_o_${it.botKey}" }) { item ->
                                        AutoBotRunCard(
                                            item = item,
                                            nowEpochMs = nowEpochMs,
                                            onToggle = { turnOn -> if (turnOn) onTurnBotOn(item) else onTurnBotOff(item) },
                                            onPauseClick = { pauseSheetTarget = PauseSheetTarget.SingleBot(item) },
                                            onResumeNowClick = { onResumeBotNow(item) },
                                            onOpenBot = if (item.source == AutoBotSource.HEDGE_BOT) onOpenHedgeBot else null,
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(220, easing = MotionTokens.EaseOutCurve),
                                                fadeOutSpec = tween(180, easing = MotionTokens.EaseOutCurve)
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AutoBotFilterTab.RUNNING -> {
                        if (runningBots.isEmpty()) {
                            item(key = "empty_tab_running") {
                                AutoBotEmptyCard("No running bots right now. Toggle a bot ON to start trading.")
                            }
                        } else {
                            items(runningBots, key = { "tab_r_${it.botKey}" }) { item ->
                                AutoBotRunCard(
                                    item = item,
                                    nowEpochMs = nowEpochMs,
                                    onToggle = { turnOn -> if (turnOn) onTurnBotOn(item) else onTurnBotOff(item) },
                                    onPauseClick = { pauseSheetTarget = PauseSheetTarget.SingleBot(item) },
                                    onResumeNowClick = { onResumeBotNow(item) },
                                    onOpenBot = if (item.source == AutoBotSource.HEDGE_BOT) onOpenHedgeBot else null,
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }

                    AutoBotFilterTab.PAUSED -> {
                        if (pausedBots.isEmpty()) {
                            item(key = "empty_tab_paused") {
                                AutoBotEmptyCard("No paused bots right now.")
                            }
                        } else {
                            items(pausedBots, key = { "tab_p_${it.botKey}" }) { item ->
                                AutoBotRunCard(
                                    item = item,
                                    nowEpochMs = nowEpochMs,
                                    onToggle = { turnOn -> if (turnOn) onTurnBotOn(item) else onTurnBotOff(item) },
                                    onPauseClick = { pauseSheetTarget = PauseSheetTarget.SingleBot(item) },
                                    onResumeNowClick = { onResumeBotNow(item) },
                                    onOpenBot = if (item.source == AutoBotSource.HEDGE_BOT) onOpenHedgeBot else null,
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }

                    AutoBotFilterTab.OFF -> {
                        if (offBots.isEmpty()) {
                            item(key = "empty_tab_off") {
                                AutoBotEmptyCard("No stopped bots — every bot is running or paused.")
                            }
                        } else {
                            items(offBots, key = { "tab_o_${it.botKey}" }) { item ->
                                AutoBotRunCard(
                                    item = item,
                                    nowEpochMs = nowEpochMs,
                                    onToggle = { turnOn -> if (turnOn) onTurnBotOn(item) else onTurnBotOff(item) },
                                    onPauseClick = { pauseSheetTarget = PauseSheetTarget.SingleBot(item) },
                                    onResumeNowClick = { onResumeBotNow(item) },
                                    onOpenBot = if (item.source == AutoBotSource.HEDGE_BOT) onOpenHedgeBot else null,
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }

            // 4. Sticky Bottom Action Bar
            StickyGlobalActionBar(
                hasRunningBots = runningBots.isNotEmpty(),
                hasAnyActiveBots = runningBots.isNotEmpty() || pausedBots.isNotEmpty(),
                onPauseAllClick = { pauseSheetTarget = PauseSheetTarget.AllRunning },
                onTurnAllOffClick = { showTurnAllOffConfirm = true },
                onOpenPositions = onOpenPositions
            )
        }
    }

    // Pause Duration Bottom Sheet (reused for Single Bot and Pause All)
    pauseSheetTarget?.let { target ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val title = when (target) {
            is PauseSheetTarget.SingleBot -> "Pause ${target.item.name}"
            PauseSheetTarget.AllRunning -> "Pause All Running Bots (${runningBots.size})"
        }
        ModalBottomSheet(
            onDismissRequest = { pauseSheetTarget = null },
            sheetState = sheetState,
            containerColor = ObsidianCard,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Stops new entries temporarily and auto-resumes when the countdown reaches 00:00. Open trades keep their SL/TP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                AutoBotPauseDuration.entries.forEach { duration ->
                    val interaction = remember(duration) { MutableInteractionSource() }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .tactilePressScale(interaction, targetScale = 0.96f, enableHaptic = true)
                            .clickable(
                                interactionSource = interaction,
                                indication = null
                            ) {
                                pauseSheetTarget = null
                                when (target) {
                                    is PauseSheetTarget.SingleBot -> onPauseBot(target.item, duration)
                                    PauseSheetTarget.AllRunning -> onPauseAllRunning(items, duration)
                                }
                            }
                            .testTag("autobot_pause_duration_${duration.shortLabel}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = GoldAmberContainer,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Timer,
                                        contentDescription = null,
                                        tint = GoldAmber,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = duration.buttonLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = duration.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = duration.shortLabel.uppercase(Locale.US),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = GoldAmber
                            )
                        }
                    }
                }
                TextButton(
                    onClick = { pauseSheetTarget = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("autobot_pause_cancel_button")
                ) {
                    Text(
                        text = "Cancel",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    // Turn All Off Confirmation Dialog
    if (showTurnAllOffConfirm) {
        AlertDialog(
            onDismissRequest = { showTurnAllOffConfirm = false },
            containerColor = ObsidianCard,
            icon = {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    tint = BearishCrimson,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "Turn All Bots Off?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = "Stop all running bots? Existing open trades will stay active with their current SL/TP.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTurnAllOffConfirm = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTurnAllOff(items)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BearishCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("autobot_turn_all_off_confirm")
                ) {
                    Text("Turn All Off", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTurnAllOffConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AutoBotSummaryStrip(
    runningCount: Int,
    pausedCount: Int,
    offCount: Int
) {
    val animRunning = rememberCountUpInt(runningCount)
    val animPaused = rememberCountUpInt(pausedCount)
    val animOff = rememberCountUpInt(offCount)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SummaryStatCell(
                label = "Running",
                value = animRunning,
                accent = BullishEmerald,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(ObsidianBorder)
            )
            SummaryStatCell(
                label = "Paused",
                value = animPaused,
                accent = GoldAmber,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(ObsidianBorder)
            )
            SummaryStatCell(
                label = "Not Running",
                value = animOff,
                accent = Color(0xFF94A3B8),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SummaryStatCell(
    label: String,
    value: Int,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
    ) {
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (fadeIn(tween(180)) togetherWith fadeOut(tween(120)))
            },
            label = "summary_count_$label"
        ) { num ->
            Text(
                text = num.toString(),
                style = MaterialTheme.typography.headlineSmall.tabular(),
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun AutoBotFilterSegmentedRow(
    selected: AutoBotFilterTab,
    onSelect: (AutoBotFilterTab) -> Unit
) {
    val entries = AutoBotFilterTab.entries
    val selectedIdx = entries.indexOf(selected).coerceAtLeast(0)
    val density = LocalDensity.current

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(4.dp)
        ) {
            val segWidth = maxWidth / entries.size
            val targetTxPx = with(density) { (segWidth * selectedIdx).toPx() }
            val tx = animateFloatAsState(
                targetValue = targetTxPx,
                animationSpec = MotionTokens.interactiveFloatSpring(),
                label = "autobot_filter_pill_tx"
            )
            Box(
                modifier = Modifier
                    .width(segWidth)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = tx.value }
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianElevated)
            )
            Row(modifier = Modifier.fillMaxSize()) {
                entries.forEach { tab ->
                    val isActive = tab == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(160),
                        label = "tab_txt_${tab.name}"
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(tab) }
                            .testTag("autobot_filter_${tab.name.lowercase(Locale.US)}")
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionGroupHeader(
    title: String,
    count: Int,
    accentColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                shape = CircleShape,
                color = ObsidianElevated,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = if (expanded) "Collapse $title" else "Expand $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun AutoBotRunCard(
    item: AutoBotRunItem,
    nowEpochMs: Long,
    onToggle: (Boolean) -> Unit,
    onPauseClick: () -> Unit,
    onResumeNowClick: () -> Unit,
    onOpenBot: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val remainingMs = (item.pauseUntilUtcMs ?: 0L) - nowEpochMs
    val hasCountdown = item.status == AutoBotRunStatus.PAUSED && (item.pauseUntilUtcMs ?: 0L) > nowEpochMs
    val countdownText = formatCountdownMmSs(remainingMs)

    val borderColor by animateColorAsState(
        targetValue = when (item.status) {
            AutoBotRunStatus.RUNNING -> BullishEmerald.copy(alpha = 0.35f)
            AutoBotRunStatus.PAUSED -> GoldAmber.copy(alpha = 0.40f)
            AutoBotRunStatus.OFF -> ObsidianBorder
        },
        animationSpec = tween(220),
        label = "bot_card_border"
    )

    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }
    val lastText = item.lastActivityEpochMs?.takeIf { it > 0L }?.let {
        "Last trade: ${timeFmt.format(Instant.ofEpochMilli(it))}"
    } ?: "No trades yet"
    val pnlPrefix = if (item.todayPnlUsd >= 0.0) "+" else ""
    val pnlFormatted = "$pnlPrefix$${String.format(Locale.US, "%.2f", item.todayPnlUsd)}"
    val pnlColor = when {
        item.todayPnlUsd > 0.005 -> BullishEmerald
        item.todayPnlUsd < -0.005 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .then(if (onOpenBot != null) Modifier.clickable { onOpenBot() } else Modifier)
            .testTag("autobot_card_${item.botKey}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Status Badge + Source chip | ON/OFF Switch
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BotStatusBadge(
                            status = item.status,
                            countdownText = if (hasCountdown) countdownText else null
                        )
                        Surface(
                            shape = CircleShape,
                            color = ObsidianElevated,
                            border = BorderStroke(1.dp, ObsidianBorder)
                        ) {
                            Text(
                                text = item.source.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Switch(
                    checked = item.status != AutoBotRunStatus.OFF,
                    onCheckedChange = { checked ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggle(checked)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = if (item.status == AutoBotRunStatus.PAUSED) GoldAmber else BullishEmerald,
                        uncheckedThumbColor = Color(0xFF94A3B8),
                        uncheckedTrackColor = ObsidianElevated
                    ),
                    modifier = Modifier.testTag("autobot_switch_${item.botKey}")
                )
            }

            // Metadata + Last trade / Today's P&L
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val sizingText = item.sizingLabel ?: "Max ${String.format(Locale.US, "%.2f", item.maxLotSize)} lot"
                Text(
                    text = "${item.symbol} · ${item.timeframe} · $sizingText",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "$lastText · Today:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = pnlFormatted,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = pnlColor
                    )
                }
            }

            // Single Clean Action Row (>= 48dp touch targets)
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(tween(180)) + expandVertically(),
                exit = fadeOut(tween(140)) + shrinkVertically()
            ) {
                when (item.status) {
                    AutoBotRunStatus.RUNNING -> {
                        val pauseInteraction = remember { MutableInteractionSource() }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = GoldAmberContainer,
                            border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.48f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .tactilePressScale(pauseInteraction, targetScale = 0.96f, enableHaptic = true)
                                .clickable(
                                    interactionSource = pauseInteraction,
                                    indication = null,
                                    onClick = onPauseClick
                                )
                                .testTag("autobot_pause_${item.botKey}")
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Pause,
                                    contentDescription = null,
                                    tint = GoldAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Pause (1 min / 1 hr)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GoldAmber
                                )
                            }
                        }
                    }

                    AutoBotRunStatus.PAUSED -> {
                        val resumeInteraction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AccessTime,
                                        contentDescription = null,
                                        tint = GoldAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (hasCountdown) "Resumes in $countdownText" else "Paused manually",
                                        style = MaterialTheme.typography.labelMedium.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = GoldAmber,
                                        maxLines = 1
                                    )
                                }
                            }
                            Button(
                                onClick = onResumeNowClick,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BullishEmerald,
                                    contentColor = OnBullishEmerald
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .tactilePressScale(resumeInteraction, targetScale = 0.96f, enableHaptic = true)
                                    .testTag("autobot_resume_${item.botKey}")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Resume Now", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    AutoBotRunStatus.OFF -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianElevated.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Stopped — toggle ON to resume taking new entries",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BotStatusBadge(
    status: AutoBotRunStatus,
    countdownText: String?
) {
    when (status) {
        AutoBotRunStatus.RUNNING -> {
            Surface(
                shape = CircleShape,
                color = BullishEmeraldContainer,
                border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.45f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    RadarPulseDot(color = BullishEmerald, dotSize = 6.dp, active = true)
                    Text(
                        text = "RUNNING",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = BullishEmerald
                    )
                }
            }
        }

        AutoBotRunStatus.PAUSED -> {
            Surface(
                shape = CircleShape,
                color = GoldAmberContainer,
                border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.50f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Pause,
                        contentDescription = null,
                        tint = GoldAmber,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (countdownText != null) "PAUSED · $countdownText" else "PAUSED",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = GoldAmber
                    )
                }
            }
        }

        AutoBotRunStatus.OFF -> {
            Surface(
                shape = CircleShape,
                color = ObsidianElevated,
                border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.35f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = BearishCrimson.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "OFF",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = BearishCrimson.copy(alpha = 0.9f)
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoBotEmptyCard(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StickyGlobalActionBar(
    hasRunningBots: Boolean,
    hasAnyActiveBots: Boolean,
    onPauseAllClick: () -> Unit,
    onTurnAllOffClick: () -> Unit,
    onOpenPositions: () -> Unit
) {
    Surface(
        color = ObsidianCard,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(color = ObsidianBorder, thickness = 1.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPauseAllClick,
                        enabled = hasRunningBots,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (hasRunningBots) GoldAmber.copy(alpha = 0.6f) else ObsidianBorder
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = GoldAmber,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("autobot_pause_all_button")
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pause All", fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = onTurnAllOffClick,
                        enabled = hasAnyActiveBots,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BearishCrimsonContainer,
                            contentColor = BearishCrimson,
                            disabledContainerColor = ObsidianElevated,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (hasAnyActiveBots) BearishCrimson.copy(alpha = 0.50f) else ObsidianBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("autobot_turn_all_off_button")
                    ) {
                        Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Turn All Off", fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Stops new entries only — open trades keep SL/TP. ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Positions",
                        style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.Underline),
                        fontWeight = FontWeight.SemiBold,
                        color = BullishEmerald,
                        modifier = Modifier
                            .clickable(onClick = onOpenPositions)
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                            .testTag("autobot_open_positions_link")
                    )
                }
            }
        }
    }
}
