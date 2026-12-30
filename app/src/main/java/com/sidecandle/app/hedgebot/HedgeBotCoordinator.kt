package com.sidecandle.app.hedgebot

import com.sidecandle.app.alerts.AlertRuntimeCoordinator
import com.sidecandle.app.broker.AutoTradingOrchestrator
import com.sidecandle.app.broker.BrokerOrderRequest
import com.sidecandle.app.broker.BrokerOrderResponse
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.broker.MarginCalculator
import com.sidecandle.app.broker.OrderExecutionType
import com.sidecandle.app.broker.TradeOrigin
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.HedgeBasketEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.marketdata.LiveQuoteTick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.round

class HedgeBotCoordinator(
    private val scope: CoroutineScope,
    private val store: HedgeBotPreferencesStore,
    private val repository: SideCandleRepository,
    private val orchestrator: AutoTradingOrchestrator,
    private val alertCoordinator: AlertRuntimeCoordinator,
    private val isLiveModeProvider: () -> Boolean,
    private val marginModeProvider: () -> BrokerAccountMarginMode = { BrokerAccountMarginMode.HEDGING },
    private val otherBotMagicProvider: () -> Set<Int> = { setOf(20260501) }
) {
    private val actionMutex = Mutex()
    private val inFlightLegIds = mutableSetOf<String>()
    private val _state = MutableStateFlow(HedgeBotRuntimeState())
    val state: StateFlow<HedgeBotRuntimeState> = _state.asStateFlow()

    private val tickFlow = MutableSharedFlow<Pair<String, LiveQuoteTick>>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    @Volatile
    private var cachedOpenPositions: List<BrokerPositionEntity> = emptyList()

    @Volatile
    private var cachedClosedPositions: List<BrokerPositionEntity> = emptyList()

    private val lastAutoHedgeAttemptMsByBasket = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val lastProfitLogMsByBasket = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val lastLoggedProfitSignatureByBasket = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile
    private var hasLiveOpenPositionsEmission = false

    @Volatile
    private var initialized = false

    private val basketSeqCounter = java.util.concurrent.atomic.AtomicInteger(1)
    private val isClosingTaskRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    private val closeController = HedgeBotCloseController(
        adapter = object : HedgeCycleBrokerAdapter {
            override suspend fun getOpenPositions(): List<BrokerPositionEntity> {
                val marks = orchestrator.liveMarksById.value
                return repository.getOpenBrokerPositionsSnapshot().map { pos ->
                    val mark = marks[pos.id]
                    if (mark != null) {
                        pos.copy(
                            currentPrice = mark.currentPrice,
                            floatingPnlUsd = mark.floatingPnlUsd,
                            updatedAtEpochMs = maxOf(pos.updatedAtEpochMs, mark.updatedAtEpochMs)
                        )
                    } else pos
                }
            }

            override suspend fun getClosedPositions(): List<BrokerPositionEntity> =
                repository.getClosedBrokerPositionsSnapshot()

            override suspend fun closeBasketLegs(
                basketId: String,
                magicNumber: Int,
                reasonLabel: String
            ): com.sidecandle.app.broker.BrokerEngine.BasketCloseExecutionReport =
                orchestrator.brokerEngine.closeBasketLegsVerified(
                    basketId = basketId,
                    reasonLabel = reasonLabel,
                    magicNumberFilter = magicNumber,
                    liveMarksById = orchestrator.liveMarksById.value
                )

            override suspend fun verifyRemainingOpenLegs(basketId: String, magicNumber: Int): Int {
                val remaining = orchestrator.brokerEngine.verifyBasketClosedOnBroker(
                    basketId = basketId,
                    magicNumberFilter = magicNumber
                )
                orchestrator.refreshAccountSnapshot()
                return remaining
            }

            override suspend fun persistCycleState(cycleState: HedgePersistedCycleState) {
                store.saveCycleState(cycleState)
            }

            override suspend fun onCycleCompleted(
                summary: HedgeCycleCompletionSummary,
                closedLegs: List<BrokerPositionEntity>
            ) {
                val leg1 = closedLegs.minByOrNull { it.openedAtEpochMs }
                val openedMs = closedLegs.minOfOrNull { it.openedAtEpochMs } ?: summary.completedAtEpochMs
                val closedMs = summary.completedAtEpochMs
                val manualCount = closedLegs.count { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
                val botCount = (closedLegs.size - manualCount).coerceAtLeast(0)
                val totalSwap = round(closedLegs.sumOf { it.swapUsd } * 100.0) / 100.0
                val totalComm = round(closedLegs.sumOf { it.commissionUsd } * 100.0) / 100.0
                val spreadEst = round(closedLegs.sumOf { leg ->
                    val q = orchestrator.brokerEngine.getLiveQuote(leg.symbol)
                    if (q != null) com.sidecandle.app.broker.ProfitLossCalculator.calculateSpreadCostUsd(leg.symbol, q.bid, q.ask, leg.lotSize) else 0.0
                } * 100.0) / 100.0

                val legsJson = JSONArray().apply {
                    closedLegs.sortedBy { it.openedAtEpochMs }.forEach { leg ->
                        put(
                            JSONObject().apply {
                                put("ticketId", leg.brokerOrderId)
                                put("origin", leg.origin)
                                put("magic", leg.magicNumber)
                                put("direction", leg.direction)
                                put("lot", leg.lotSize)
                                put("entry", leg.entryPrice)
                                put("pnl", leg.realizedPnlUsd ?: 0.0)
                            }
                        )
                    }
                }.toString()

                repository.saveHedgeBasket(
                    HedgeBasketEntity(
                        basketId = summary.basketId,
                        symbol = summary.symbol,
                        manualLegCount = manualCount,
                        botLegCount = botCount,
                        leg1TicketId = leg1?.brokerOrderId.orEmpty(),
                        leg1Direction = leg1?.direction.orEmpty(),
                        leg1EntryPrice = leg1?.entryPrice ?: 0.0,
                        leg1LotSize = leg1?.lotSize ?: 0.0,
                        totalSpreadUsd = spreadEst,
                        totalSwapUsd = totalSwap,
                        totalCommissionUsd = totalComm,
                        netPnlUsd = summary.finalRealizedPnlUsd,
                        closeReason = summary.closeReason,
                        closeByUsed = _state.value.config.closeByOffsetting && closedLegs.size >= 2,
                        legsSummaryJson = legsJson,
                        openedAtEpochMs = openedMs,
                        closedAtEpochMs = closedMs,
                        journalKey = "BASKET-${summary.basketId}"
                    )
                )

                // Auto-pause after basket close if configured (sync state immediately to prevent tick race)
                val autoPause = _state.value.config.autoPauseAfterClose
                if (autoPause != HedgeAutoPauseOption.OFF) {
                    val pausedCfg = _state.value.config.copy(
                        pauseUntilUtcMs = closedMs + autoPause.durationMs,
                        pauseDurationLabel = autoPause.label,
                        lastUpdatedEpochMs = closedMs
                    )
                    store.saveConfig(pausedCfg)
                    _state.update {
                        it.copy(
                            config = pausedCfg,
                            status = HedgeBotStatus.PAUSED,
                            lastEventMessage = "Auto-paused (${autoPause.label}) after basket close"
                        )
                    }
                }
            }

            override fun log(title: String, detail: String, isWarning: Boolean) {
                logAuditEvent(title, detail, if (isWarning) "WARNING" else "INFORMATION")
            }
        }
    )

    private fun applyCloseStateToUi(
        closeState: HedgeCloseState,
        closeReason: String?,
        statusMessage: String?,
        attempts: Int,
        remaining: Int,
        lastCompleted: HedgeCycleCompletionSummary?
    ) {
        _state.update { cur ->
            cur.copy(
                closeState = closeState,
                activeClosingBasketId = closeController.activeClosingBasketId,
                closeReason = closeReason,
                closeStatusMessage = statusMessage,
                closeAttempts = attempts,
                remainingOpenLegsToClose = remaining,
                lastCompletedCycle = lastCompleted,
                lastEventMessage = statusMessage ?: cur.lastEventMessage
            )
        }
    }

    fun start() {
        if (initialized) return
        initialized = true

        scope.launch {
            val savedConfig = store.configFlow.first()
            val savedPresets = store.presetsFlow.first()
            val savedCycleState = store.cycleStateFlow.first()
            val initialOpen = repository.getOpenBrokerPositionsSnapshot()
            val initialClosed = repository.getClosedBrokerPositionsSnapshot()
            cachedOpenPositions = initialOpen
            cachedClosedPositions = initialClosed
            _state.update {
                it.copy(
                    config = savedConfig,
                    presets = savedPresets,
                    status = HedgeBotEngine.resolveStatus(savedConfig, it.activeBasket)
                )
            }
            val needsResumeClose = closeController.restoreFromPersisted(
                persisted = savedCycleState,
                openPositions = initialOpen,
                config = savedConfig,
                onStateChanged = ::applyCloseStateToUi
            )
            recomputeRuntimeSnapshot()
            if (needsResumeClose) {
                val closingId = closeController.activeClosingBasketId
                if (!closingId.isNullOrBlank()) {
                    scheduleCloseBasket(
                        basketId = closingId,
                        closeReason = closeController.activeClosingReason ?: "TP",
                        netPnlUsd = _state.value.activeBaskets.firstOrNull { it.basketId == closingId }?.netBasketPnlUsd
                            ?: _state.value.activeBasket?.netBasketPnlUsd
                            ?: 0.0
                    )
                }
            }
        }

        // Keep activeBaskets, allTrackedLegs, chartOverlay, Auto-Detect Manual Orders, AND global profit monitoring
        // synced across ALL liveOpenPositions, closedBrokerPositions, config, and presets.
        scope.launch {
            combine(
                orchestrator.liveOpenPositions,
                repository.closedBrokerPositionsFlow,
                store.configFlow,
                store.presetsFlow
            ) { openPositions, closedPositions, cfg, presets ->
                Quad(openPositions, closedPositions, cfg, presets)
            }.collect { (openPositions, closedPositions, cfg, presets) ->
                hasLiveOpenPositionsEmission = true
                cachedOpenPositions = openPositions
                cachedClosedPositions = closedPositions
                val currencyInfo = resolveAccountCurrencyAndRate()
                val preferredId = closeController.activeClosingBasketId
                val marginMode = marginModeProvider()
                val quote = orchestrator.brokerEngine.getLiveQuote(cfg.symbol)
                val spreadPts = quote?.spreadPoints ?: 0.0
                val volSpec = resolveVolumeSpec(cfg.symbol)
                val allBaskets = HedgeBotEngine.buildAllActiveBaskets(
                    config = cfg,
                    openPositions = openPositions,
                    currentSpreadPoints = spreadPts,
                    referencePrice = quote?.lastPrice,
                    bid = quote?.bid,
                    ask = quote?.ask,
                    volumeSpec = volSpec,
                    closedPositions = closedPositions,
                    accountCurrency = currencyInfo.first,
                    currencyToUsdRate = currencyInfo.second,
                    includeAllSymbols = true,
                    quoteLookup = ::liveQuoteTripleForSymbol
                )
                val primaryBasket = preferredId?.let { pref -> allBaskets.firstOrNull { it.basketId == pref } }
                    ?: allBaskets.firstOrNull { InstrumentSymbolResolver.isSameInstrument(it.symbol, cfg.symbol) }
                    ?: allBaskets.firstOrNull()
                val allTrackedLegs = allBaskets
                    .flatMap { it.trackedLegs }
                    .sortedWith(compareBy({ it.openedAtEpochMs }, { it.ticketId }))
                val unattached = openPositions
                    .filter {
                        !it.executionStatus.equals("CLOSED", ignoreCase = true) &&
                            !it.executionStatus.equals("REJECTED", ignoreCase = true) &&
                            it.basketId.isNullOrBlank() &&
                            (it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0)
                    }
                    .sortedWith(compareBy({ it.openedAtEpochMs }, { it.brokerOrderId }, { it.id }))

                // Reset COMPLETED -> NORMAL when another open hedging group is still active
                if (primaryBasket != null && closeController.closeState == HedgeCloseState.COMPLETED &&
                    primaryBasket.basketId != closeController.lastCompletedCycle?.basketId
                ) {
                    closeController.resetForNewCycleIfCompleted(primaryBasket.basketId, ::applyCloseStateToUi)
                }

                val profitLog = primaryBasket?.let {
                    HedgeBotEngine.formatProfitLogSummary(it, cfg, closeController.closeState)
                }
                _state.update { cur ->
                    val status = HedgeBotEngine.resolveStatus(cfg, primaryBasket)
                    val dupWarn = if (cfg.magicNumber in otherBotMagicProvider()) {
                        "Magic #${cfg.magicNumber} matches another bot — change to avoid clashes."
                    } else null
                    cur.copy(
                        config = cfg,
                        presets = presets,
                        status = status,
                        activeBasket = primaryBasket,
                        activeBaskets = allBaskets,
                        allTrackedLegs = allTrackedLegs,
                        unattachedOpenPositions = unattached,
                        activeClosingBasketId = closeController.activeClosingBasketId,
                        marginMode = marginMode,
                        liveModeBlockedReason = if (isLiveModeProvider() && marginMode == BrokerAccountMarginMode.NETTING) {
                            "Netting Mode detected on connected account — opposite orders would close/reverse positions instead of hedging. Switch to a Hedging account to enable Live HedgeBot."
                        } else null,
                        duplicateMagicWarning = dupWarn,
                        chartOverlay = HedgeBotEngine.buildChartOverlay(cfg, primaryBasket),
                        lastProfitLogSummary = profitLog
                    )
                }

                // Monitor EVERY open hedging group independently for TP / MAX_LOSS (never only 1 group or 2 trades)
                for (grp in allBaskets) {
                    val grpCloseState = if (closeController.activeClosingBasketId == grp.basketId) {
                        closeController.closeState
                    } else {
                        HedgeCloseState.NORMAL
                    }
                    maybeLogProfitSnapshot(grp, cfg, grpCloseState)
                    val grpQuote = liveQuoteTripleForSymbol(grp.symbol)
                    val bid = grpQuote?.first ?: 0.0
                    val ask = grpQuote?.second ?: 0.0
                    val decision = HedgeBotEngine.evaluateBasketAction(
                        config = cfg,
                        basket = grp,
                        bid = bid,
                        ask = ask,
                        minLot = resolveVolumeSpec(grp.symbol).minLot,
                        closeState = grpCloseState
                    )
                    if (decision is HedgeBasketDecision.CloseBasket) {
                        scheduleCloseBasket(decision.basketId, decision.closeReason, decision.netPnlUsd)
                    }
                }

                // Auto-detect ALL unattached manual orders on the configured pair (never just firstOrNull,
                // never stopping once one basket exists, and keeping unrelated trades in separate groups).
                if (cfg.isEnabled &&
                    !closeController.closeState.isClosingOrVerifying &&
                    cfg.autoDetectManualOrder &&
                    cfg.manualOrderFilter != ManualOrderFilter.MANUAL_SELECT
                ) {
                    val candidates = unattached.filter { pos ->
                        pos.magicNumber == 0 &&
                            pos.origin.equals("MANUAL", ignoreCase = true) &&
                            InstrumentSymbolResolver.isSameInstrument(pos.symbol, cfg.symbol) &&
                            (cfg.manualOrderFilter != ManualOrderFilter.APP_ONLY ||
                                pos.strategyName.contains("Manual", ignoreCase = true) ||
                                pos.strategyName.contains("Hedge", ignoreCase = true))
                    }
                    for (candidate in candidates) {
                        attachExistingPosition(candidate, isAutoDetected = true, targetBasketId = null)
                    }
                }
            }
        }

        // Single conflated tick consumer to eliminate unbounded coroutine spawns and per-tick SQLite reads
        scope.launch {
            tickFlow.collect { (symbol, tick) ->
                processLivePriceTick(symbol, tick)
            }
        }

        // Dedicated retry watchdog for CLOSING_ALL / VERIFYING so closures keep retrying even if ticks pause
        scope.launch {
            while (true) {
                delay(2_000L)
                if (closeController.closeState.isClosingOrVerifying && !isClosingTaskRunning.get()) {
                    val closingId = closeController.activeClosingBasketId ?: continue
                    val pnl = _state.value.activeBaskets.firstOrNull { it.basketId == closingId }?.netBasketPnlUsd
                        ?: _state.value.activeBasket?.netBasketPnlUsd
                        ?: 0.0
                    scheduleCloseBasket(
                        basketId = closingId,
                        closeReason = closeController.activeClosingReason ?: "TP",
                        netPnlUsd = pnl
                    )
                }
            }
        }

        // Event-driven auto-resume watcher (zero idle polling when not paused)
        scope.launch {
            store.configFlow
                .map { it.pauseUntilUtcMs }
                .distinctUntilChanged()
                .collectLatest { until ->
                    if (until == null) return@collectLatest
                    val waitMs = (until - System.currentTimeMillis()).coerceAtLeast(0L)
                    if (waitMs > 0L) delay(waitMs)
                    actionMutex.withLock {
                        val cfg = _state.value.config
                        if (cfg.pauseUntilUtcMs == until) {
                            val resumed = cfg.copy(pauseUntilUtcMs = null, pauseDurationLabel = null)
                            store.saveConfig(resumed)
                            logAuditEvent(
                                title = "HedgeBot Auto-Resumed",
                                detail = "Pause countdown expired; HedgeBot resumed on ${resumed.symbol} (${resumed.timeframe}).",
                                alertType = "INFORMATION"
                            )
                            _state.update {
                                it.copy(
                                    config = resumed,
                                    status = HedgeBotEngine.resolveStatus(resumed, it.activeBasket),
                                    lastEventMessage = "Auto-resumed after pause"
                                )
                            }
                        }
                    }
                }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun liveQuoteTripleForSymbol(symbol: String): Triple<Double, Double, Double>? {
        val q = orchestrator.brokerEngine.getLiveQuote(symbol) ?: return null
        if (!q.bid.isFinite() || !q.ask.isFinite() || q.bid <= 0.0 || q.ask <= 0.0) return null
        val point = MarginCalculator.pointSize(symbol).coerceAtLeast(1e-6)
        val spreadPts = q.spreadPoints.takeIf { it > 0.0 } ?: ((q.ask - q.bid).coerceAtLeast(0.0) / point)
        return Triple(q.bid, q.ask, spreadPts)
    }

    private fun scheduleCloseBasket(basketId: String, closeReason: String, netPnlUsd: Double) {
        if (!isClosingTaskRunning.compareAndSet(false, true)) return
        scope.launch {
            try {
                executeCloseBasket(
                    basketId = basketId,
                    useCloseBy = _state.value.config.closeByOffsetting,
                    closeReason = closeReason,
                    netPnlAtTriggerUsd = netPnlUsd
                )
            } finally {
                isClosingTaskRunning.set(false)
            }
        }
    }

    fun onLivePriceTick(symbol: String, tick: LiveQuoteTick) {
        val cfg = _state.value.config
        val tracksSymbol = InstrumentSymbolResolver.isSameInstrument(symbol, cfg.symbol) ||
            _state.value.activeBaskets.any { InstrumentSymbolResolver.isSameInstrument(symbol, it.symbol) }
        if (!tracksSymbol) return
        if (!tick.bid.isFinite() || !tick.ask.isFinite() || tick.bid <= 0.0 || tick.ask <= 0.0) return
        tickFlow.tryEmit(symbol to tick)
    }

    private suspend fun processLivePriceTick(symbol: String, tick: LiveQuoteTick) {
        val cfg = _state.value.config
        val openPositions = if (hasLiveOpenPositionsEmission) {
            orchestrator.liveOpenPositions.value
        } else {
            cachedOpenPositions
        }
        val closedPositions = cachedClosedPositions
        val point = MarginCalculator.pointSize(symbol).coerceAtLeast(1e-6)
        val tickSpreadPts = ((tick.ask - tick.bid).coerceAtLeast(0.0)) / point
        val currencyInfo = resolveAccountCurrencyAndRate()
        val allBaskets = HedgeBotEngine.buildAllActiveBaskets(
            config = cfg,
            openPositions = openPositions,
            currentSpreadPoints = tickSpreadPts,
            referencePrice = tick.lastPrice.takeIf { it.isFinite() && it > 0.0 } ?: ((tick.bid + tick.ask) / 2.0),
            bid = tick.bid,
            ask = tick.ask,
            volumeSpec = resolveVolumeSpec(cfg.symbol),
            closedPositions = closedPositions,
            accountCurrency = currencyInfo.first,
            currencyToUsdRate = currencyInfo.second,
            includeAllSymbols = true,
            quoteLookup = { sym ->
                liveQuoteTripleForSymbol(sym) ?: if (InstrumentSymbolResolver.isSameInstrument(sym, symbol)) {
                    Triple(tick.bid, tick.ask, tickSpreadPts)
                } else null
            }
        )
        val preferredId = closeController.activeClosingBasketId
        val primaryBasket = preferredId?.let { pref -> allBaskets.firstOrNull { it.basketId == pref } }
            ?: allBaskets.firstOrNull { InstrumentSymbolResolver.isSameInstrument(it.symbol, cfg.symbol) }
            ?: allBaskets.firstOrNull()
        val allTrackedLegs = allBaskets
            .flatMap { it.trackedLegs }
            .sortedWith(compareBy({ it.openedAtEpochMs }, { it.ticketId }))
        val unattached = openPositions
            .filter {
                !it.executionStatus.equals("CLOSED", ignoreCase = true) &&
                    !it.executionStatus.equals("REJECTED", ignoreCase = true) &&
                    it.basketId.isNullOrBlank() &&
                    (it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0)
            }
            .sortedWith(compareBy({ it.openedAtEpochMs }, { it.brokerOrderId }, { it.id }))
        val status = HedgeBotEngine.resolveStatus(cfg, primaryBasket)
        val profitLog = primaryBasket?.let {
            HedgeBotEngine.formatProfitLogSummary(it, cfg, closeController.closeState)
        }
        _state.update {
            it.copy(
                status = status,
                activeBasket = primaryBasket,
                activeBaskets = allBaskets,
                allTrackedLegs = allTrackedLegs,
                unattachedOpenPositions = unattached,
                activeClosingBasketId = closeController.activeClosingBasketId,
                chartOverlay = HedgeBotEngine.buildChartOverlay(cfg, primaryBasket),
                lastProfitLogSummary = profitLog
            )
        }

        if (allBaskets.isEmpty()) return
        val now = System.currentTimeMillis()
        for (grp in allBaskets) {
            val grpCloseState = if (closeController.activeClosingBasketId == grp.basketId) {
                closeController.closeState
            } else {
                HedgeCloseState.NORMAL
            }
            maybeLogProfitSnapshot(grp, cfg, grpCloseState)
            val grpQuote = liveQuoteTripleForSymbol(grp.symbol)
                ?: if (InstrumentSymbolResolver.isSameInstrument(grp.symbol, symbol)) {
                    Triple(tick.bid, tick.ask, tickSpreadPts)
                } else null
            val bid = grpQuote?.first ?: 0.0
            val ask = grpQuote?.second ?: 0.0
            val grpVolSpec = resolveVolumeSpec(grp.symbol)
            val decision = HedgeBotEngine.evaluateBasketAction(
                config = cfg,
                basket = grp,
                bid = bid,
                ask = ask,
                nowEpochMs = now,
                minLot = grpVolSpec.minLot,
                closeState = grpCloseState
            )
            when (decision) {
                is HedgeBasketDecision.CloseBasket -> {
                    scheduleCloseBasket(
                        basketId = decision.basketId,
                        closeReason = decision.closeReason,
                        netPnlUsd = decision.netPnlUsd
                    )
                }
                is HedgeBasketDecision.OpenHedgeLeg -> {
                    if (closeController.shouldIgnoreHedgeSignal(decision.basketId)) continue
                    if (!cfg.isEnabled || status == HedgeBotStatus.PAUSED) continue
                    val lastAttempt = lastAutoHedgeAttemptMsByBasket[decision.basketId] ?: 0L
                    if (now - lastAttempt < 2_500L) continue
                    lastAutoHedgeAttemptMsByBasket[decision.basketId] = now
                    executeOpenHedgeLeg(decision)
                }
                is HedgeBasketDecision.Skip -> {
                    if (_state.value.lastEventMessage != decision.reason && !closeController.closeState.isClosingOrVerifying) {
                        _state.update { it.copy(lastEventMessage = decision.reason) }
                    }
                }
                HedgeBasketDecision.None -> Unit
            }
        }
    }

    suspend fun toggleEnabled(enable: Boolean): Boolean = actionMutex.withLock {
        val cur = _state.value
        val cfg = cur.config
        if (enable && isLiveModeProvider() && marginModeProvider() == BrokerAccountMarginMode.NETTING) {
            val reason = "Blocked: connected account is in Netting Mode. Opposite orders would close/reverse positions instead of hedging."
            _state.update { it.copy(liveModeBlockedReason = reason, lastEventMessage = reason) }
            logAuditEvent("HedgeBot Live Blocked", reason, "WARNING")
            return@withLock false
        }
        val updated = cfg.copy(
            isEnabled = enable,
            pauseUntilUtcMs = if (!enable) null else cfg.pauseUntilUtcMs,
            pauseDurationLabel = if (!enable) null else cfg.pauseDurationLabel,
            lastUpdatedEpochMs = System.currentTimeMillis()
        )
        store.saveConfig(updated)
        val statusText = if (enable) {
            if (cur.activeBasket != null) "ON (ACTIVE & MANAGING)" else "ON (WAITING FOR MANUAL ENTRY)"
        } else {
            "OFF (existing trades remain open)"
        }
        logAuditEvent(
            title = "HedgeBot Turned ${if (enable) "ON" else "OFF"}",
            detail = "Status → $statusText on ${updated.symbol} · ${updated.timeframe} (Magic #${updated.magicNumber}).",
            alertType = if (enable) "INFORMATION" else "WARNING"
        )
        _state.update {
            it.copy(
                config = updated,
                status = HedgeBotEngine.resolveStatus(updated, it.activeBasket),
                lastEventMessage = if (enable) {
                    if (it.activeBasket != null) "Managing active basket" else "Waiting for your first manual trade on ${updated.symbol}"
                } else "Stopped — open trades stay untouched"
            )
        }
        true
    }

    suspend fun pauseFor(durationMs: Long, label: String) = actionMutex.withLock {
        val now = System.currentTimeMillis()
        val updated = _state.value.config.copy(
            pauseUntilUtcMs = now + durationMs,
            pauseDurationLabel = label,
            lastUpdatedEpochMs = now
        )
        store.saveConfig(updated)
        logAuditEvent(
            title = "HedgeBot Paused ($label)",
            detail = "Paused new hedge legs for $label on ${updated.symbol}. Open positions remain untouched.",
            alertType = "WARNING"
        )
        _state.update {
            it.copy(
                config = updated,
                status = HedgeBotStatus.PAUSED,
                lastEventMessage = "Paused for $label"
            )
        }
    }

    suspend fun resumeNow(isAutoResume: Boolean = false) = actionMutex.withLock {
        val current = _state.value.config
        if (current.pauseUntilUtcMs == null) return@withLock
        val updated = current.copy(
            pauseUntilUtcMs = null,
            pauseDurationLabel = null,
            lastUpdatedEpochMs = System.currentTimeMillis()
        )
        store.saveConfig(updated)
        logAuditEvent(
            title = if (isAutoResume) "HedgeBot Auto-Resumed" else "HedgeBot Resumed",
            detail = if (isAutoResume) {
                "Pause countdown expired; HedgeBot resumed on ${updated.symbol} (${updated.timeframe})."
            } else {
                "Manually resumed on ${updated.symbol} (${updated.timeframe})."
            },
            alertType = "INFORMATION"
        )
        _state.update {
            it.copy(
                config = updated,
                status = HedgeBotEngine.resolveStatus(updated, it.activeBasket),
                lastEventMessage = if (isAutoResume) "Auto-resumed after pause" else "Resumed live hedge monitoring"
            )
        }
    }

    fun previewEditValidation(
        proposed: HedgeBotConfig,
        bypassRiskConfirm: Boolean = false,
        bypassThresholdConfirm: Boolean = false
    ): HedgeEditValidation {
        val cur = _state.value
        if (cur.closeState.isClosingOrVerifying && proposed.basketTpUsd != cur.config.basketTpUsd) {
            return HedgeEditValidation.Blocked(
                "Cannot change Profit Target while hedging cycle is ${cur.closeState.badgeLabel}."
            )
        }
        return HedgeBotEngine.validateSettingEdit(
            oldConfig = cur.config,
            proposed = proposed,
            activeBasket = cur.activeBasket,
            otherBotMagicNumbers = otherBotMagicProvider(),
            isLiveMode = isLiveModeProvider(),
            bypassRiskConfirm = bypassRiskConfirm,
            bypassThresholdConfirm = bypassThresholdConfirm
        )
    }

    suspend fun commitValidatedConfig(
        oldConfig: HedgeBotConfig,
        newConfig: HedgeBotConfig,
        summary: String,
        advisoryNote: String? = null
    ) {
        _state.update { it.copy(isApplyingSetting = true) }
        store.saveConfig(newConfig)
        logAuditEvent(
            title = "HedgeBot Setting Updated",
            detail = listOfNotNull(summary, advisoryNote).joinToString(" · "),
            alertType = "INFORMATION"
        )
        val toastText = if (!advisoryNote.isNullOrBlank()) "$summary ($advisoryNote)" else summary
        _state.update {
            it.copy(
                config = newConfig,
                status = HedgeBotEngine.resolveStatus(newConfig, it.activeBasket),
                chartOverlay = HedgeBotEngine.buildChartOverlay(newConfig, it.activeBasket),
                lastUndoConfig = oldConfig,
                lastSettingToast = toastText,
                isApplyingSetting = false
            )
        }
    }

    suspend fun undoLastSettingChange() {
        val prev = _state.value.lastUndoConfig ?: return
        val restored = prev.copy(lastUpdatedEpochMs = System.currentTimeMillis())
        store.saveConfig(restored)
        logAuditEvent(
            title = "HedgeBot Setting Reverted",
            detail = "Undid previous change back to ${restored.formatTriggerLabel()}, Max ${restored.formatMaxLegsLabel()} legs, TP $${String.format(Locale.US, "%.2f", restored.basketTpUsd)}.",
            alertType = "INFORMATION"
        )
        _state.update {
            it.copy(
                config = restored,
                status = HedgeBotEngine.resolveStatus(restored, it.activeBasket),
                chartOverlay = HedgeBotEngine.buildChartOverlay(restored, it.activeBasket),
                lastUndoConfig = null,
                lastSettingToast = "Reverted previous setting"
            )
        }
    }

    fun consumeSettingToast() {
        _state.update { it.copy(lastSettingToast = null) }
    }

    suspend fun saveNamedPreset(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val cfg = _state.value.config.copy(isEnabled = false, pauseUntilUtcMs = null, pauseDurationLabel = null)
        val preset = HedgeBotPreset(
            id = "preset_${System.currentTimeMillis()}",
            name = clean,
            config = cfg
        )
        val updated = listOf(preset) + _state.value.presets.filterNot { it.name.equals(clean, ignoreCase = true) }.take(11)
        store.savePresets(updated)
        _state.update { it.copy(presets = updated, lastSettingToast = "Saved preset \"$clean\"") }
        logAuditEvent("HedgeBot Preset Saved", "Saved preset '$clean' (${cfg.symbol} · ${cfg.formatTriggerLabel()}).", "INFORMATION")
        return true
    }

    suspend fun loadPreset(preset: HedgeBotPreset) {
        val cur = _state.value.config
        val merged = preset.config.copy(
            isEnabled = cur.isEnabled,
            pauseUntilUtcMs = cur.pauseUntilUtcMs,
            pauseDurationLabel = cur.pauseDurationLabel,
            symbol = if (_state.value.activeBasket != null) cur.symbol else preset.config.symbol,
            magicNumber = if (_state.value.activeBasket != null) cur.magicNumber else preset.config.magicNumber,
            lastUpdatedEpochMs = System.currentTimeMillis()
        )
        commitValidatedConfig(cur, merged, "Loaded preset \"${preset.name}\"")
    }

    suspend fun placeManualLeg1AndAttach(
        symbol: String,
        direction: String,
        lotSize: Double,
        stopLoss: Double?,
        takeProfit: Double?
    ): BrokerOrderResponse {
        if (closeController.closeState.isClosingOrVerifying) {
            val msg = "Blocked: cannot open a new hedging cycle while ${closeController.closeState.badgeLabel}."
            logAuditEvent("New Trade Blocked During Close-All", msg, "WARNING")
            return BrokerOrderResponse(
                outcome = com.sidecandle.app.broker.BrokerExecutionOutcome.REJECTED,
                idempotencyKey = "HB-BLOCK-${System.currentTimeMillis()}",
                message = msg
            )
        }
        val normSymbol = symbol.trim().uppercase(Locale.US)
        val volSpec = resolveVolumeSpec(normSymbol)
        val safeLot = HedgeBotEngine.snapLotToStep(
            rawLot = lotSize,
            step = volSpec.step,
            minLot = volSpec.minLot,
            maxLot = volSpec.maxLot
        )
        // Always assign a fresh unique group ID for a new manual Leg 1 so unrelated hedging groups never mix.
        val basketId = generateBasketId()

        val response = orchestrator.brokerEngine.placeOrder(
            BrokerOrderRequest(
                idempotencyKey = "HB-LEG-$basketId-L1",
                symbol = normSymbol,
                direction = direction.uppercase(Locale.US),
                lotSize = safeLot,
                entryPrice = 0.0,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                strategyName = "HedgeBot Manual Entry",
                reason = "Manual Leg 1 placed from HedgeBot",
                accountMode = if (isLiveModeProvider()) AccountMode.REAL else AccountMode.DEMO,
                comment = "HB $basketId-L1".take(31),
                orderType = OrderExecutionType.MARKET,
                origin = TradeOrigin.MANUAL,
                basketId = basketId,
                magicNumber = 0
            )
        )
        if (response.isConfirmed) {
            closeController.resetForNewCycleIfCompleted(basketId, ::applyCloseStateToUi)
            orchestrator.refreshAccountSnapshot()
            logAuditEvent(
                title = "Manual Entry Attached ($basketId)",
                detail = "Placed Leg 1 MANUAL $direction $normSymbol (${String.format(Locale.US, "%.2f", safeLot)} lot • #${response.brokerOrderId}). Magic #0.",
                alertType = direction.uppercase(Locale.US)
            )
            recomputeRuntimeSnapshot()
        }
        return response
    }

    suspend fun attachExistingPosition(
        position: BrokerPositionEntity,
        isAutoDetected: Boolean = false,
        targetBasketId: String? = null
    ) {
        actionMutex.withLock {
            if (closeController.closeState.isClosingOrVerifying) {
                logAuditEvent(
                    title = "Attach Blocked (Closing Active Cycle)",
                    detail = "Ignored attach request for #${position.brokerOrderId} while ${closeController.closeState.name}.",
                    alertType = "WARNING"
                )
                return@withLock
            }
            val latest = repository.getOpenBrokerPositionsSnapshot()
            cachedOpenPositions = latest
            val currentPos = latest.firstOrNull { it.id == position.id } ?: return@withLock
            if (!currentPos.basketId.isNullOrBlank()) return@withLock

            // Prefer explicit group, then parsed comment group tag, else a dedicated unique group ID
            // derived from the trade's ticket so separate original trades NEVER mix together.
            val parsedFromMeta = HedgeBotEngine.parseHedgeGroupComment(currentPos.strategyName)
                ?: HedgeBotEngine.parseHedgeGroupComment(currentPos.brokerResponse)
            val resolvedBasketId = targetBasketId?.trim()?.takeIf(String::isNotEmpty)
                ?: parsedFromMeta?.groupId
                ?: groupIdForStandaloneTrade(currentPos)
            val parsedIsBot = parsedFromMeta?.legNumber != null && parsedFromMeta.legNumber >= 2
            val resolvedOrigin = if (parsedIsBot) "BOT" else "MANUAL"
            val resolvedMagic = if (parsedIsBot) _state.value.config.magicNumber else 0

            orchestrator.brokerEngine.attachExistingPositionToBasket(
                positionId = currentPos.id,
                basketId = resolvedBasketId,
                origin = resolvedOrigin,
                magicNumber = resolvedMagic
            )
            closeController.resetForNewCycleIfCompleted(resolvedBasketId, ::applyCloseStateToUi)
            val tag = if (isAutoDetected) "Auto-Detected" else "Manually Attached"
            logAuditEvent(
                title = "Trade Linked ($tag)",
                detail = "Ticket #${currentPos.brokerOrderId} (${currentPos.direction} ${String.format(Locale.US, "%.2f", currentPos.lotSize)} lot ${currentPos.symbol}) linked to group $resolvedBasketId ($resolvedOrigin · Magic #$resolvedMagic).",
                alertType = "INFORMATION"
            )
            _state.update { it.copy(lastEventMessage = "Linked #${currentPos.brokerOrderId} → Group $resolvedBasketId") }
            recomputeRuntimeSnapshot()
        }
    }

    private suspend fun executeOpenHedgeLeg(decision: HedgeBasketDecision.OpenHedgeLeg) {
        actionMutex.withLock {
            // HARD SAFETY GATE: Never open new hedging legs while closing or verifying!
            if (closeController.shouldIgnoreHedgeSignal(decision.basketId)) {
                logAuditEvent(
                    title = "Hedge Signal Ignored (${closeController.closeState.name})",
                    detail = "Ignored Leg ${decision.legNumber} (${decision.uniqueLegId}) because cycle ${decision.basketId} is closing/verifying.",
                    alertType = "INFORMATION"
                )
                return@withLock
            }

            val cfg = _state.value.config
            if (!cfg.isEnabled) return@withLock
            val uniqueLegId = decision.uniqueLegId
            val deterministicIdemKey = "HB-LEG-$uniqueLegId"
            if (uniqueLegId in inFlightLegIds) return@withLock

            // Re-verify fresh open+closed positions & profit target BEFORE opening any new leg
            val marks = orchestrator.liveMarksById.value
            val freshOpenPositions = repository.getOpenBrokerPositionsSnapshot().map { pos ->
                val mark = marks[pos.id]
                if (mark != null) {
                    pos.copy(
                        currentPrice = mark.currentPrice,
                        floatingPnlUsd = mark.floatingPnlUsd,
                        updatedAtEpochMs = maxOf(pos.updatedAtEpochMs, mark.updatedAtEpochMs)
                    )
                } else pos
            }
            val freshClosedPositions = repository.getClosedBrokerPositionsSnapshot()
            cachedOpenPositions = freshOpenPositions
            cachedClosedPositions = freshClosedPositions
            val basketLegs = freshOpenPositions.filter {
                it.basketId == decision.basketId && HedgeBotEngine.isCycleLegForBot(it, cfg.magicNumber, symbolFilter = null)
            }
            if (basketLegs.isEmpty()) return@withLock

            val liveQuote = liveQuoteTripleForSymbol(decision.symbol)
            val currencyInfo = resolveAccountCurrencyAndRate()
            val freshBasket = HedgeBotEngine.buildAllActiveBaskets(
                config = cfg,
                openPositions = freshOpenPositions,
                currentSpreadPoints = liveQuote?.third ?: 0.0,
                bid = liveQuote?.first,
                ask = liveQuote?.second,
                volumeSpec = resolveVolumeSpec(decision.symbol),
                closedPositions = freshClosedPositions,
                accountCurrency = currencyInfo.first,
                currencyToUsdRate = currencyInfo.second,
                includeAllSymbols = true,
                quoteLookup = ::liveQuoteTripleForSymbol
            ).firstOrNull { it.basketId == decision.basketId } ?: return@withLock

            if (cfg.basketTpUsd > 0.0 && freshBasket.netBasketPnlUsd + 1e-9 >= cfg.basketTpUsd) {
                logAuditEvent(
                    title = "Hedge Leg Cancelled — Target Profit Hit",
                    detail = "Blocked Leg ${decision.legNumber} because combined net profit (${HedgeBotEngine.formatSignedUsd(freshBasket.netBasketPnlUsd)}) >= target ($${String.format(Locale.US, "%.2f", cfg.basketTpUsd)}).",
                    alertType = "INFORMATION"
                )
                scheduleCloseBasket(decision.basketId, "TP", freshBasket.netBasketPnlUsd)
                return@withLock
            }

            if (basketLegs.size >= cfg.effectiveMaxLegs) return@withLock
            if (cfg.maxOpenPositions > 0 && freshOpenPositions.size >= cfg.maxOpenPositions) {
                val msg = "Blocked Leg ${decision.legNumber}: max open positions (${cfg.maxOpenPositions}) reached."
                _state.update { it.copy(lastEventMessage = msg) }
                logAuditEvent("Hedge Leg Blocked", msg, "WARNING")
                return@withLock
            }
            val expectedNextLeg = maxOf(freshBasket.currentMaxLegNumber, freshBasket.currentLegNumber, freshBasket.totalLegs) + 1
            val alreadyExists = basketLegs.any {
                it.idempotencyKey == deterministicIdemKey ||
                    it.brokerResponse.contains(uniqueLegId, ignoreCase = true) ||
                    it.strategyName.contains(uniqueLegId, ignoreCase = true)
            } || expectedNextLeg != decision.legNumber
            if (alreadyExists) return@withLock

            // Verify broker account hedging rules & free margin before opening the leg
            if (isLiveModeProvider() && marginModeProvider() == BrokerAccountMarginMode.NETTING) {
                val msg = "Blocked Leg ${decision.legNumber}: connected account is in Netting Mode."
                _state.update { it.copy(lastEventMessage = msg) }
                logAuditEvent("Hedge Leg Blocked", msg, "WARNING")
                return@withLock
            }

            val volSpec = resolveVolumeSpec(decision.symbol)
            val normalizedLot = HedgeBotEngine.snapLotToStep(
                rawLot = decision.lotSize,
                step = volSpec.step,
                minLot = volSpec.minLot,
                maxLot = volSpec.maxLot
            )
            val account = orchestrator.accountSnapshot.value
            if (account.connected && account.freeMargin > 0.0) {
                val requiredMargin = MarginCalculator.requiredMarginUsd(
                    symbol = decision.symbol,
                    price = decision.triggerPrice.coerceAtLeast(0.01),
                    lotSize = normalizedLot,
                    leverage = account.leverage.coerceAtLeast(1)
                )
                if (account.freeMargin < requiredMargin) {
                    val msg = "Insufficient free margin for Leg ${decision.legNumber} ($normalizedLot lot): need $${String.format(Locale.US, "%.2f", requiredMargin)}, free $${String.format(Locale.US, "%.2f", account.freeMargin)}."
                    _state.update { it.copy(lastEventMessage = msg) }
                    logAuditEvent("Hedge Margin Guard", msg, "WARNING")
                    return@withLock
                }
            }

            inFlightLegIds.add(uniqueLegId)
            try {
                val response = orchestrator.brokerEngine.placeOrder(
                    BrokerOrderRequest(
                        idempotencyKey = deterministicIdemKey,
                        symbol = decision.symbol,
                        direction = decision.direction,
                        lotSize = normalizedLot,
                        entryPrice = 0.0,
                        stopLoss = null,
                        takeProfit = null,
                        strategyName = HedgeBotDefaults.BOT_NAME,
                        reason = decision.reason,
                        accountMode = if (isLiveModeProvider()) AccountMode.REAL else AccountMode.DEMO,
                        comment = "HB $uniqueLegId".take(31),
                        orderType = OrderExecutionType.MARKET,
                        origin = TradeOrigin.AUTO,
                        basketId = decision.basketId,
                        magicNumber = cfg.magicNumber
                    )
                )
                if (response.isConfirmed) {
                    orchestrator.refreshAccountSnapshot()
                    logAuditEvent(
                        title = "Auto-Hedge Leg ${decision.legNumber} (${decision.direction})",
                        detail = "${decision.reason} · Placed ${String.format(Locale.US, "%.2f", normalizedLot)} lot #${response.brokerOrderId} (Magic #${cfg.magicNumber}).",
                        alertType = decision.direction
                    )
                    _state.update {
                        it.copy(lastEventMessage = "Opened Leg ${decision.legNumber} ${decision.direction} ${String.format(Locale.US, "%.2f", normalizedLot)} lot @ ${String.format(Locale.US, "%.2f", response.executedPrice ?: decision.triggerPrice)}")
                    }
                } else {
                    logAuditEvent(
                        title = "Hedge Leg ${decision.legNumber} Rejected",
                        detail = response.message,
                        alertType = "WARNING"
                    )
                }
            } finally {
                inFlightLegIds.remove(uniqueLegId)
            }
        }
    }

    suspend fun executeCloseBasket(
        basketId: String,
        @Suppress("UNUSED_PARAMETER") useCloseBy: Boolean = _state.value.config.closeByOffsetting,
        closeReason: String = "EMERGENCY",
        netPnlAtTriggerUsd: Double = _state.value.activeBaskets.firstOrNull { it.basketId == basketId }?.netBasketPnlUsd
            ?: _state.value.activeBasket?.netBasketPnlUsd
            ?: 0.0
    ): Pair<Int, Double> = actionMutex.withLock {
        val cfg = _state.value.config
        val result = closeController.executeCloseCycle(
            basketId = basketId,
            config = cfg,
            closeReason = closeReason,
            netPnlAtTriggerUsd = netPnlAtTriggerUsd,
            onStateChanged = ::applyCloseStateToUi
        )
        recomputeRuntimeSnapshot()
        result.closedLegsCount to result.finalRealizedPnlUsd
    }

    private suspend fun recomputeRuntimeSnapshot() {
        val cfg = _state.value.config
        val liveMarks = orchestrator.liveMarksById.value
        val openPositions = repository.getOpenBrokerPositionsSnapshot().map { pos ->
            val mark = liveMarks[pos.id]
            if (mark != null) {
                pos.copy(
                    currentPrice = mark.currentPrice,
                    floatingPnlUsd = mark.floatingPnlUsd,
                    updatedAtEpochMs = maxOf(pos.updatedAtEpochMs, mark.updatedAtEpochMs)
                )
            } else {
                pos
            }
        }
        val closedPositions = repository.getClosedBrokerPositionsSnapshot()
        cachedOpenPositions = openPositions
        cachedClosedPositions = closedPositions
        val quote = orchestrator.brokerEngine.getLiveQuote(cfg.symbol)
        val spreadPts = quote?.spreadPoints ?: 0.0
        val volSpec = resolveVolumeSpec(cfg.symbol)
        val currencyInfo = resolveAccountCurrencyAndRate()
        val allBaskets = HedgeBotEngine.buildAllActiveBaskets(
            config = cfg,
            openPositions = openPositions,
            currentSpreadPoints = spreadPts,
            referencePrice = quote?.lastPrice,
            bid = quote?.bid,
            ask = quote?.ask,
            volumeSpec = volSpec,
            closedPositions = closedPositions,
            accountCurrency = currencyInfo.first,
            currencyToUsdRate = currencyInfo.second,
            includeAllSymbols = true,
            quoteLookup = ::liveQuoteTripleForSymbol
        )
        val preferredId = closeController.activeClosingBasketId
        val primaryBasket = preferredId?.let { pref -> allBaskets.firstOrNull { it.basketId == pref } }
            ?: allBaskets.firstOrNull { InstrumentSymbolResolver.isSameInstrument(it.symbol, cfg.symbol) }
            ?: allBaskets.firstOrNull()
        val allTrackedLegs = allBaskets
            .flatMap { it.trackedLegs }
            .sortedWith(compareBy({ it.openedAtEpochMs }, { it.ticketId }))
        val unattached = openPositions
            .filter {
                !it.executionStatus.equals("CLOSED", ignoreCase = true) &&
                    !it.executionStatus.equals("REJECTED", ignoreCase = true) &&
                    it.basketId.isNullOrBlank() &&
                    (it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0)
            }
            .sortedWith(compareBy({ it.openedAtEpochMs }, { it.brokerOrderId }, { it.id }))
        val profitLog = primaryBasket?.let {
            HedgeBotEngine.formatProfitLogSummary(it, cfg, closeController.closeState)
        }
        _state.update {
            it.copy(
                activeBasket = primaryBasket,
                activeBaskets = allBaskets,
                allTrackedLegs = allTrackedLegs,
                unattachedOpenPositions = unattached,
                status = HedgeBotEngine.resolveStatus(cfg, primaryBasket),
                chartOverlay = HedgeBotEngine.buildChartOverlay(cfg, primaryBasket),
                closeState = closeController.closeState,
                activeClosingBasketId = closeController.activeClosingBasketId,
                closeReason = closeController.activeClosingReason,
                closeStatusMessage = closeController.lastStatusMessage ?: it.closeStatusMessage,
                closeAttempts = closeController.closeAttempts,
                remainingOpenLegsToClose = closeController.remainingOpenLegsToClose,
                lastCompletedCycle = closeController.lastCompletedCycle,
                lastProfitLogSummary = profitLog
            )
        }
    }

    private fun resolveAccountCurrencyAndRate(): Pair<String, Double> {
        val repo = orchestrator.brokerEngine.exnessRepositoryProvider()
        val currency = repo?.state?.value?.accountInfo?.currency
            ?.trim()
            ?.uppercase(Locale.US)
            ?.ifBlank { "USD" }
            ?: orchestrator.accountSnapshot.value.currency.ifBlank { "USD" }
        val rate = HedgeBotEngine.resolveAccountCurrencyToUsdRate(currency) { pair ->
            orchestrator.brokerEngine.getLiveQuote(pair)?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
        }
        return currency to rate
    }

    private fun maybeLogProfitSnapshot(
        basket: HedgeActiveBasket,
        cfg: HedgeBotConfig,
        closeState: HedgeCloseState
    ) {
        val now = System.currentTimeMillis()
        val sig = "${basket.basketId}|${basket.totalLegs}|${closeState.name}|${String.format(Locale.US, "%.2f", basket.netBasketPnlUsd)}|${String.format(Locale.US, "%.2f", cfg.basketTpUsd)}"
        val lastSig = lastLoggedProfitSignatureByBasket[basket.basketId]
        val lastLogMs = lastProfitLogMsByBasket[basket.basketId] ?: 0L
        if (sig == lastSig && now - lastLogMs < 10_000L) return
        if (now - lastLogMs < 2_000L && closeState == HedgeCloseState.NORMAL && basket.netBasketPnlUsd < cfg.basketTpUsd) {
            return
        }
        lastProfitLogMsByBasket[basket.basketId] = now
        lastLoggedProfitSignatureByBasket[basket.basketId] = sig
        val line = HedgeBotEngine.formatProfitLogSummary(basket, cfg, closeState)
        runCatching { android.util.Log.i("HedgeBotProfit", line) }
        if (basket.netBasketPnlUsd >= cfg.basketTpUsd && closeState == HedgeCloseState.NORMAL) {
            logAuditEvent(
                title = "Combined Profit Check (${basket.basketId})",
                detail = line,
                alertType = "INFORMATION"
            )
        }
    }

    private fun resolveVolumeSpec(symbol: String): BrokerVolumeSpec {
        val quote = orchestrator.brokerEngine.getLiveQuote(symbol)
        return BrokerVolumeSpec(
            minLot = quote?.minVolume?.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.MIN_LOT,
            maxLot = quote?.maxVolume?.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING,
            step = quote?.volumeStep?.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.LOT_STEP
        )
    }

    private fun resolveCurrentSpreadPoints(symbol: String): Double {
        val quote = orchestrator.brokerEngine.getLiveQuote(symbol) ?: return 0.0
        return quote.spreadPoints
    }

    private fun groupIdForStandaloneTrade(pos: BrokerPositionEntity): String {
        val digits = pos.brokerOrderId.filter { it.isLetterOrDigit() }.takeLast(10)
        return if (digits.isNotBlank()) "HB-$digits" else generateBasketId()
    }

    private fun generateBasketId(): String {
        val suffix = (System.currentTimeMillis() % 1_000_000L).toString().padStart(6, '0')
        val seq = basketSeqCounter.getAndIncrement()
        return "HB-$suffix$seq"
    }

    private fun logAuditEvent(title: String, detail: String, alertType: String) {
        val cfg = _state.value.config
        runCatching {
            alertCoordinator.onBotLifecycleAuditEvent(
                botName = HedgeBotDefaults.BOT_NAME,
                actionLabel = title,
                reason = detail,
                instrument = cfg.symbol,
                timeframe = cfg.timeframe,
                isWarning = alertType.equals("WARNING", ignoreCase = true)
            )
        }
    }
}
