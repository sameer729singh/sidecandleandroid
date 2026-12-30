package com.sidecandle.app.ui.hedgebot

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.hedgebot.HedgeActiveBasket
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotPreset
import com.sidecandle.app.hedgebot.HedgeBotStatus
import com.sidecandle.app.hedgebot.HedgeCloseState
import com.sidecandle.app.hedgebot.HedgeCycleCompletionSummary
import com.sidecandle.app.hedgebot.HedgeEditValidation
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private data class NumericDialogRequest(
    val title: String,
    val initialValue: String,
    val helper: String,
    val allowZero: Boolean = false,
    val onApply: (Double) -> Unit
)

private data class PendingConfigConfirmation(
    val oldConfig: HedgeBotConfig,
    val proposedConfig: HedgeBotConfig,
    val summary: String,
    val title: String,
    val message: String,
    val isRiskIncrease: Boolean,
    val requiresBiometricInLiveMode: Boolean
)

@Composable
fun HedgeBotScreen(
    state: SideCandleUiState,
    isLiveMode: Boolean,
    liveBid: Double?,
    liveAsk: Double?,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onPause: (durationMs: Long, label: String) -> Unit,
    onResumeNow: () -> Unit,
    onPreviewEdit: (proposed: HedgeBotConfig, bypassRiskConfirm: Boolean, bypassThresholdConfirm: Boolean) -> HedgeEditValidation,
    onCommitEdit: (oldConfig: HedgeBotConfig, newConfig: HedgeBotConfig, summary: String, advisoryNote: String?) -> Unit,
    onUndoLastEdit: () -> Unit,
    onConsumeSettingToast: () -> Unit,
    onSavePreset: (String) -> Unit,
    onLoadPreset: (HedgeBotPreset) -> Unit,
    onResetDefaults: () -> Unit,
    onPlaceManualLeg1: (symbol: String, direction: String, lotSize: Double, sl: Double?, tp: Double?) -> Unit,
    onAttachPosition: (BrokerPositionEntity) -> Unit,
    onEmergencyCloseBasket: (basketId: String) -> Unit,
    onRequestLiveBiometric: (title: String, message: String, onAuthorized: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val hbState = state.hedgeBotState
    val cfg = hbState.config
    val basket = hbState.activeBasket

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 1-second timer only while HedgeBot is paused
    val hasCountdown = hbState.status == HedgeBotStatus.PAUSED && (cfg.pauseUntilUtcMs ?: 0L) > nowEpochMs
    LaunchedEffect(hasCountdown) {
        if (!hasCountdown) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            nowEpochMs = System.currentTimeMillis()
        }
    }

    // 5s Undo Snackbar whenever a live setting changes
    LaunchedEffect(hbState.lastSettingToast) {
        val toast = hbState.lastSettingToast ?: return@LaunchedEffect
        val hasUndo = hbState.lastUndoConfig != null
        onConsumeSettingToast()
        val dismissJob = launch {
            delay(5_000L)
            snackbarHostState.currentSnackbarData?.dismiss()
        }
        val result = try {
            snackbarHostState.showSnackbar(
                message = toast,
                actionLabel = if (hasUndo) "Undo" else null,
                duration = SnackbarDuration.Indefinite
            )
        } finally {
            dismissJob.cancel()
        }
        if (result == SnackbarResult.ActionPerformed) {
            onUndoLastEdit()
        }
    }

    var showPausePicker by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var showEmergencyCloseDialog by remember { mutableStateOf(false) }
    var numericDialog by remember { mutableStateOf<NumericDialogRequest?>(null) }
    var pendingConfirm by remember { mutableStateOf<PendingConfigConfirmation?>(null) }

    fun proposeConfigChange(proposed: HedgeBotConfig, summary: String) {
        val old = hbState.config
        when (val result = onPreviewEdit(proposed, false, false)) {
            is HedgeEditValidation.Allowed -> {
                onCommitEdit(old, result.sanitizedConfig, result.changeSummary.ifBlank { summary }, result.advisoryNote)
            }
            is HedgeEditValidation.Blocked -> {
                scope.launch {
                    snackbarHostState.showSnackbar(result.reason, duration = SnackbarDuration.Short)
                }
            }
            is HedgeEditValidation.ConfirmThresholdCrossed -> {
                pendingConfirm = PendingConfigConfirmation(
                    oldConfig = old,
                    proposedConfig = result.sanitizedConfig,
                    summary = summary,
                    title = if (result.isTpCross) "TP Target Already Reached" else "Max Loss Already Reached",
                    message = result.message,
                    isRiskIncrease = false,
                    requiresBiometricInLiveMode = false
                )
            }
            is HedgeEditValidation.ConfirmRiskIncrease -> {
                pendingConfirm = PendingConfigConfirmation(
                    oldConfig = old,
                    proposedConfig = result.sanitizedConfig,
                    summary = summary,
                    title = "Confirm Risk Increase",
                    message = result.message,
                    isRiskIncrease = true,
                    requiresBiometricInLiveMode = result.requiresLiveBiometric
                )
            }
        }
    }

    val unattachedManualPositions = remember(state.openBrokerPositions, cfg.symbol) {
        state.openBrokerPositions.filter { pos ->
            pos.basketId.isNullOrBlank() &&
                (pos.origin.equals("MANUAL", ignoreCase = true) || pos.magicNumber == 0) &&
                InstrumentSymbolResolver.isSameInstrument(pos.symbol, cfg.symbol)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HbObsidianBg)
            .testTag("hedgebot_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hb_hero") {
                    HedgeBotHeroCard(
                        hbState = hbState,
                        isLiveMode = isLiveMode,
                        nowEpochMs = nowEpochMs,
                        onToggleEnabled = { enable ->
                            if (enable && isLiveMode) {
                                onRequestLiveBiometric(
                                    "Turn HedgeBot ON in LIVE Mode?",
                                    "HedgeBot will automatically place real-funds hedge legs after you open a manual trade on ${cfg.symbol}."
                                ) {
                                    onToggleEnabled(true)
                                }
                            } else {
                                onToggleEnabled(enable)
                            }
                        },
                        onOpenPausePicker = { showPausePicker = true },
                        onResumeNow = {
                            if (isLiveMode) {
                                onRequestLiveBiometric(
                                    "Resume HedgeBot in LIVE Mode?",
                                    "Resumes automatic real-funds hedge management on ${cfg.symbol}."
                                ) {
                                    onResumeNow()
                                }
                            } else {
                                onResumeNow()
                            }
                        },
                        onStopBot = { onToggleEnabled(false) }
                    )
                }

                item(key = "hb_diagram") {
                    HedgeBotDiagramCard(
                        config = cfg,
                        activeBasket = basket,
                        livePrice = liveBid
                    )
                }

                item(key = "hb_settings") {
                    HedgeBotSettingsCard(
                        hbState = hbState,
                        onProposeConfig = ::proposeConfigChange,
                        onOpenNumericDialog = { title, initial, helper, onApply ->
                            numericDialog = NumericDialogRequest(
                                title = title,
                                initialValue = initial,
                                helper = helper,
                                allowZero = title.contains("Unlimited", ignoreCase = true),
                                onApply = onApply
                            )
                        },
                        onResetDefaults = onResetDefaults,
                        onSavePreset = onSavePreset,
                        onLoadPreset = onLoadPreset
                    )
                }

                item(key = "hb_basket") {
                    ActiveBasketSummaryCard(
                        basket = basket,
                        maxLegsLabel = cfg.formatMaxLegsLabel(),
                        lotMultiplier = cfg.effectiveLotRatio,
                        tpTargetUsd = cfg.basketTpUsd,
                        maxLossUsd = cfg.basketMaxLossUsd,
                        closeState = hbState.closeState,
                        closeStatusMessage = hbState.closeStatusMessage,
                        closeAttempts = hbState.closeAttempts,
                        remainingOpenLegsToClose = hbState.remainingOpenLegsToClose,
                        lastCompletedCycle = hbState.lastCompletedCycle,
                        unattachedManualPositions = unattachedManualPositions,
                        onOpenManualSheet = { showManualSheet = true },
                        onAttachPosition = onAttachPosition
                    )
                }

                item(key = "hb_spacer") {
                    Spacer(Modifier.height(6.dp))
                }
            }

            // Sticky Bottom Action Bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = HbCardSurface,
                border = BorderStroke(1.dp, HbHairline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showManualSheet = true },
                        enabled = !hbState.closeState.isClosingOrVerifying,
                        colors = ButtonDefaults.buttonColors(containerColor = HbEmerald, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .heightIn(min = 50.dp)
                            .testTag("hedgebot_manual_entry_button")
                    ) {
                        Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manual Trade Entry", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = { showEmergencyCloseDialog = true },
                        enabled = basket != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HbCoral,
                            contentColor = Color.White,
                            disabledContainerColor = HbElevated,
                            disabledContentColor = HbSlateMuted
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(0.9f)
                            .heightIn(min = 50.dp)
                            .testTag("hedgebot_emergency_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Close Basket", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Undo Snackbar floating above sticky bottom bar
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 82.dp, start = 12.dp, end = 12.dp)
        )
    }

    if (showPausePicker) {
        AlertDialog(
            onDismissRequest = { showPausePicker = false },
            containerColor = HbCardSurface,
            title = { Text("Pause HedgeBot", color = HbInkPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Pausing stops new hedge legs from opening. Existing positions stay untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HbSlateMuted
                    )
                    Button(
                        onClick = {
                            showPausePicker = false
                            onPause(60_000L, "1 min")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = HbElevated, contentColor = HbAmber),
                        border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("Pause 1 min", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            showPausePicker = false
                            onPause(3_600_000L, "1 hour")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = HbElevated, contentColor = HbAmber),
                        border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("Pause 1 hour", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPausePicker = false }) {
                    Text("Cancel", color = HbSlateMuted)
                }
            }
        )
    }

    if (showManualSheet) {
        ManualLeg1Sheet(
            symbol = cfg.symbol,
            liveBid = liveBid,
            liveAsk = liveAsk,
            onDismiss = { showManualSheet = false },
            onExecute = { dir, lot, sl, tp ->
                showManualSheet = false
                onPlaceManualLeg1(cfg.symbol, dir, lot, sl, tp)
            }
        )
    }

    if (showEmergencyCloseDialog && basket != null) {
        HedgeWarningConfirmDialog(
            title = "Close Entire Basket?",
            message = "This will immediately close all ${basket.totalLegs} leg(s) in ${basket.basketId} (${basket.symbol}) · Net ${HedgeBotEngine.formatSignedUsd(basket.netBasketPnlUsd)}. ${if (cfg.closeByOffsetting && basket.isHedged) "Opposing pairs will be settled with Close By first." else ""}",
            confirmLabel = "Close All Legs",
            isDestructive = true,
            onConfirm = {
                showEmergencyCloseDialog = false
                onEmergencyCloseBasket(basket.basketId)
            },
            onDismiss = { showEmergencyCloseDialog = false }
        )
    }

    numericDialog?.let { req ->
        HedgeNumericEditDialog(
            title = req.title,
            initialValue = req.initialValue,
            helperText = req.helper,
            allowZero = req.allowZero,
            onDismiss = { numericDialog = null },
            onConfirm = { value ->
                numericDialog = null
                req.onApply(value)
            }
        )
    }

    pendingConfirm?.let { conf ->
        HedgeWarningConfirmDialog(
            title = conf.title,
            message = conf.message,
            confirmLabel = if (conf.requiresBiometricInLiveMode && isLiveMode) "Verify & Apply" else "Confirm & Apply",
            isDestructive = conf.isRiskIncrease,
            onConfirm = {
                pendingConfirm = null
                if (conf.requiresBiometricInLiveMode && isLiveMode) {
                    onRequestLiveBiometric(conf.title, conf.message) {
                        onCommitEdit(conf.oldConfig, conf.proposedConfig, conf.summary, null)
                    }
                } else {
                    onCommitEdit(conf.oldConfig, conf.proposedConfig, conf.summary, null)
                }
            },
            onDismiss = { pendingConfirm = null }
        )
    }
}

