package com.sidecandle.app.alerts

import android.content.Context
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.domain.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide alert runtime coordinator shared by:
 * - InAppChartStrategyEngine (native live chart signals, SL/TP alerts, trend changes)
 * - CustomStrategyRuntimeCoordinator (isolated sandbox strategy alerts)
 * - TradingAlertActivity (full-screen alert UI actions)
 * - SideCandleViewModel (UI state & deep-link detail opening)
 */
class AlertRuntimeCoordinator(
    private val context: Context,
    private val repository: SideCandleRepository,
    private val preferences: SideCandlePreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val engine = SmartAlertEngine()
    val feedbackPlayer = AlertFeedbackPlayer(context)
    val dispatcher = TradingAlertDispatcher(context)

    private val _pendingDetailAlertId = MutableStateFlow<Long?>(null)
    val pendingDetailAlertId: StateFlow<Long?> = _pendingDetailAlertId.asStateFlow()

    private val _pendingOpenChartSymbol = MutableStateFlow<String?>(null)
    val pendingOpenChartSymbol: StateFlow<String?> = _pendingOpenChartSymbol.asStateFlow()

    @Volatile
    var onTradingSignalPersisted: (suspend (TradingAlertEntity) -> Unit)? = null

    fun requestOpenAlertDetails(alertId: Long) {
        _pendingDetailAlertId.value = alertId
    }

    fun consumePendingDetailAlertId() {
        _pendingDetailAlertId.value = null
    }

    fun requestOpenChart(symbol: String) {
        val clean = symbol.trim()
        if (clean.isNotEmpty()) {
            _pendingOpenChartSymbol.value = clean
        }
    }

    fun consumePendingOpenChartSymbol() {
        _pendingOpenChartSymbol.value = null
    }

    fun onLiveChartStrategySignal(
        signalId: String,
        symbol: String,
        timeframe: String,
        direction: String,
        strategyName: String,
        price: Double,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        reason: String,
        marketCondition: String,
        isConfirmedClose: Boolean
    ) {
        scope.launch {
            runCatching {
                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                val candidate = engine.evaluateLiveChartSignal(
                    signalId = signalId,
                    symbol = symbol,
                    timeframe = timeframe,
                    direction = direction,
                    strategyName = strategyName,
                    price = price,
                    stopLossPrice = stopLossPrice,
                    takeProfitPrice = takeProfitPrice,
                    reason = reason,
                    marketCondition = marketCondition,
                    isConfirmedClose = isConfirmedClose,
                    alertPreferences = alertPrefs
                ) ?: return@launch
                persistAndDispatch(candidate, alertPrefs)
            }
        }
    }

    fun onLiveChartPriceTick(
        symbol: String,
        timeframe: String,
        livePrice: Double,
        marketTrend: String
    ) {
        scope.launch {
            runCatching {
                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                if (!alertPrefs.masterEnabled) return@launch
                val openPositions = repository.getOpenBrokerPositionsSnapshot()
                val slTpAlerts = engine.evaluateOpenPositionsSlTp(
                    symbol = symbol,
                    timeframe = timeframe,
                    livePrice = livePrice,
                    openPositions = openPositions,
                    alertPreferences = alertPrefs
                )
                slTpAlerts.forEach { persistAndDispatch(it, alertPrefs) }

                engine.evaluateTrendChange(
                    symbol = symbol,
                    timeframe = timeframe,
                    price = livePrice,
                    marketTrend = marketTrend,
                    alertPreferences = alertPrefs
                )?.let { persistAndDispatch(it, alertPrefs) }
            }
        }
    }

    fun onSystemWarning(
        eventKey: String,
        title: String,
        reason: String,
        instrument: String = "--",
        timeframe: String = "--",
        priority: AlertPriority = AlertPriority.HIGH
    ) {
        scope.launch {
            runCatching {
                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                val candidate = engine.evaluateSystemWarning(
                    eventKey = eventKey,
                    title = title,
                    reason = reason,
                    instrument = instrument,
                    timeframe = timeframe,
                    priority = priority,
                    alertPreferences = alertPrefs
                ) ?: return@launch
                persistAndDispatch(candidate, alertPrefs)
            }
        }
    }

    fun onCustomStrategySignal(
        strategyId: Long,
        strategyName: String,
        signal: String,
        reason: String,
        marketCondition: String,
        instrument: String,
        timeframe: String,
        detectedPrice: Double,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        executionModeLabel: String
    ) {
        scope.launch {
            runCatching {
                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                if (!alertPrefs.masterEnabled || !alertPrefs.isCategoryEnabled(AlertCategory.STRATEGY_SIGNAL)) {
                    return@launch
                }
                val normSig = signal.uppercase()
                val alertType = when (normSig) {
                    "BUY" -> TradingAlertType.BUY
                    "SELL" -> TradingAlertType.SELL
                    else -> TradingAlertType.INFORMATION
                }
                val priority = if (alertType == TradingAlertType.BUY || alertType == TradingAlertType.SELL) {
                    AlertPriority.CRITICAL
                } else {
                    AlertPriority.MEDIUM
                }
                val now = System.currentTimeMillis()
                val spoken = SmartAlertEngine.buildSpokenMessage(
                    instrument = instrument,
                    alertType = alertType,
                    price = detectedPrice,
                    timeframe = timeframe,
                    strategyName = strategyName,
                    shortReason = reason.take(140)
                )
                val candidate = AlertCandidate(
                    title = "$instrument $normSig — $strategyName",
                    alertType = alertType,
                    priority = priority,
                    category = AlertCategory.STRATEGY_SIGNAL,
                    instrument = instrument,
                    timeframe = timeframe,
                    chartLabel = "$instrument ($timeframe) • $executionModeLabel",
                    strategyName = strategyName,
                    detectedPrice = detectedPrice,
                    detectionConfidence = 1.0f,
                    reason = reason,
                    marketCondition = marketCondition.ifBlank { if (normSig == "BUY") "Bullish" else "Bearish" },
                    suggestedEntryPrice = detectedPrice.takeIf { normSig == "BUY" || normSig == "SELL" },
                    stopLossPrice = stopLossPrice,
                    takeProfitPrice = takeProfitPrice,
                    source = AlertSource.CUSTOM_STRATEGY,
                    fingerprint = "CUSTOM|$strategyId|$instrument|$timeframe|$normSig",
                    cooldownGroupKey = "CUSTOM|$strategyId|$instrument|$normSig",
                    spokenMessage = spoken,
                    triggeredAtEpochMs = now
                )
                persistAndDispatch(candidate, alertPrefs)
            }
        }
    }

    /**
     * Dispatches instant trade-fill & risk-protection alerts when a running bot opens a position,
     * locks SL to Breakeven / Trailing Stop, or closes a position (TP/SL/HA flip).
     */
    fun onBotTradeEvent(
        strategyId: Long,
        strategyName: String,
        eventKind: String,
        symbol: String,
        timeframe: String,
        direction: String,
        price: Double,
        detail: String,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        priority: AlertPriority = AlertPriority.HIGH
    ) {
        scope.launch {
            runCatching {
                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                if (!alertPrefs.masterEnabled) return@launch
                val normDir = direction.uppercase()
                val alertType = when {
                    eventKind.startsWith("OPEN") && normDir == "BUY" -> TradingAlertType.BUY
                    eventKind.startsWith("OPEN") && normDir == "SELL" -> TradingAlertType.SELL
                    else -> TradingAlertType.INFORMATION
                }
                val now = System.currentTimeMillis()
                val title = when (eventKind) {
                    "OPEN" -> "$symbol $normDir Opened — $strategyName"
                    "BREAKEVEN" -> "$symbol SL Locked at Breakeven — $strategyName"
                    "TRAILING_STOP" -> "$symbol Trailing SL Updated — $strategyName"
                    "CLOSED_TP" -> "$symbol Take Profit Hit — $strategyName"
                    "CLOSED_SL" -> "$symbol Stop Loss Hit — $strategyName"
                    else -> "$symbol Trade Closed — $strategyName"
                }
                val candidate = AlertCandidate(
                    title = title,
                    alertType = alertType,
                    priority = priority,
                    category = AlertCategory.STRATEGY_SIGNAL,
                    instrument = symbol,
                    timeframe = timeframe,
                    chartLabel = "$symbol ($timeframe) • Exness Bot",
                    strategyName = strategyName,
                    detectedPrice = price,
                    detectionConfidence = 1.0f,
                    reason = detail,
                    marketCondition = eventKind,
                    suggestedEntryPrice = price,
                    stopLossPrice = stopLossPrice,
                    takeProfitPrice = takeProfitPrice,
                    source = AlertSource.CUSTOM_STRATEGY,
                    fingerprint = "BOT_FILL|$strategyId|$eventKind|$symbol|${now / 2_000L}",
                    cooldownGroupKey = "BOT_FILL|$strategyId|$eventKind|$symbol",
                    spokenMessage = "$title. $detail",
                    triggeredAtEpochMs = now
                )
                persistAndDispatch(candidate, alertPrefs)
            }
        }
    }

    fun onBridgeWarning(
        title: String,
        reason: String,
        priority: AlertPriority = AlertPriority.CRITICAL
    ) {
        scope.launch {
            runCatching {
                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                val now = System.currentTimeMillis()
                val candidate = AlertCandidate(
                    title = title,
                    alertType = TradingAlertType.WARNING,
                    priority = priority,
                    category = AlertCategory.SYSTEM_WARNING,
                    instrument = "EXNESS",
                    timeframe = "--",
                    chartLabel = "Broker Bridge Monitor",
                    strategyName = "Connection Guard",
                    detectedPrice = null,
                    detectionConfidence = 1.0f,
                    reason = reason,
                    marketCondition = "CONNECTION_ISSUE",
                    suggestedEntryPrice = null,
                    stopLossPrice = null,
                    takeProfitPrice = null,
                    source = AlertSource.MONITORING_SYSTEM,
                    fingerprint = "BRIDGE_WARN|$title|${now / 15_000L}",
                    cooldownGroupKey = "BRIDGE_WARN|$title",
                    spokenMessage = "$title. $reason",
                    triggeredAtEpochMs = now
                )
                persistAndDispatch(candidate, alertPrefs)
            }
        }
    }

    fun resolveAlertAction(alertId: Long, status: AlertAckStatus) {
        feedbackPlayer.stopAll()
        dispatcher.cancelNotification(alertId)
        scope.launch {
            runCatching {
                repository.updateTradingAlertStatus(alertId, status.name, System.currentTimeMillis())
            }
        }
    }

    fun playHardwareFeedbackCheck(alertPrefs: AlertPreferences) {
        feedbackPlayer.playFeedback(
            alertType = TradingAlertType.INFORMATION,
            priority = AlertPriority.MEDIUM,
            spokenMessage = "Side Candle voice and sound alert check complete.",
            preferences = alertPrefs
        )
    }

    fun stopActiveFeedback() {
        feedbackPlayer.stopAll()
    }

    /**
     * Persists a silent audit entry directly into History > Alerts (trading_alerts) and
     * automation logs so every manual ON/OFF, Pause (1m/1h), Resume Now, and Auto-Resume
     * event is always traceable with exact timestamp and bot name.
     */
    fun onBotLifecycleAuditEvent(
        botName: String,
        actionLabel: String,
        reason: String,
        instrument: String = "--",
        timeframe: String = "--",
        isWarning: Boolean = false
    ) {
        scope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val title = "$botName — $actionLabel"
                val alertType = if (isWarning) TradingAlertType.WARNING else TradingAlertType.INFORMATION
                val entity = TradingAlertEntity(
                    title = title,
                    alertType = alertType.name,
                    priority = if (isWarning) AlertPriority.HIGH.name else AlertPriority.LOW.name,
                    category = AlertCategory.SYSTEM_WARNING.name,
                    instrument = instrument.ifBlank { "--" },
                    timeframe = timeframe.ifBlank { "--" },
                    chartLabel = "AutoBot Run",
                    strategyName = botName,
                    detectedPrice = null,
                    detectionConfidence = 1.0f,
                    reason = reason,
                    marketCondition = actionLabel,
                    suggestedEntryPrice = null,
                    stopLossPrice = null,
                    takeProfitPrice = null,
                    source = AlertSource.CUSTOM_STRATEGY.name,
                    fingerprint = "BOT_AUDIT|$botName|$actionLabel|$now",
                    spokenMessage = "$botName $actionLabel",
                    triggeredAtEpochMs = now,
                    status = "ACKNOWLEDGED",
                    actionTakenAtEpochMs = now
                )
                repository.insertTradingAlert(entity)
                repository.appendLog(
                    level = if (isWarning) LogLevel.WARN else LogLevel.INFO,
                    category = "AUTOBOT_RUN",
                    message = "$title: $reason"
                )
                repository.appendLiveActivity(
                    instrument = instrument.ifBlank { "--" },
                    strategyName = botName,
                    eventType = "STRATEGY",
                    signalKind = "NONE",
                    status = if (isWarning) "WARNING" else "INFO",
                    message = "$title — $reason",
                    timestampEpochMs = now
                )
            }
        }
    }

    private suspend fun persistAndDispatch(candidate: AlertCandidate, alertPrefs: AlertPreferences) {
        val insertedId = repository.insertTradingAlert(candidate.toEntity())
        val savedEntity: TradingAlertEntity = candidate.toEntity().copy(id = insertedId)

        val logLevel = when (candidate.alertType) {
            TradingAlertType.WARNING -> LogLevel.WARN
            TradingAlertType.BUY, TradingAlertType.SELL, TradingAlertType.INFORMATION -> LogLevel.INFO
        }
        repository.appendLog(
            level = logLevel,
            category = "ALERT",
            message = "[${candidate.alertType.badge}] ${candidate.title} — ${candidate.reason}"
        )
        repository.appendLiveActivity(
            instrument = candidate.instrument,
            strategyName = candidate.strategyName,
            eventType = if (candidate.alertType == TradingAlertType.WARNING) "ERROR" else "SIGNAL",
            signalKind = when (candidate.alertType) {
                TradingAlertType.BUY -> "BUY"
                TradingAlertType.SELL -> "SELL"
                else -> "NONE"
            },
            status = when (candidate.alertType) {
                TradingAlertType.BUY -> "SUCCESS"
                TradingAlertType.SELL, TradingAlertType.WARNING -> "WARNING"
                TradingAlertType.INFORMATION -> "INFO"
            },
            message = "${candidate.title}: ${candidate.reason}",
            timestampEpochMs = candidate.triggeredAtEpochMs
        )

        val isBotFillEcho = candidate.fingerprint.startsWith("BOT_FILL|")
        if (!isBotFillEcho && (candidate.alertType == TradingAlertType.BUY || candidate.alertType == TradingAlertType.SELL)) {
            runCatching {
                onTradingSignalPersisted?.invoke(savedEntity)
            }
        }

        feedbackPlayer.playFeedback(
            alertType = candidate.alertType,
            priority = candidate.priority,
            spokenMessage = candidate.spokenMessage,
            preferences = alertPrefs
        )

        val atCfg = preferences.getAutoTradingConfigSnapshot()
        val autoExecEnabled = atCfg.autoTradingEnabled &&
            atCfg.executionMode == AutoTradingExecutionMode.AUTOMATIC_EXECUTION
        val showApproveAction = !isBotFillEcho &&
            !autoExecEnabled &&
            (candidate.alertType == TradingAlertType.BUY || candidate.alertType == TradingAlertType.SELL)

        dispatcher.dispatch(
            alert = savedEntity,
            preferences = alertPrefs,
            showApproveAction = showApproveAction
        )
    }
}
