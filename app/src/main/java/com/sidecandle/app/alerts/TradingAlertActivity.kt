package com.sidecandle.app.alerts

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.DiagnosticCyanContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.SideCandleTheme
import com.example.ui.theme.TerminalSurface
import com.sidecandle.app.SideCandleApplication
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.StatusBadge
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Full-screen high-visibility trading alert Activity.
 *
 * Displays over TradingView, other apps, when Side Candle is in the background,
 * or over the lock screen where Android permissions permit.
 */
class TradingAlertActivity : ComponentActivity() {

    private var activeAlertState by mutableStateOf<TradingAlertEntity?>(null)
    private var isApprovingTrade by mutableStateOf(false)
    private var tradeApprovalResult by mutableStateOf<String?>(null)
    private var tradeApprovalSucceeded by mutableStateOf<Boolean?>(null)
    private var autoTradingActiveState by mutableStateOf(true)
    private var voiceAlertsEnabledState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenDisplay()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        handleAlertIntent(intent)

        setContent {
            SideCandleTheme {
                LaunchedEffect(Unit) {
                    val app = application as? SideCandleApplication ?: return@LaunchedEffect
                    launch {
                        app.container.preferences.autoTradingConfigFlow.collect { cfg ->
                            autoTradingActiveState = cfg.autoTradingEnabled &&
                                cfg.executionMode == AutoTradingExecutionMode.AUTOMATIC_EXECUTION
                        }
                    }
                    launch {
                        app.container.preferences.alertPreferencesFlow.collect { alertPrefs ->
                            voiceAlertsEnabledState = alertPrefs.voiceEnabled
                        }
                    }
                }
                val currentAlertId = activeAlertState?.id ?: -1L
                LaunchedEffect(currentAlertId) {
                    if (currentAlertId <= 0L) return@LaunchedEffect
                    val app = application as? SideCandleApplication ?: return@LaunchedEffect
                    val expectedKey = "sig-alert-$currentAlertId"
                    app.container.repository.brokerSignalsFlow.collect { signals ->
                        val match = signals.firstOrNull { it.idempotencyKey == expectedKey }
                        if (match != null && match.approvalStatus.equals("EXECUTED", ignoreCase = true)) {
                            tradeApprovalSucceeded = true
                            tradeApprovalResult = match.brokerResponse.ifBlank {
                                "Auto-executed ${match.direction} ${match.symbol} (#${match.brokerOrderId ?: "SC"})."
                            }
                        }
                    }
                }
                val alert = activeAlertState
                if (alert != null) {
                    FullScreenTradingAlertContent(
                        alert = alert,
                        isApprovingTrade = isApprovingTrade,
                        tradeApprovalResult = tradeApprovalResult,
                        tradeApprovalSucceeded = tradeApprovalSucceeded,
                        autoTradingActive = autoTradingActiveState,
                        voiceAlertsEnabled = voiceAlertsEnabledState,
                        onToggleAutoTrading = { nextEnabled ->
                            val app = application as? SideCandleApplication ?: return@FullScreenTradingAlertContent
                            lifecycleScope.launch {
                                app.container.preferences.updateAutoTradingConfig { cfg ->
                                    cfg.copy(
                                        autoTradingEnabled = nextEnabled,
                                        executionMode = if (nextEnabled) {
                                            AutoTradingExecutionMode.AUTOMATIC_EXECUTION
                                        } else {
                                            AutoTradingExecutionMode.MANUAL_APPROVAL
                                        }
                                    )
                                }
                            }
                        },
                        onToggleVoiceAlerts = { nextEnabled ->
                            val app = application as? SideCandleApplication ?: return@FullScreenTradingAlertContent
                            if (!nextEnabled) {
                                app.container.alertCoordinator.stopActiveFeedback()
                            }
                            lifecycleScope.launch {
                                app.container.preferences.setVoiceAlertsEnabled(nextEnabled)
                            }
                        },
                        onApproveTrade = {
                            if (isApprovingTrade) return@FullScreenTradingAlertContent
                            isApprovingTrade = true
                            tradeApprovalResult = null
                            resolveAlertOnly(alert.id, AlertAckStatus.ACKNOWLEDGED)
                            lifecycleScope.launch {
                                val app = application as? SideCandleApplication
                                val res = app?.container?.autoTradingOrchestrator?.approveAndExecuteForAlertId(
                                    alertId = alert.id,
                                    fallbackAlert = alert
                                )
                                isApprovingTrade = false
                                if (res != null) {
                                    tradeApprovalResult = res.message
                                    tradeApprovalSucceeded = res.isConfirmed
                                } else {
                                    tradeApprovalResult = "Auto-trading orchestrator unavailable."
                                    tradeApprovalSucceeded = false
                                }
                            }
                        },
                        onAcknowledge = {
                            resolveAndClose(alert.id, AlertAckStatus.ACKNOWLEDGED)
                        },
                        onViewChart = {
                            resolveAlertOnly(alert.id, AlertAckStatus.ACKNOWLEDGED)
                            dismissKeyguardThen {
                                val mainIntent = Intent(this, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    putExtra(MainActivity.EXTRA_OPEN_CHART_SYMBOL, alert.instrument)
                                }
                                startActivity(mainIntent)
                                finish()
                            }
                        },
                        onViewDetails = {
                            resolveAlertOnly(alert.id, AlertAckStatus.ACKNOWLEDGED)
                            dismissKeyguardThen {
                                val app = application as? SideCandleApplication
                                app?.container?.alertCoordinator?.requestOpenAlertDetails(alert.id)
                                val mainIntent = Intent(this, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    putExtra(MainActivity.EXTRA_OPEN_ALERT_ID, alert.id)
                                }
                                startActivity(mainIntent)
                                finish()
                            }
                        },
                        onDismiss = {
                            resolveAndClose(alert.id, AlertAckStatus.DISMISSED)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAlertIntent(intent)
    }

    private fun handleAlertIntent(intent: Intent?) {
        isApprovingTrade = false
        tradeApprovalResult = null
        tradeApprovalSucceeded = null
        val fromExtras = parseFromIntent(intent)
        if (fromExtras != null) {
            activeAlertState = fromExtras
        }
        val alertId = intent?.getLongExtra(EXTRA_ALERT_ID, -1L) ?: -1L
        if (alertId > 0L) {
            val app = application as? SideCandleApplication ?: return
            lifecycleScope.launch {
                val stored = app.container.repository.getTradingAlertById(alertId)
                if (stored != null) {
                    activeAlertState = stored
                } else if (activeAlertState == null) {
                    finish()
                    return@launch
                }
                val linkedSignal = app.container.autoTradingOrchestrator.getSignalStatusForAlert(alertId)
                if (linkedSignal != null && linkedSignal.approvalStatus.equals("EXECUTED", ignoreCase = true)) {
                    tradeApprovalSucceeded = true
                    tradeApprovalResult = linkedSignal.brokerResponse.ifBlank {
                        "Auto-executed ${linkedSignal.direction} ${linkedSignal.symbol} (#${linkedSignal.brokerOrderId ?: "SC"})."
                    }
                }
            }
        } else if (fromExtras == null) {
            finish()
        }
    }

    private fun resolveAlertOnly(alertId: Long, status: AlertAckStatus) {
        val app = application as? SideCandleApplication ?: return
        app.container.alertCoordinator.resolveAlertAction(alertId, status)
    }

    private fun resolveAndClose(alertId: Long, status: AlertAckStatus) {
        resolveAlertOnly(alertId, status)
        finish()
    }

    private fun configureLockScreenDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun dismissKeyguardThen(action: () -> Unit) {
        val keyguardManager = getSystemService(KeyguardManager::class.java)
        if (keyguardManager != null && keyguardManager.isKeyguardLocked) {
            keyguardManager.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        action()
                    }

                    override fun onDismissCancelled() {
                        action()
                    }

                    override fun onDismissError() {
                        action()
                    }
                }
            )
        } else {
            action()
        }
    }

    companion object {
        private const val EXTRA_ALERT_ID = "extra_alert_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_TYPE = "extra_type"
        private const val EXTRA_PRIORITY = "extra_priority"
        private const val EXTRA_CATEGORY = "extra_category"
        private const val EXTRA_INSTRUMENT = "extra_instrument"
        private const val EXTRA_TIMEFRAME = "extra_timeframe"
        private const val EXTRA_CHART_LABEL = "extra_chart_label"
        private const val EXTRA_STRATEGY = "extra_strategy"
        private const val EXTRA_PRICE = "extra_price"
        private const val EXTRA_HAS_PRICE = "extra_has_price"
        private const val EXTRA_CONFIDENCE = "extra_confidence"
        private const val EXTRA_REASON = "extra_reason"
        private const val EXTRA_CONDITION = "extra_condition"
        private const val EXTRA_ENTRY = "extra_entry"
        private const val EXTRA_HAS_ENTRY = "extra_has_entry"
        private const val EXTRA_SL = "extra_sl"
        private const val EXTRA_HAS_SL = "extra_has_sl"
        private const val EXTRA_TP = "extra_tp"
        private const val EXTRA_HAS_TP = "extra_has_tp"
        private const val EXTRA_SOURCE = "extra_source"
        private const val EXTRA_TIME = "extra_time"

        fun createIntent(context: Context, alert: TradingAlertEntity): Intent =
            Intent(context, TradingAlertActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(EXTRA_ALERT_ID, alert.id)
                putExtra(EXTRA_TITLE, alert.title)
                putExtra(EXTRA_TYPE, alert.alertType)
                putExtra(EXTRA_PRIORITY, alert.priority)
                putExtra(EXTRA_CATEGORY, alert.category)
                putExtra(EXTRA_INSTRUMENT, alert.instrument)
                putExtra(EXTRA_TIMEFRAME, alert.timeframe)
                putExtra(EXTRA_CHART_LABEL, alert.chartLabel)
                putExtra(EXTRA_STRATEGY, alert.strategyName)
                putExtra(EXTRA_HAS_PRICE, alert.detectedPrice != null)
                alert.detectedPrice?.let { putExtra(EXTRA_PRICE, it) }
                putExtra(EXTRA_CONFIDENCE, alert.detectionConfidence)
                putExtra(EXTRA_REASON, alert.reason)
                putExtra(EXTRA_CONDITION, alert.marketCondition)
                putExtra(EXTRA_HAS_ENTRY, alert.suggestedEntryPrice != null)
                alert.suggestedEntryPrice?.let { putExtra(EXTRA_ENTRY, it) }
                putExtra(EXTRA_HAS_SL, alert.stopLossPrice != null)
                alert.stopLossPrice?.let { putExtra(EXTRA_SL, it) }
                putExtra(EXTRA_HAS_TP, alert.takeProfitPrice != null)
                alert.takeProfitPrice?.let { putExtra(EXTRA_TP, it) }
                putExtra(EXTRA_SOURCE, alert.source)
                putExtra(EXTRA_TIME, alert.triggeredAtEpochMs)
            }

        private fun parseFromIntent(intent: Intent?): TradingAlertEntity? {
            if (intent == null) return null
            val title = intent.getStringExtra(EXTRA_TITLE) ?: return null
            return TradingAlertEntity(
                id = intent.getLongExtra(EXTRA_ALERT_ID, 0L),
                title = title,
                alertType = intent.getStringExtra(EXTRA_TYPE) ?: TradingAlertType.INFORMATION.name,
                priority = intent.getStringExtra(EXTRA_PRIORITY) ?: AlertPriority.MEDIUM.name,
                category = intent.getStringExtra(EXTRA_CATEGORY) ?: AlertCategory.STRATEGY_SIGNAL.name,
                instrument = intent.getStringExtra(EXTRA_INSTRUMENT) ?: "--",
                timeframe = intent.getStringExtra(EXTRA_TIMEFRAME) ?: "--",
                chartLabel = intent.getStringExtra(EXTRA_CHART_LABEL) ?: "--",
                strategyName = intent.getStringExtra(EXTRA_STRATEGY) ?: "System",
                detectedPrice = if (intent.getBooleanExtra(EXTRA_HAS_PRICE, false)) {
                    intent.getDoubleExtra(EXTRA_PRICE, 0.0)
                } else null,
                detectionConfidence = intent.getFloatExtra(EXTRA_CONFIDENCE, 0f),
                reason = intent.getStringExtra(EXTRA_REASON) ?: "",
                marketCondition = intent.getStringExtra(EXTRA_CONDITION) ?: "Unverified",
                suggestedEntryPrice = if (intent.getBooleanExtra(EXTRA_HAS_ENTRY, false)) {
                    intent.getDoubleExtra(EXTRA_ENTRY, 0.0)
                } else null,
                stopLossPrice = if (intent.getBooleanExtra(EXTRA_HAS_SL, false)) {
                    intent.getDoubleExtra(EXTRA_SL, 0.0)
                } else null,
                takeProfitPrice = if (intent.getBooleanExtra(EXTRA_HAS_TP, false)) {
                    intent.getDoubleExtra(EXTRA_TP, 0.0)
                } else null,
                source = intent.getStringExtra(EXTRA_SOURCE) ?: AlertSource.LIVE_CHART_ENGINE.name,
                fingerprint = "",
                spokenMessage = "",
                triggeredAtEpochMs = intent.getLongExtra(EXTRA_TIME, System.currentTimeMillis())
            )
        }
    }
}

@Composable
private fun FullScreenTradingAlertContent(
    alert: TradingAlertEntity,
    isApprovingTrade: Boolean,
    tradeApprovalResult: String?,
    tradeApprovalSucceeded: Boolean?,
    autoTradingActive: Boolean,
    voiceAlertsEnabled: Boolean,
    onToggleAutoTrading: (Boolean) -> Unit,
    onToggleVoiceAlerts: (Boolean) -> Unit,
    onApproveTrade: () -> Unit,
    onAcknowledge: () -> Unit,
    onViewChart: () -> Unit,
    onViewDetails: () -> Unit,
    onDismiss: () -> Unit
) {
    val alertType = TradingAlertType.fromRaw(alert.alertType)
    val isTradeSignal = alertType == TradingAlertType.BUY || alertType == TradingAlertType.SELL
    val priority = AlertPriority.fromRaw(alert.priority)
    val source = AlertSource.fromRaw(alert.source)
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("EEE, MMM dd • HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    val formattedDateTime = dateFormatter.format(Instant.ofEpochMilli(alert.triggeredAtEpochMs))

    val (accent, containerBg, icon, ctaContentColor) = when (alertType) {
        TradingAlertType.BUY -> QuadStyle(BullishEmerald, BullishEmeraldContainer, Icons.Filled.TrendingUp, OnBullishEmerald)
        TradingAlertType.SELL -> QuadStyle(BearishCrimson, BearishCrimsonContainer, Icons.Filled.TrendingDown, Color.White)
        TradingAlertType.WARNING -> QuadStyle(GoldAmber, GoldAmberContainer, Icons.Filled.WarningAmber, Color(0xFF1F1400))
        TradingAlertType.INFORMATION -> QuadStyle(DiagnosticCyan, DiagnosticCyanContainer, Icons.Filled.Info, Color(0xFF041A26))
    }

    val pulseTransition = rememberInfiniteTransition(label = "fullscreen_alert_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fullscreen_alert_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.22f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 620.dp)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Pinned Top Header Bar: Pulsing Alert Beacon + Type + AUTO & VOICE quick pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = pulseAlpha * 0.30f))
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(accent)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = alertType.badge,
                                tint = ctaContentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    StatusBadge(
                        label = alertType.badge,
                        containerColor = containerBg,
                        contentColor = accent,
                        showDot = true
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (voiceAlertsEnabled) DiagnosticCyanContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (voiceAlertsEnabled) DiagnosticCyan.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onToggleVoiceAlerts(!voiceAlertsEnabled) }
                            .testTag("alert_voice_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (voiceAlertsEnabled) Icons.Filled.RecordVoiceOver else Icons.Filled.VolumeOff,
                                contentDescription = "Toggle Voice Message Alerts",
                                tint = if (voiceAlertsEnabled) DiagnosticCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (voiceAlertsEnabled) "VOICE ON" else "VOICE OFF",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (voiceAlertsEnabled) DiagnosticCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (autoTradingActive) BullishEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (autoTradingActive) BullishEmerald.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onToggleAutoTrading(!autoTradingActive) }
                            .testTag("alert_auto_trade_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = "Toggle Auto-Trade",
                                tint = if (autoTradingActive) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (autoTradingActive) "AUTO ON" else "AUTO OFF",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (autoTradingActive) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Scrollable alert telemetry body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Alert Title + Timestamp + Priority badge
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formattedDateTime,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusBadge(
                            label = priority.label.uppercase(),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Instrument & Verified Live Price Hero Card
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = TerminalSurface,
                    border = BorderStroke(1.5.dp, accent.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                    text = alert.instrument,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                StatusBadge(
                                    label = alert.timeframe,
                                    containerColor = containerBg,
                                    contentColor = accent
                                )
                            }
                            if (alert.detectionConfidence > 0f) {
                                Text(
                                    text = "${(alert.detectionConfidence * 100).toInt()}% conf",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = alert.detectedPrice?.let { SmartAlertEngine.formatPrice(it) }
                                ?: "Price unavailable",
                            style = MaterialTheme.typography.displayMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Entry / SL / TP strip when available
                        if (alert.suggestedEntryPrice != null || alert.stopLossPrice != null || alert.takeProfitPrice != null) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LevelPill(
                                    label = "ENTRY",
                                    value = alert.suggestedEntryPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                                    valueColor = DiagnosticCyan,
                                    modifier = Modifier.weight(1f)
                                )
                                LevelPill(
                                    label = "STOP LOSS",
                                    value = alert.stopLossPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "Not set",
                                    valueColor = BearishCrimson,
                                    modifier = Modifier.weight(1f)
                                )
                                LevelPill(
                                    label = "TAKE PROFIT",
                                    value = alert.takeProfitPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "Not set",
                                    valueColor = BullishEmerald,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Exact Trigger Reason & Context Card
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = TerminalSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = "Alert reason",
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "WHY THIS ALERT TRIGGERED",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = alert.reason.ifBlank { "Trading condition detected by monitoring engine." },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        KeyValueRow(label = "Strategy", value = alert.strategyName)
                        KeyValueRow(label = "Chart", value = alert.chartLabel)
                        KeyValueRow(
                            label = "Market Condition",
                            value = alert.marketCondition,
                            valueColor = when {
                                alert.marketCondition.contains("Bullish", ignoreCase = true) -> BullishEmerald
                                alert.marketCondition.contains("Bearish", ignoreCase = true) -> BearishCrimson
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        KeyValueRow(label = "Signal Source", value = source.label)
                    }
                }
            }

            // Live broker execution result feedback banner (after tapping APPROVE TRADE)
            if (tradeApprovalResult != null) {
                val ok = tradeApprovalSucceeded == true
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (ok) BullishEmeraldContainer else BearishCrimsonContainer,
                    border = BorderStroke(1.dp, if (ok) BullishEmerald else BearishCrimson),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Text(
                        text = tradeApprovalResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) BullishEmerald else BearishCrimson,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Action Buttons: BUY/SELL signals get APPROVE TRADE + ACKNOWLEDGE + VIEW CHART + DISMISS
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isTradeSignal) {
                    val alreadyFilled = tradeApprovalSucceeded == true
                    Button(
                        onClick = if (alreadyFilled) onViewChart else onApproveTrade,
                        enabled = !isApprovingTrade,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (alreadyFilled) BullishEmerald else accent,
                            contentColor = if (alreadyFilled) OnBullishEmerald else ctaContentColor
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("alert_approve_trade_button")
                    ) {
                        if (isApprovingTrade) {
                            CircularProgressIndicator(
                                color = ctaContentColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "EXECUTING IN SIDE CANDLE BROKER...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        } else if (alreadyFilled) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Trade executed",
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "TRADE EXECUTED — VIEW CHART",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = "Approve trade execution",
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "APPROVE TRADE",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onAcknowledge,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("alert_acknowledge_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Acknowledge alert",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ACK", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        FilledTonalButton(
                            onClick = onViewChart,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = DiagnosticCyanContainer,
                                contentColor = DiagnosticCyan
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("alert_view_chart_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CandlestickChart,
                                contentDescription = "View TradingView chart",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CHART", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("alert_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Dismiss alert",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "DISMISS",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        TextButton(
                            onClick = onViewDetails,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("alert_view_details_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Visibility,
                                contentDescription = "View alert details",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Details")
                        }
                    }
                } else {
                    Button(
                        onClick = onAcknowledge,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = ctaContentColor
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("alert_acknowledge_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Acknowledge alert",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ACKNOWLEDGE",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onViewChart,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = DiagnosticCyanContainer,
                                contentColor = DiagnosticCyan
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("alert_view_chart_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CandlestickChart,
                                contentDescription = "View TradingView chart",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CHART", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        FilledTonalButton(
                            onClick = onViewDetails,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("alert_view_details_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Visibility,
                                contentDescription = "View alert details",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("DETAILS", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    OutlinedButton(
                        onClick = onDismiss,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("alert_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Dismiss alert",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "DISMISS",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelPill(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class QuadStyle(
    val accent: Color,
    val container: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val ctaContentColor: Color
)