@Composable
private fun ActiveBasketSummaryCard(
    basket: HedgeActiveBasket?,
    maxLegsLabel: String,
    lotMultiplier: Double,
    tpTargetUsd: Double,
    maxLossUsd: Double,
    closeState: HedgeCloseState,
    closeStatusMessage: String?,
    closeAttempts: Int,
    remainingOpenLegsToClose: Int,
    lastCompletedCycle: HedgeCycleCompletionSummary?,
    unattachedManualPositions: List<BrokerPositionEntity>,
    onOpenManualSheet: () -> Unit,
    onAttachPosition: (BrokerPositionEntity) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hedgebot_basket_card"),
        shape = RoundedCornerShape(18.dp),
        color = HbCardSurface,
        border = BorderStroke(
            1.dp,
            when {
                closeState.isClosingOrVerifying -> HbAmber.copy(alpha = 0.65f)
                closeState == HedgeCloseState.COMPLETED && basket == null -> HbEmerald.copy(alpha = 0.5f)
                else -> HbHairline
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (basket == null) {
                if (closeState == HedgeCloseState.COMPLETED && lastCompletedCycle != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HbEmerald.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, HbEmerald.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth().testTag("hb_completed_cycle_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Status: COMPLETED · ${lastCompletedCycle.basketId}",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = HbEmerald
                            )
                            Text(
                                text = "All Hedging Trades: CLOSED (${lastCompletedCycle.closedLegsCount} leg(s))",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkPrimary
                            )
                            Text(
                                text = "Final Realized Profit: ${HedgeBotEngine.formatSignedUsd(lastCompletedCycle.finalRealizedPnlUsd)} (Target $${String.format(Locale.US, "%.2f", lastCompletedCycle.targetProfitUsd)})",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = if (lastCompletedCycle.finalRealizedPnlUsd >= 0.0) HbEmerald else HbCoral
                            )
                        }
                    }
                }

                Text(
                    text = "Active Basket (0 / $maxLegsLabel Legs · ${String.format(Locale.US, "%.2f", lotMultiplier)}x)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = HbInkPrimary
                )
                Text(
                    text = "No hedged basket active. Target Profit: $${String.format(Locale.US, "%.2f", tpTargetUsd)}. Place a manual trade on ${if (unattachedManualPositions.isNotEmpty()) "your chart or attach one below" else "your chart or tap Manual Trade Entry"} to start HedgeBot protection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = HbSlateMuted
                )

                if (unattachedManualPositions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Attach Open Trade",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = HbAmber
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            unattachedManualPositions.forEach { pos ->
                                Surface(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clickable { onAttachPosition(pos) }
                                        .testTag("hb_attach_pos_${pos.id}"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = HbElevated,
                                    border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.45f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Link, contentDescription = "Attach", tint = HbAmber, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = "${pos.direction} ${pos.symbol} ${String.format(Locale.US, "%.2f", pos.lotSize)} (#${pos.brokerOrderId.takeLast(5)})",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onOpenManualSheet,
                    border = BorderStroke(1.dp, HbEmerald.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("Open Manual Trade (Leg 1)", color = HbEmerald, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val pnlColor = if (basket.netBasketPnlUsd >= 0.0) HbEmerald else HbCoral
                val closeBadgeColor = when (closeState) {
                    HedgeCloseState.NORMAL -> HbEmerald
                    HedgeCloseState.PROFIT_TARGET_REACHED,
                    HedgeCloseState.CLOSING_ALL,
                    HedgeCloseState.VERIFYING -> HbAmber
                    HedgeCloseState.COMPLETED -> HbEmerald
                }

                if (closeState.isClosingOrVerifying) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HbAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth().testTag("hb_closing_status_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Status: ${closeState.badgeLabel} (Attempt #$closeAttempts · $remainingOpenLegsToClose open)",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = HbAmber
                            )
                            closeStatusMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HbInkPrimary
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Cycle ${basket.basketId} (Leg ${basket.currentLegNumber} / $maxLegsLabel · ${basket.manualCount}M + ${basket.botCount}B)",
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = HbInkPrimary
                        )
                        Text(
                            text = "Status: ${closeState.badgeLabel} · Net Exp ${String.format(Locale.US, "%.2f", basket.netExposureLots)} lot · Spread ${basket.spreadPoints.toInt()} pts",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = if (closeState.isClosingOrVerifying) closeBadgeColor else if (basket.spreadSafe) HbSlateMuted else HbAmber
                        )
                    }
                    Text(
                        text = HedgeBotEngine.formatSignedUsd(basket.netBasketPnlUsd),
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = pnlColor
                    )
                }

                // Multi-leg Basket Metrics Summary (Live Target, Remaining, Fees, Realized)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HbElevated,
                    border = BorderStroke(1.dp, HbHairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Target Profit: $${String.format(Locale.US, "%.2f", tpTargetUsd)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Remaining: $${String.format(Locale.US, "%.2f", basket.remainingProfitToTargetUsd)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = if (basket.remainingProfitToTargetUsd <= 0.0) HbEmerald else HbAmber,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Floating P/L: ${HedgeBotEngine.formatSignedUsd(basket.floatingPnlUsd)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = if (basket.floatingPnlUsd >= 0.0) HbEmerald else HbCoral
                            )
                            Text(
                                text = "Swap/Comm: ${HedgeBotEngine.formatSignedUsd(basket.totalSwapUsd + basket.totalCommissionUsd)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkSecondary
                            )
                        }
                        if (basket.closedLegsCount > 0) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "Prior Realized (${basket.closedLegsCount} closed)",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = HbInkSecondary
                                )
                                Text(
                                    text = HedgeBotEngine.formatSignedUsd(basket.closedLegsRealizedPnlUsd),
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = if (basket.closedLegsRealizedPnlUsd >= 0.0) HbEmerald else HbCoral
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Original Lot: ${String.format(Locale.US, "%.2f", basket.originalLotSize)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkSecondary
                            )
                            Text(
                                text = "Multiplier: ${String.format(Locale.US, "%.2f", lotMultiplier)}x",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Total Open Lot: ${String.format(Locale.US, "%.2f", basket.totalOpenLots)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkSecondary
                            )
                            Text(
                                text = "Active Hedging Legs: ${basket.totalLegs}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkSecondary
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Current Leg: #${basket.currentLegNumber} / $maxLegsLabel",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkSecondary
                            )
                            Text(
                                text = if (closeState.isClosingOrVerifying) {
                                    "Next: BLOCKED (Closing)"
                                } else if (basket.nextLotSize > 0.0 && basket.nextDirection != null) {
                                    "Next: ${basket.nextDirection} ${String.format(Locale.US, "%.2f", basket.nextLotSize)}"
                                } else {
                                    "Next: Capped"
                                },
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = if (closeState.isClosingOrVerifying) HbCoral else HbAmber,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Dual TP / Max Loss progress bars
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Loss Buffer (-$${String.format(Locale.US, "%.2f", maxLossUsd)})", style = MaterialTheme.typography.labelSmall.tabular(), color = HbCoral)
                        Text("Target Profit (+$${String.format(Locale.US, "%.2f", tpTargetUsd)})", style = MaterialTheme.typography.labelSmall.tabular(), color = HbEmerald)
                    }
                    LinearProgressIndicator(
                        progress = { if (basket.netBasketPnlUsd >= 0) basket.tpProgressFraction else basket.lossProgressFraction },
                        color = pnlColor,
                        trackColor = HbElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }

                // Individual Leg Rows
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    basket.legs.sortedBy { it.openedAtEpochMs }.forEachIndexed { idx, leg ->
                        val isManual = leg.origin.equals("MANUAL", ignoreCase = true) || leg.magicNumber == 0
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = HbElevated,
                            border = BorderStroke(1.dp, HbHairline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isManual) Icons.Filled.Person else Icons.Filled.AutoAwesome,
                                        contentDescription = if (isManual) "Manual leg" else "Bot leg",
                                        tint = if (isManual) HbAmber else HbEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Leg ${idx + 1} · ${if (isManual) "MANUAL" else "BOT"} · ${leg.direction} ${String.format(Locale.US, "%.2f", leg.lotSize)}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = HbInkPrimary
                                        )
                                        Text(
                                            text = "@ ${formatPriceCompact(leg.symbol, leg.entryPrice)} · #${leg.brokerOrderId.takeLast(6)} · Magic #${leg.magicNumber}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = HbSlateMuted
                                        )
                                    }
                                }
                                Text(
                                    text = HedgeBotEngine.formatSignedUsd(leg.floatingPnlUsd),
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = if (leg.floatingPnlUsd >= 0.0) HbEmerald else HbCoral
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
