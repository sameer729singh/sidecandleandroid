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

    val livePositionMarkTracker = LivePositionMarkTracker(throttleScope = scope)
    val liveOpenPositions: StateFlow<List<BrokerPositionEntity>> = livePositionMarkTracker.livePositions
    val liveMarksById: StateFlow<Map<Long, LivePositionMark>> = livePositionMarkTracker.uiMarksById

    private val _liveEquityOverlay = MutableStateFlow<LiveEquityOverlay?>(null)
    val liveEquityOverlay: StateFlow<LiveEquityOverlay?> = _liveEquityOverlay.asStateFlow()

    private val _pendingClosingIds = MutableStateFlow<Set<Long>>(emptySet())
    val pendingClosingIds: StateFlow<Set<Long>> = _pendingClosingIds.asStateFlow()

    private val _pendingOrderSide = MutableStateFlow<String?>(null)
    val pendingOrderSide: StateFlow<String?> = _pendingOrderSide.asStateFlow()

    @Volatile
    private var latestExnessSnapshot: BrokerAccountSnapshot = BrokerAccountSnapshot()

    private val _accountSnapshot = MutableStateFlow(BrokerAccountSnapshot())
    val accountSnapshot: StateFlow<BrokerAccountSnapshot> = _accountSnapshot.asStateFlow()

    // Updates ONLY on connection/balance/margin/leverage/open-count changes (never on hot P&L ticks).
    private val _liveBaseAccountSnapshot = MutableStateFlow(BrokerAccountSnapshot())
    val liveBaseAccountSnapshot: StateFlow<BrokerAccountSnapshot> = _liveBaseAccountSnapshot.asStateFlow()

    // Updates ONLY when position metadata changes (id, symbol, direction, lots, entry, SL/TP, strategy, basketId).
    private val _positionMetadataList = MutableStateFlow<List<BrokerPositionEntity>>(emptyList())
    val positionMetadataList: StateFlow<List<BrokerPositionEntity>> = _positionMetadataList.asStateFlow()

    @Volatile
    private var lastBaseAccountKey: String = ""

    @Volatile
    private var lastPositionMetaKey: String = ""

    @Volatile
    private var lastReconcileSignature: String = ""

    private val _pendingOrders = MutableStateFlow<List<BrokerPendingOrder>>(emptyList())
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

    private val _nextBotAction = MutableStateFlow("Connect Exness API in Settings to execute trades")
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
        scope.launch {
            repository.openBrokerPositionsFlow.collect { openList ->
                val metaKey = buildPositionMetaKey(openList)
                if (metaKey != lastPositionMetaKey) {
                    lastPositionMetaKey = metaKey
                    _positionMetadataList.value = openList
                }
                livePositionMarkTracker.syncBasePositions(openList)
                brokerEngine.exnessRepositoryProvider()?.coordinator?.updateTrackedOpenSymbols(
                    openList.map { it.symbol }.toSet()
                )
                refreshMarksInternal(symbolFilter = null, overrideChartTick = null)
            }
        }
        scope.launch(Dispatchers.Default) {
            livePositionMarkTracker.livePositions.collect { marked ->
                _liveEquityOverlay.value = livePositionMarkTracker.computeEquityOverlay(latestExnessSnapshot, marked)
                _accountSnapshot.value = livePositionMarkTracker.applyLiveEquity(latestExnessSnapshot, marked)
            }
        }
    }

    private fun buildPositionMetaKey(list: List<BrokerPositionEntity>): String {
        if (list.isEmpty()) return ""
        val sb = StringBuilder(list.size * 72)
        for (p in list) {
            sb.append(p.id).append('|')
                .append(p.brokerOrderId).append('|')
                .append(p.symbol).append('|')
                .append(p.direction).append('|')
                .append(p.lotSize).append('|')
                .append(p.entryPrice).append('|')
                .append(p.stopLoss).append('|')
                .append(p.takeProfit).append('|')
                .append(p.swapUsd).append('|')
                .append(p.commissionUsd).append('|')
                .append(p.origin).append('|')
                .append(p.magicNumber).append('|')
                .append(p.executionStatus).append('|')
                .append(p.basketId).append('|')
                .append(p.strategyName).append(';')
        }
        return sb.toString()
    }

    private fun emitBaseAccountIfChanged(base: BrokerAccountSnapshot) {
        val key = "${base.connected}|${base.accountId}|${base.executionMode}|${base.accountMode}|${base.balance}|${base.usedMargin}|${base.leverage}|${base.openPositionsCount}|${base.pendingOrdersCount}|${base.lastOrderSyncError.orEmpty()}"
        if (key != lastBaseAccountKey) {
            lastBaseAccountKey = key
            _liveBaseAccountSnapshot.value = base
        }
    }

    private fun mapPendingOrders(exState: com.sidecandle.app.exnessapi.ExnessApiUiState?): List<BrokerPendingOrder> =
        if (exState != null) {
            com.sidecandle.app.exnessapi.ExnessOrderMapper.toBrokerPendingOrders(
                orders = exState.activeOrders,
                fallbackTimestampMs = exState.lastOrderSyncMs.takeIf { it > 0L }
                    ?: exState.lastSyncMs.takeIf { it > 0L }
                    ?: System.currentTimeMillis()
            ).distinctBy { it.orderId }
        } else {
            brokerEngine.pendingOrderManager.listPending().distinctBy { it.orderId }
        }

    private fun buildReconcileSignature(exState: com.sidecandle.app.exnessapi.ExnessApiUiState): String {
        val posSig = exState.openPositions.joinToString(",") { p ->
            "${p.positionId}:${p.instrument}:${p.direction}:${p.volume}:${p.openPrice}:${p.stopLossPrice}:${p.takeProfitPrice}:${p.swap}:${p.commission}:${p.state}"
        }
        val ordSig = exState.activeOrders.joinToString(",") { o ->
            "${o.orderId}:${o.positionId}:${o.orderType}:${o.side}:${o.volume}:${o.price}:${o.stopLossPrice}:${o.takeProfitPrice}:${o.state}"
        }
        return "${exState.isConnected}|${exState.exnessAuthenticated}|${exState.accountId}|${exState.accountMode}|${exState.lastOrderSyncMs}|$posSig|$ordSig|${exState.dealsHistory.size}|${exState.lastOrderSyncError.orEmpty()}"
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

    suspend fun refreshAccountSnapshot(forceDeals: Boolean = true): BrokerAccountSnapshot {
        _isSyncingBroker.value = true
        return try {
            val exnessRepo = brokerEngine.exnessRepositoryProvider()
            if (exnessRepo != null && exnessRepo.isTradingReady) {
                exnessRepo.refreshBalance()
                if (forceDeals) {
                    exnessRepo.refreshDeals()
                }
                brokerEngine.reconcileWithExnessState(exnessRepo.state.value)
            }
            val instruments = repository.getMarketInstrumentsSnapshot().map { it.symbol }.ifEmpty {
                BrokerAccountSnapshot.DEFAULT_INSTRUMENTS
            }
            val snap = brokerEngine.getAccountSnapshot(instruments)
            latestExnessSnapshot = snap
            emitBaseAccountIfChanged(snap)
            val marked = livePositionMarkTracker.livePositions.value
            _liveEquityOverlay.value = livePositionMarkTracker.computeEquityOverlay(snap, marked)
            _accountSnapshot.value = livePositionMarkTracker.applyLiveEquity(snap, marked)
            _pendingOrders.value = mapPendingOrders(exnessRepo?.state?.value)
            _accountSnapshot.value
        } finally {
            _isSyncingBroker.value = false
        }
    }

    fun attachExnessRepository(repo: com.sidecandle.app.exnessapi.ExnessTradingRepository) {
        brokerEngine.exnessRepositoryProvider = { repo }
        scope.launch {
            repo.state.collect { exState ->
                val syncSig = buildReconcileSignature(exState)
                val orderStateChanged = syncSig != lastReconcileSignature
                if (orderStateChanged) {
                    lastReconcileSignature = syncSig
                    if (exState.isConnected && exState.exnessAuthenticated && exState.lastSyncMs > 0L) {
                        runCatching { brokerEngine.reconcileWithExnessState(exState) }
                    }
                    _pendingOrders.value = mapPendingOrders(exState)
                }
                val base = brokerEngine.accountManager.updateFromExness(exState)
                val prevKey = lastBaseAccountKey
                latestExnessSnapshot = base
                emitBaseAccountIfChanged(base)
                if (lastBaseAccountKey != prevKey) {
                    val marked = livePositionMarkTracker.livePositions.value
                    _liveEquityOverlay.value = livePositionMarkTracker.computeEquityOverlay(base, marked)
                    _accountSnapshot.value = livePositionMarkTracker.applyLiveEquity(base, marked)
                }
            }
        }
        scope.launch(Dispatchers.Default) {
            repo.coordinator.liveQuotes.collect {
                refreshMarksInternal(symbolFilter = null, overrideChartTick = null)
            }
        }
    }

    fun updateActiveChartSymbol(symbol: String) {
        brokerEngine.exnessRepositoryProvider()?.coordinator?.updateActiveChartSymbol(symbol)
    }

    suspend fun <T> withPendingOrderSide(side: String, block: suspend () -> T): T {
        _pendingOrderSide.value = side.uppercase(Locale.US)
        return try {
            block()
        } finally {
            _pendingOrderSide.value = null
        }
    }

    fun getAccountBalanceUsd(): Double =
        brokerEngine.exnessRepositoryProvider()?.state?.value?.accountState?.balanceDouble
            ?: brokerEngine.accountManager.getBalanceUsd()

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
     * Marks ALL open positions (including "HedgeBot Manual Entry") immediately in memory
     * using Exness quotes first and live chart ticks as fallback, and flushes throttled
     * updates to Room. Display-only: never executes simulated fills or local SL/TP closes.
     */
    fun onMarketPriceTick(symbol: String, tick: LiveQuoteTick) {
        val norm = InstrumentSymbolResolver.normalize(symbol)
        if (!tick.bid.isFinite() || !tick.ask.isFinite() || tick.bid <= 0.0 || tick.ask <= 0.0) return
        val due = refreshMarksInternal(
            symbolFilter = norm,
            overrideChartTick = norm to tick
        )
        if (due.isNotEmpty()) {
            scope.launch {
                due.forEach { pos ->
                    runCatching {
                        repository.updateBrokerPositionMark(pos.id, pos.currentPrice, pos.floatingPnlUsd)
                    }
                }
            }
        }
    }

    private fun refreshMarksInternal(
        symbolFilter: String?,
        overrideChartTick: Pair<String, LiveQuoteTick>?
    ): List<BrokerPositionEntity> {
        val exnessRepo = brokerEngine.exnessRepositoryProvider()
        val due = livePositionMarkTracker.applyLiveQuotes(
            exnessQuoteProvider = { sym -> exnessRepo?.quoteFor(sym) },
            chartTickProvider = { sym ->
                if (overrideChartTick != null && InstrumentSymbolResolver.isSameInstrument(sym, overrideChartTick.first)) {
                    overrideChartTick.second
                } else {
                    liveQuoteLookup(sym)
                }
            },
            symbolFilter = symbolFilter
        )
        if (due.isNotEmpty() && symbolFilter == null) {
            scope.launch {
                due.forEach { pos ->
                    runCatching {
                        repository.updateBrokerPositionMark(pos.id, pos.currentPrice, pos.floatingPnlUsd)
                    }
                }
            }
        }
        val liveList = livePositionMarkTracker.livePositions.value
        _liveEquityOverlay.value = livePositionMarkTracker.computeEquityOverlay(latestExnessSnapshot, liveList)
        _accountSnapshot.value = livePositionMarkTracker.applyLiveEquity(latestExnessSnapshot, liveList)
        return due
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
        _pendingOrderSide.value = dir
        val response = try {
            brokerEngine.placeOrder(req)
        } finally {
            _pendingOrderSide.value = null
        }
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
        _pendingClosingIds.update { it + positionId }
        val result = try {
            brokerEngine.closePosition(positionId)
        } finally {
            _pendingClosingIds.update { it - positionId }
        }
        if (result.success) {
            _lastExecutionBanner.value = result.message
            recordBotActivity("ORDER", "CLOSE", result.message, "SUCCESS")
            repository.appendLog(LogLevel.INFO, "BROKER", result.message)
            refreshAccountSnapshot()
        } else {
            _lastExecutionBanner.value = result.message
        }
        return result
    }

    suspend fun partialClosePosition(positionId: Long, closeVolume: Double): BrokerCloseResult {
        _pendingClosingIds.update { it + positionId }
        val result = try {
            brokerEngine.partialClosePosition(positionId, closeVolume)
        } finally {
            _pendingClosingIds.update { it - positionId }
        }
        if (result.success) {
            _lastExecutionBanner.value = result.message
            recordBotActivity("ORDER", "PARTIAL_CLOSE", result.message, "SUCCESS")
            repository.appendLog(LogLevel.INFO, "BROKER", result.message)
            refreshAccountSnapshot()
        } else {
            _lastExecutionBanner.value = result.message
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
        brokerEngine.exnessRepositoryProvider()?.stopAutoTrading("Emergency Stop triggered by user.")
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
                    "Validating & routing directly to Exness API"
                cfg.executionMode == AutoTradingExecutionMode.MANUAL_APPROVAL ->
                    "Waiting for manual approval"
                else -> "Alert Only mode"
            }
        )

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
