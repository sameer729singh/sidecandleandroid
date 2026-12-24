package com.sidecandle.app.broker

import android.content.Context
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.BrokerSignalEntity
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.marketdata.ChartSignalMarker
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.marketdata.MarketDataSnapshot
import com.sidecandle.app.risk.RiskManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Coordinates manual trading, automatic strategy execution, live mark-to-market updates,
 * SL/TP triggers, pending order execution, and chart trade markers using Side Candle's
 * native independent BrokerEngine connected directly to the existing chart price feed.
 */
class AutoTradingOrchestrator(
    private val context: Context,
    private val repository: SideCandleRepository,
    private val preferences: SideCandlePreferencesRepository,
    private val riskManager: RiskManager,
    private val liveQuoteLookup: (String) -> LiveQuoteTick? = { null },
    private val marketSnapshotProvider: () -> MarketDataSnapshot = { MarketDataSnapshot() },
    private val isMarketFeedHealthy: () -> Boolean = { true }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val brokerEngine = BrokerEngine(
        context = context,
        repository = repository,
        liveQuoteProvider = liveQuoteLookup
    )
    val backendClient = BrokerBackendClient()

    private val _accountSnapshot = MutableStateFlow(BrokerAccountSnapshot())
    val accountSnapshot: StateFlow<BrokerAccountSnapshot> = _accountSnapshot.asStateFlow()

    private val _pendingOrders = MutableStateFlow<List<BrokerPendingOrder>>(brokerEngine.pendingOrderManager.listPending())
    val pendingOrders: StateFlow<List<BrokerPendingOrder>> = _pendingOrders.asStateFlow()

    private val _lastOrderFeedback = MutableStateFlow<OrderExecutionFeedback?>(null)
    val lastOrderFeedback: StateFlow<OrderExecutionFeedback?> = _lastOrderFeedback.asStateFlow()

    private val _lastExecutionBanner = MutableStateFlow<String?>(null)
    val lastExecutionBanner: StateFlow<String?> = _lastExecutionBanner.asStateFlow()

    private val _lastOrderLifecycleState = MutableStateFlow("IDLE")
    val lastOrderLifecycleState: StateFlow<String> = _lastOrderLifecycleState.asStateFlow()

    private val _isSyncingBroker = MutableStateFlow(false)
    val isSyncingBroker: StateFlow<Boolean> = _isSyncingBroker.asStateFlow()

    private val _botActivityFeed = MutableStateFlow<List<BotActivityEvent>>(emptyList())
    val botActivityFeed: StateFlow<List<BotActivityEvent>> = _botActivityFeed.asStateFlow()

    private val _currentBotActivity = MutableStateFlow("Idle — start chart monitoring to evaluate live strategies")
    val currentBotActivity: StateFlow<String> = _currentBotActivity.asStateFlow()

    private val _nextBotAction = MutableStateFlow("Ready for manual or automated paper trades")
    val nextBotAction: StateFlow<String> = _nextBotAction.asStateFlow()

    private val _backendStatus = MutableStateFlow(BrokerBackendStatus())
    val backendStatus: StateFlow<BrokerBackendStatus> = _backendStatus.asStateFlow()

    private val _tradeMarkers = MutableStateFlow<List<ChartSignalMarker>>(emptyList())
    val tradeMarkers: StateFlow<List<ChartSignalMarker>> = _tradeMarkers.asStateFlow()

    private val alertToSignalMap = ConcurrentHashMap<Long, Long>()
    private val lastSignalTimestampByGroup = ConcurrentHashMap<String, Long>()

    @Volatile
    var onLiveSignalEmitted: ((strategyName: String, symbol: String, side: String, candleTsMs: Long, sl: Double?, tp: Double?) -> Unit)? = null

    init {
        scope.launch {
            refreshAccountSnapshot()
        }
    }

    fun recordBotActivity(
        stage: String,
        symbol: String,
        message: String,
        severity: String = "INFO",
        currentActivity: String? = null,
        nextAction: String? = null
    ) {
        val evt = BotActivityEvent(
            timestampEpochMs = System.currentTimeMillis(),
            stage = stage,
            symbol = symbol.ifBlank { "--" },
            message = message,
            severity = severity
        )
        _botActivityFeed.update { existing -> (listOf(evt) + existing).take(120) }
        if (!currentActivity.isNullOrBlank()) {
            _currentBotActivity.value = currentActivity
        }
        if (!nextAction.isNullOrBlank()) {
            _nextBotAction.value = nextAction
        }
    }

    suspend fun refreshAccountSnapshot(): BrokerAccountSnapshot {
        _isSyncingBroker.value = true
        return try {
            val instruments = repository.getMarketInstrumentsSnapshot().map { it.symbol }.ifEmpty {
                BrokerAccountSnapshot.DEFAULT_INSTRUMENTS
            }
            val snap = brokerEngine.getAccountSnapshot(instruments)
            _accountSnapshot.value = snap
            _pendingOrders.value = brokerEngine.pendingOrderManager.listPending()
            snap
        } finally {
            _isSyncingBroker.value = false
        }
    }

    fun getPaperBalanceUsd(): Double = brokerEngine.accountManager.getBalanceUsd()

    suspend fun recordBotRealizedPnl(realizedPnlUsd: Double): BrokerAccountSnapshot {
        val instruments = repository.getMarketInstrumentsSnapshot().map { it.symbol }.ifEmpty {
            BrokerAccountSnapshot.DEFAULT_INSTRUMENTS
        }
        val snap = brokerEngine.applyExternalRealizedPnl(realizedPnlUsd, instruments)
        _accountSnapshot.value = snap
        return snap
    }

    suspend fun configurePaperAccount(
        initialBalanceUsd: Double?,
        leverage: Int?,
        resetBalance: Boolean,
        closeOpenPositionsOnReset: Boolean = false,
        accountName: String? = null
    ): BrokerAccountSnapshot {
        val snap = brokerEngine.configurePaperAccount(
            initialBalanceUsd = initialBalanceUsd,
            leverage = leverage,
            resetBalance = resetBalance,
            closeOpenPositionsOnReset = closeOpenPositionsOnReset,
            accountName = accountName
        )
        _accountSnapshot.value = snap
        _pendingOrders.value = brokerEngine.pendingOrderManager.listPending()
        repository.appendLog(
            LogLevel.INFO,
            "BROKER",
            "Paper account updated: Balance=$${String.format(Locale.US, "%,.2f", snap.balance)}, Leverage=1:${snap.leverage}."
        )
        return snap
    }

    suspend fun testOptionalBackendServer(serverUrl: String, bearerToken: String = ""): BrokerBackendStatus {
        val status = backendClient.checkHealth(serverUrl, bearerToken)
        _backendStatus.value = status
        return status
    }

    fun getLiveQuoteForSymbol(symbol: String): BrokerInstrumentQuote? =
        brokerEngine.getLiveQuote(symbol)

    fun estimateManualOrder(
        symbol: String,
        direction: String,
        lotSize: Double,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ): TradeEstimate = brokerEngine.estimateOrder(
        symbol = symbol,
        direction = direction,
        lotSize = lotSize,
        entryPriceOverride = entryPriceOverride,
        stopLoss = stopLoss,
        takeProfit = takeProfit
    )

    /**
     * Triggered on EVERY live market tick emitted by the existing MarketDataEngine.
     * Reuses the existing chart price feed — zero duplicate price engines!
     */
    fun onMarketPriceTick(symbol: String, tick: LiveQuoteTick) {
        scope.launch {
            val emergency = riskManager.lockState.value.emergencyStopActive
            val summary = brokerEngine.onMarketTick(
                symbol = symbol,
                tick = tick,
                emergencyStopActive = emergency
            )
            val hasOpenBotTradeForSymbol = repository.getAllOpenPaperTrades().any {
                InstrumentSymbolResolver.isSameInstrument(it.symbol, symbol)
            }
            if (summary.updatedPositionsCount > 0 ||
                summary.triggeredPendingOrders.isNotEmpty() ||
                summary.closedSlTpPositions.isNotEmpty() ||
                hasOpenBotTradeForSymbol
            ) {
                refreshAccountSnapshot()
            }
            summary.triggeredPendingOrders.forEach { pending ->
                pushTradeEntryMarker(
                    symbol = pending.symbol,
                    direction = pending.direction,
                    price = pending.entryPrice,
                    label = "${pending.orderType.label} FILLED",
                    strategyName = pending.strategyName
                )
                val msg = "Pending ${pending.orderType.label} ${pending.symbol} #${pending.orderId} triggered @ ${SmartAlertEngine.formatPrice(pending.entryPrice)}."
                _lastExecutionBanner.value = msg
                recordBotActivity("ORDER", pending.symbol, msg, "SUCCESS")
                repository.appendLog(LogLevel.INFO, "BROKER", msg)
            }
            summary.closedSlTpPositions.forEach { (closedPos, reason) ->
                val pnl = closedPos.realizedPnlUsd ?: 0.0
                val msg = "${reason.replace('_', ' ')} hit on ${closedPos.direction} ${closedPos.symbol} #${closedPos.brokerOrderId} (${String.format(Locale.US, "%+.2f", pnl)} USD)."
                _lastExecutionBanner.value = msg
                recordBotActivity("ORDER", closedPos.symbol, msg, if (pnl >= 0) "SUCCESS" else "WARN")
                repository.appendLog(LogLevel.INFO, "BROKER", msg)
            }
        }
    }

    private fun pushTradeEntryMarker(
        symbol: String,
        direction: String,
        price: Double,
        label: String,
        strategyName: String
    ) {
        val snap = marketSnapshotProvider()
        val candleTimeSec = if (InstrumentSymbolResolver.isSameInstrument(snap.symbol, symbol) && snap.candles.isNotEmpty()) {
            snap.candles.last().openTimeEpochSec
        } else {
            System.currentTimeMillis() / 1000L
        }
        val marker = ChartSignalMarker(
            id = "TRADE-${System.currentTimeMillis()}-${abs(label.hashCode())}",
            symbol = InstrumentSymbolResolver.normalize(symbol),
            timeframeCode = snap.timeframe.code,
            candleTimeEpochSec = candleTimeSec,
            direction = direction.uppercase(Locale.US),
            price = price,
            label = label,
            strategyName = strategyName,
            isConfirmedClose = false
        )
        _tradeMarkers.update { cur -> (cur + marker).takeLast(50) }
    }

    suspend fun submitManualOrder(
        symbol: String,
        direction: String,
        lotSize: Double,
        orderType: OrderExecutionType,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ): BrokerOrderResponse {
        val normSymbol = InstrumentSymbolResolver.normalize(symbol)
        val dir = direction.trim().uppercase(Locale.US)
        _lastOrderLifecycleState.value = "VALIDATING"

        if (riskManager.lockState.value.emergencyStopActive) {
            val resp = BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = "manual-${System.currentTimeMillis()}",
                message = "Blocked: Emergency Stop is active. Reset Emergency Stop before trading."
            )
            publishOrderFeedback(normSymbol, dir, resp)
            return resp
        }

        val quote = brokerEngine.getLiveQuote(normSymbol)
        val marketPrice = when {
            orderType.isPending && entryPriceOverride != null && entryPriceOverride > 0.0 -> entryPriceOverride
            quote != null -> if (dir == "BUY") quote.ask else quote.bid
            entryPriceOverride != null && entryPriceOverride > 0.0 -> entryPriceOverride
            else -> 0.0
        }

        val req = BrokerOrderRequest(
            idempotencyKey = "manual-$normSymbol-$dir-${orderType.name}-${System.currentTimeMillis()}",
            symbol = normSymbol,
            direction = dir,
            lotSize = lotSize,
            entryPrice = marketPrice,
            stopLoss = stopLoss,
            takeProfit = takeProfit,
            strategyName = "Manual Trade",
            reason = "Manual ${orderType.label} from Side Candle Terminal",
            accountId = _accountSnapshot.value.accountId,
            accountMode = AccountMode.DEMO,
            orderType = orderType,
            origin = TradeOrigin.MANUAL
        )

        _lastOrderLifecycleState.value = "SUBMITTING"
        val response = brokerEngine.placeOrder(req)
        publishOrderFeedback(normSymbol, dir, response)

        if (response.outcome == BrokerExecutionOutcome.EXECUTED) {
            _lastOrderLifecycleState.value = "FILLED"
            pushTradeEntryMarker(
                symbol = normSymbol,
                direction = dir,
                price = response.executedPrice ?: marketPrice,
                label = "$dir ${String.format(Locale.US, "%.2f", lotSize)}",
                strategyName = "Manual Trade"
            )
            recordBotActivity("ORDER", normSymbol, response.message, "SUCCESS")
            repository.appendLog(LogLevel.INFO, "BROKER", response.message)
        } else if (response.outcome == BrokerExecutionOutcome.PENDING_PLACED) {
            _lastOrderLifecycleState.value = "PENDING_PLACED"
            recordBotActivity("ORDER", normSymbol, response.message, "INFO")
            repository.appendLog(LogLevel.INFO, "BROKER", response.message)
        } else {
            _lastOrderLifecycleState.value = "REJECTED"
            recordBotActivity("RISK", normSymbol, response.message, "WARN")
            repository.appendLog(LogLevel.WARN, "RISK", response.message)
        }

        refreshAccountSnapshot()
        return response
    }

    suspend fun modifyPositionSlTp(positionId: Long, newSl: Double?, newTp: Double?): BrokerModifyResult {
        val result = brokerEngine.modifyPositionSlTp(positionId, newSl, newTp)
        if (result.success) {
            _lastExecutionBanner.value = result.message
            repository.appendLog(LogLevel.INFO, "BROKER", result.message)
            refreshAccountSnapshot()
        }
        return result
    }

    suspend fun closePosition(positionId: Long): BrokerCloseResult {
        val result = brokerEngine.closePosition(positionId)
        if (result.success) {
            _lastExecutionBanner.value = result.message
            recordBotActivity("ORDER", "CLOSE", result.message, "SUCCESS")
            repository.appendLog(LogLevel.INFO, "BROKER", result.message)
            refreshAccountSnapshot()
        }
        return result
    }

    suspend fun partialClosePosition(positionId: Long, closeVolume: Double): BrokerCloseResult {
        val result = brokerEngine.partialClosePosition(positionId, closeVolume)
        if (result.success) {
            _lastExecutionBanner.value = result.message
            recordBotActivity("ORDER", "PARTIAL_CLOSE", result.message, "SUCCESS")
            repository.appendLog(LogLevel.INFO, "BROKER", result.message)
            refreshAccountSnapshot()
        }
        return result
    }

    suspend fun closeAllPositions(): String {
        val (closedCount, totalPnl) = brokerEngine.closeAllPositions()
        refreshAccountSnapshot()
        val msg = if (closedCount == 0) {
            "No open positions to close."
        } else {
            "Closed $closedCount open position(s) (${String.format(Locale.US, "%+.2f", totalPnl)} USD realized)."
        }
        _lastExecutionBanner.value = msg
        recordBotActivity("ORDER", "ALL", msg, "SUCCESS")
        repository.appendLog(LogLevel.INFO, "BROKER", msg)
        return msg
    }

    suspend fun cancelPendingOrder(orderId: String): BrokerModifyResult {
        val result = brokerEngine.cancelPendingOrder(orderId)
        if (result.success) {
            _lastExecutionBanner.value = result.message
            recordBotActivity("ORDER", "PENDING", result.message, "INFO")
            repository.appendLog(LogLevel.INFO, "BROKER", result.message)
            refreshAccountSnapshot()
        }
        return result
    }

    suspend fun triggerEmergencyStop(closePositions: Boolean = false): String {
        riskManager.engageEmergencyStop("Emergency Stop triggered by user.")
        val cancelledPending = brokerEngine.cancelAllPendingOrders()
        val closeSummary = if (closePositions) closeAllPositions() else "Open positions preserved."
        preferences.updateAutoTradingConfig { it.copy(autoTradingEnabled = false) }
        refreshAccountSnapshot()
        val msg = "Emergency Stop activated. Cancelled $cancelledPending pending order(s). $closeSummary"
        _lastExecutionBanner.value = msg
        recordBotActivity("RISK", "EMERGENCY", msg, "ERROR", "Emergency Stop Active", "Reset lock before trading")
        repository.appendLog(LogLevel.CRITICAL, "RISK", msg)
        return msg
    }

    fun resetEmergencyStop() {
        riskManager.resetEmergencyStop()
        recordBotActivity("RISK", "SYSTEM", "Emergency Stop cleared by user.", "SUCCESS", "Ready", "Trading unlocked")
    }

    fun dismissOrderFeedback() {
        _lastOrderFeedback.value = null
    }

    fun onTradingAlertPersisted(alert: TradingAlertEntity) {
        val dir = alert.alertType.uppercase(Locale.US)
        if (dir != "BUY" && dir != "SELL") return
        scope.launch {
            handleStrategySignalAlert(alert, dir)
        }
    }

    suspend fun onTradingAlertPersistedSuspend(alert: TradingAlertEntity) {
        val dir = alert.alertType.uppercase(Locale.US)
        if (dir != "BUY" && dir != "SELL") return
        handleStrategySignalAlert(alert, dir)
    }

    suspend fun getSignalStatusForAlert(alertId: Long): BrokerSignalEntity? {
        if (alertId <= 0L) return null
        alertToSignalMap[alertId]?.let { mappedId ->
            repository.getBrokerSignalById(mappedId)?.let { return it }
        }
        val key = buildAlertIdempotencyKey(alertId, fallbackFingerprint = "", fallbackTimestampMs = 0L)
        return repository.findBrokerSignalByIdempotency(key)?.also { sig ->
            alertToSignalMap[alertId] = sig.id
        }
    }

    private fun buildAlertIdempotencyKey(
        alertId: Long,
        fallbackFingerprint: String,
        fallbackTimestampMs: Long
    ): String = if (alertId > 0L) {
        "sig-alert-$alertId"
    } else {
        "sig-$fallbackFingerprint-$fallbackTimestampMs"
    }

    private suspend fun ensureSignalForAlert(
        alert: TradingAlertEntity,
        dir: String,
        cfg: AutoTradingConfig
    ): BrokerSignalEntity {
        val idempotencyKey = buildAlertIdempotencyKey(alert.id, alert.fingerprint, alert.triggeredAtEpochMs)
        repository.findBrokerSignalByIdempotency(idempotencyKey)?.let { existing ->
            if (alert.id > 0L) alertToSignalMap[alert.id] = existing.id
            return existing
        }

        val symbol = InstrumentSymbolResolver.normalize(alert.instrument.ifBlank { cfg.tradingSymbol })
        val detectedPrice = alert.suggestedEntryPrice?.takeIf { it > 0.0 }
            ?: alert.detectedPrice?.takeIf { it > 0.0 }
            ?: 0.0
        val quote = brokerEngine.getLiveQuote(symbol)
        val entry = when {
            quote != null -> if (dir == "BUY") quote.ask else quote.bid
            detectedPrice > 0.0 -> detectedPrice
            else -> 0.0
        }
        val (sl, tp) = AutoTradingRiskGuard.computeDefaultSlTp(
            symbol = symbol,
            direction = dir,
            entryPrice = entry.takeIf { it > 0.0 } ?: 1.0,
            existingSl = alert.stopLossPrice,
            existingTp = alert.takeProfitPrice,
            defaultSlPoints = cfg.defaultStopLossPoints,
            defaultTpPoints = cfg.defaultTakeProfitPoints,
            pointSizeOverride = quote?.pointSize
        )
        val account = refreshAccountSnapshot()
        val lot = AutoTradingRiskGuard.computeLotSize(
            config = cfg,
            symbol = symbol,
            entryPrice = entry.takeIf { it > 0.0 } ?: 1.0,
            stopLossPrice = sl,
            accountEquity = account.equity
        )

        val entity = BrokerSignalEntity(
            idempotencyKey = idempotencyKey,
            symbol = symbol,
            direction = dir,
            timeframe = alert.timeframe.ifBlank { "5m" },
            strategyName = alert.strategyName.ifBlank { "Alert Signal" },
            reason = alert.reason,
            detectedPrice = detectedPrice.takeIf { it > 0.0 } ?: entry,
            verifiedBrokerPrice = entry.takeIf { it > 0.0 },
            entryPrice = entry,
            stopLoss = sl,
            takeProfit = tp,
            lotSize = lot,
            approvalStatus = "DETECTED",
            executionMode = cfg.executionMode.name
        )
        val signalId = repository.insertBrokerSignal(entity)
        val saved = entity.copy(id = signalId)
        if (alert.id > 0L) alertToSignalMap[alert.id] = signalId
        return saved
    }

    private suspend fun handleStrategySignalAlert(alert: TradingAlertEntity, dir: String) {
        if (alert.fingerprint.startsWith("BOT_FILL|")) return
        val cfg = preferences.getAutoTradingConfigSnapshot()
        val idempotencyKey = buildAlertIdempotencyKey(alert.id, alert.fingerprint, alert.triggeredAtEpochMs)
        if (repository.hasOrderWithIdempotencyKey(idempotencyKey)) return

        val signal = ensureSignalForAlert(alert, dir, cfg)

        recordBotActivity(
            stage = "SIGNAL",
            symbol = signal.symbol,
            message = "$dir signal from ${signal.strategyName} (${signal.timeframe}) @ ${SmartAlertEngine.formatPrice(signal.entryPrice)}",
            severity = "INFO",
            currentActivity = "Signal detected: $dir ${signal.symbol}",
            nextAction = when {
                cfg.autoTradingEnabled && cfg.executionMode == AutoTradingExecutionMode.AUTOMATIC_EXECUTION ->
                    "Validating & auto-executing in Side Candle Paper Broker"
                cfg.executionMode == AutoTradingExecutionMode.MANUAL_APPROVAL ->
                    "Waiting for manual approval"
                else -> "Alert Only mode"
            }
        )

        runCatching {
            onLiveSignalEmitted?.invoke(
                signal.strategyName,
                signal.symbol,
                dir,
                alert.triggeredAtEpochMs,
                signal.stopLoss,
                signal.takeProfit
            )
        }

        if (cfg.autoTradingEnabled && cfg.executionMode == AutoTradingExecutionMode.AUTOMATIC_EXECUTION) {
            executeSignalById(signal.id, isManualApprovalOverride = false)
        }
    }

    suspend fun approveAndExecuteSignal(signalId: Long): BrokerOrderResponse {
        return executeSignalById(signalId, isManualApprovalOverride = true)
    }

    suspend fun approveAndExecuteForAlertId(
        alertId: Long,
        fallbackAlert: TradingAlertEntity? = null
    ): BrokerOrderResponse {
        // 1. Check in-memory map or persisted per-alert BrokerSignal first
        val existing = getSignalStatusForAlert(alertId)
        if (existing != null) {
            if (existing.approvalStatus.equals("EXECUTED", ignoreCase = true)) {
                return BrokerOrderResponse(
                    outcome = BrokerExecutionOutcome.EXECUTED,
                    brokerOrderId = existing.brokerOrderId,
                    idempotencyKey = existing.idempotencyKey,
                    executedPrice = existing.entryPrice,
                    executedLotSize = existing.lotSize,
                    message = existing.brokerResponse.ifBlank {
                        "Trade already executed (${existing.direction} ${existing.symbol} • #${existing.brokerOrderId ?: "SC"})."
                    }
                )
            }
            return executeSignalById(existing.id, isManualApprovalOverride = true)
        }

        // 2. Self-healing fallback: rebuild signal directly from stored or passed alert entity
        val resolvedAlert = (if (alertId > 0L) repository.getTradingAlertById(alertId) else null) ?: fallbackAlert
        if (resolvedAlert != null) {
            val dir = resolvedAlert.alertType.trim().uppercase(Locale.US)
            if (dir == "BUY" || dir == "SELL") {
                val cfg = preferences.getAutoTradingConfigSnapshot()
                val created = ensureSignalForAlert(resolvedAlert, dir, cfg)
                return executeSignalById(created.id, isManualApprovalOverride = true)
            }
        }

        // 3. Final fallback for legacy alerts without ID/entity
        val latest = repository.getLatestDetectedBrokerSignal()
            ?: return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = "alert-$alertId",
                message = "No pending BUY or SELL signal found for approval."
            )
        return executeSignalById(latest.id, isManualApprovalOverride = true)
    }

    suspend fun dismissSignal(signalId: Long) {
        val existing = repository.getBrokerSignalById(signalId) ?: return
        repository.updateBrokerSignal(
            existing.copy(
                approvalStatus = "DISMISSED",
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun executeSignalById(signalId: Long, isManualApprovalOverride: Boolean): BrokerOrderResponse {
        val signal = repository.getBrokerSignalById(signalId)
            ?: return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = "missing-$signalId",
                message = "Signal #$signalId not found."
            )
        if (signal.approvalStatus.equals("EXECUTED", ignoreCase = true)) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.EXECUTED,
                brokerOrderId = signal.brokerOrderId,
                idempotencyKey = signal.idempotencyKey,
                executedPrice = signal.entryPrice,
                executedLotSize = signal.lotSize,
                message = signal.brokerResponse.ifBlank {
                    "Trade already executed (${signal.direction} ${signal.symbol} • #${signal.brokerOrderId ?: "SC"})."
                }
            )
        }
        val cfg = preferences.getAutoTradingConfigSnapshot()
        val account = refreshAccountSnapshot()
        val quote = brokerEngine.getLiveQuote(signal.symbol)
        val openCount = brokerEngine.positionManager.getOpenPositions().size
        val (todayTrades, todayLoss) = brokerEngine.tradeHistoryManager.todayTradeStats()
        val groupKey = "${signal.symbol}|${signal.strategyName}|${signal.direction}"
        val fallbackEntryPrice = signal.detectedPrice.takeIf { it > 0.0 }
            ?: signal.entryPrice.takeIf { it > 0.0 }
            ?: 0.0

        val check = AutoTradingRiskGuard.validate(
            ctx = PreTradeValidationContext(
                config = cfg,
                emergencyStopActive = riskManager.lockState.value.emergencyStopActive,
                monitoringTestModeActive = riskManager.lockState.value.monitoringTestModeActive,
                symbol = signal.symbol,
                direction = signal.direction,
                detectedChartPrice = fallbackEntryPrice,
                brokerQuote = quote,
                accountSnapshot = account,
                openPositionsCount = openCount,
                todayTradesCount = todayTrades,
                todayRealizedLossUsd = todayLoss,
                lastSignalEpochMsForKey = lastSignalTimestampByGroup[groupKey],
                duplicateIdempotencyExists = brokerEngine.orderManager.isDuplicate(signal.idempotencyKey),
                requireLiveQuote = fallbackEntryPrice <= 0.0,
                isManualApprovalOverride = isManualApprovalOverride,
                isMarketFeedHealthy = isMarketFeedHealthy()
            ),
            requestedSl = signal.stopLoss,
            requestedTp = signal.takeProfit
        )

        when (check) {
            is PreTradeCheckResult.Blocked -> {
                repository.updateBrokerSignal(
                    signal.copy(
                        approvalStatus = "REJECTED",
                        brokerResponse = check.reason,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
                val resp = BrokerOrderResponse(
                    outcome = BrokerExecutionOutcome.REJECTED,
                    idempotencyKey = signal.idempotencyKey,
                    message = check.reason
                )
                publishOrderFeedback(signal.symbol, signal.direction, resp)
                recordBotActivity("RISK", signal.symbol, check.reason, "WARN")
                return resp
            }

            is PreTradeCheckResult.Approved -> {
                val resp = brokerEngine.placeOrder(
                    BrokerOrderRequest(
                        idempotencyKey = signal.idempotencyKey,
                        symbol = signal.symbol,
                        direction = signal.direction,
                        lotSize = check.computedLotSize,
                        entryPrice = check.effectiveEntryPrice,
                        stopLoss = check.computedStopLoss,
                        takeProfit = check.computedTakeProfit,
                        strategyName = signal.strategyName,
                        reason = signal.reason,
                        accountId = account.accountId,
                        accountMode = AccountMode.DEMO,
                        orderType = OrderExecutionType.MARKET,
                        origin = if (isManualApprovalOverride) TradeOrigin.MANUAL else TradeOrigin.AUTO
                    )
                )
                repository.updateBrokerSignal(
                    signal.copy(
                        entryPrice = resp.executedPrice ?: check.effectiveEntryPrice,
                        stopLoss = check.computedStopLoss,
                        takeProfit = check.computedTakeProfit,
                        lotSize = check.computedLotSize,
                        approvalStatus = if (resp.isConfirmed) "EXECUTED" else "REJECTED",
                        brokerOrderId = resp.brokerOrderId,
                        brokerResponse = resp.message,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
                publishOrderFeedback(signal.symbol, signal.direction, resp)
                if (resp.isConfirmed) {
                    lastSignalTimestampByGroup[groupKey] = System.currentTimeMillis()
                    pushTradeEntryMarker(
                        symbol = signal.symbol,
                        direction = signal.direction,
                        price = resp.executedPrice ?: check.effectiveEntryPrice,
                        label = "${signal.direction} ${signal.strategyName.take(10)}",
                        strategyName = signal.strategyName
                    )
                    recordBotActivity("ORDER", signal.symbol, resp.message, "SUCCESS")
                } else {
                    recordBotActivity("ERROR", signal.symbol, resp.message, "ERROR")
                }
                refreshAccountSnapshot()
                return resp
            }
        }
    }

    private fun publishOrderFeedback(symbol: String, direction: String, response: BrokerOrderResponse) {
        _lastExecutionBanner.value = response.message
        _lastOrderFeedback.value = OrderExecutionFeedback(
            timestampEpochMs = response.timestampEpochMs,
            symbol = symbol,
            direction = direction,
            outcome = response.outcome,
            brokerOrderId = response.brokerOrderId,
            executedPrice = response.executedPrice,
            message = response.message
        )
    }
}
