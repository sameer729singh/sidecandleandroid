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
    private var lastAutoHedgeAttemptMs = 0L

    @Volatile
    private var initialized = false

    fun start() {
        if (initialized) return
        initialized = true

        scope.launch {
            val savedConfig = store.configFlow.first()
            val savedPresets = store.presetsFlow.first()
            _state.update {
                it.copy(
                    config = savedConfig,
                    presets = savedPresets,
                    status = HedgeBotEngine.resolveStatus(savedConfig, it.activeBasket)
                )
            }
            recomputeRuntimeSnapshot()
        }

        // Keep activeBasket, chartOverlay, and Auto-Detect Manual Leg 1 synced with open Room positions
        scope.launch {
            combine(
                orchestrator.liveOpenPositions,
                store.configFlow,
                store.presetsFlow
            ) { openPositions, cfg, presets ->
                Triple(openPositions, cfg, presets)
            }.collect { (openPositions, cfg, presets) ->
                cachedOpenPositions = openPositions
                _state.update { cur ->
                    val marginMode = marginModeProvider()
                    val quote = orchestrator.brokerEngine.getLiveQuote(cfg.symbol)
                    val spreadPts = quote?.spreadPoints ?: 0.0
                    val volSpec = resolveVolumeSpec(cfg.symbol)
                    val basket = HedgeBotEngine.buildActiveBasket(
                        config = cfg,
                        openPositions = openPositions,
                        currentSpreadPoints = spreadPts,
                        referencePrice = quote?.lastPrice,
                        bid = quote?.bid,
                        ask = quote?.ask,
                        volumeSpec = volSpec
                    )
                    val status = HedgeBotEngine.resolveStatus(cfg, basket)
                    val dupWarn = if (cfg.magicNumber in otherBotMagicProvider()) {
                        "Magic #${cfg.magicNumber} matches another bot — change to avoid clashes."
                    } else null
                    cur.copy(
                        config = cfg,
                        presets = presets,
                        status = status,
                        activeBasket = basket,
                        marginMode = marginMode,
                        liveModeBlockedReason = if (isLiveModeProvider() && marginMode == BrokerAccountMarginMode.NETTING) {
                            "Netting Mode detected on connected account — opposite orders would close/reverse positions instead of hedging. Switch to a Hedging account to enable Live HedgeBot."
                        } else null,
                        duplicateMagicWarning = dupWarn,
                        chartOverlay = HedgeBotEngine.buildChartOverlay(cfg, basket)
                    )
                }

                // Auto-detect unattached manual order (magicNumber == 0) when enabled and waiting
                val cur = _state.value
                if (cfg.isEnabled &&
                    cfg.autoDetectManualOrder &&
                    cfg.manualOrderFilter != ManualOrderFilter.MANUAL_SELECT &&
                    cur.status == HedgeBotStatus.WAITING &&
                    cur.activeBasket == null
                ) {
                    val candidate = openPositions.firstOrNull { pos ->
                        pos.basketId.isNullOrBlank() &&
                            pos.magicNumber == 0 &&
                            pos.origin.equals("MANUAL", ignoreCase = true) &&
                            InstrumentSymbolResolver.isSameInstrument(pos.symbol, cfg.symbol) &&
                            (cfg.manualOrderFilter != ManualOrderFilter.APP_ONLY ||
                                pos.strategyName.contains("Manual", ignoreCase = true) ||
                                pos.strategyName.contains("Hedge", ignoreCase = true))
                    }
                    if (candidate != null) {
                        attachExistingPosition(candidate, isAutoDetected = true)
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

    fun onLivePriceTick(symbol: String, tick: LiveQuoteTick) {
        val cfg = _state.value.config
        if (!InstrumentSymbolResolver.isSameInstrument(symbol, cfg.symbol)) return
        if (!tick.bid.isFinite() || !tick.ask.isFinite() || tick.bid <= 0.0 || tick.ask <= 0.0) return
        tickFlow.tryEmit(symbol to tick)
    }

    private suspend fun processLivePriceTick(symbol: String, tick: LiveQuoteTick) {
        val cfg = _state.value.config
        if (!InstrumentSymbolResolver.isSameInstrument(symbol, cfg.symbol)) return
        val openPositions = orchestrator.liveOpenPositions.value.ifEmpty { cachedOpenPositions }
        val brokerQuote = orchestrator.brokerEngine.getLiveQuote(cfg.symbol)
        val bid = brokerQuote?.bid?.takeIf { it.isFinite() && it > 0.0 } ?: tick.bid
        val ask = brokerQuote?.ask?.takeIf { it.isFinite() && it > 0.0 } ?: tick.ask
        val point = MarginCalculator.pointSize(cfg.symbol).coerceAtLeast(1e-6)
        val spreadPts = ((ask - bid).coerceAtLeast(0.0)) / point
        val lastPrice = brokerQuote?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: tick.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: ((bid + ask) / 2.0)
        val volSpec = resolveVolumeSpec(cfg.symbol)
        val basket = HedgeBotEngine.buildActiveBasket(
            config = cfg,
            openPositions = openPositions,
            currentSpreadPoints = spreadPts,
            referencePrice = lastPrice,
            bid = bid,
            ask = ask,
            volumeSpec = volSpec
        )
        val status = HedgeBotEngine.resolveStatus(cfg, basket)
        _state.update {
            it.copy(
                status = status,
                activeBasket = basket,
                chartOverlay = HedgeBotEngine.buildChartOverlay(cfg, basket)
            )
        }

        if (basket == null || !cfg.isEnabled || status == HedgeBotStatus.PAUSED) return

        val now = System.currentTimeMillis()
        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid, ask, now, minLot = volSpec.minLot)
        when (decision) {
            is HedgeBasketDecision.CloseBasket -> {
                executeCloseBasket(
                    basketId = decision.basketId,
                    useCloseBy = cfg.closeByOffsetting,
                    closeReason = decision.closeReason
                )
            }
            is HedgeBasketDecision.OpenHedgeLeg -> {
                if (now - lastAutoHedgeAttemptMs < 2_500L) return
                lastAutoHedgeAttemptMs = now
                executeOpenHedgeLeg(cfg, decision)
            }
            is HedgeBasketDecision.Skip -> {
                if (_state.value.lastEventMessage != decision.reason) {
                    _state.update { it.copy(lastEventMessage = decision.reason) }
                }
            }
            HedgeBasketDecision.None -> Unit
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
            detail = "Undid previous change back to ${restored.formatTriggerLabel()}, Max ${restored.effectiveMaxLegs} legs, TP $${String.format(Locale.US, "%.2f", restored.basketTpUsd)}.",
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
        val normSymbol = symbol.trim().uppercase(Locale.US)
        val volSpec = resolveVolumeSpec(normSymbol)
        val safeLot = HedgeBotEngine.snapLotToStep(
            rawLot = lotSize,
            step = volSpec.step,
            minLot = volSpec.minLot,
            maxLot = volSpec.maxLot
        )
        val existingBasketId = _state.value.activeBasket?.takeIf {
            InstrumentSymbolResolver.isSameInstrument(it.symbol, normSymbol)
        }?.basketId
        val basketId = existingBasketId ?: generateBasketId()

        val response = orchestrator.brokerEngine.placeOrder(
            BrokerOrderRequest(
                idempotencyKey = "HB-MAN-${System.currentTimeMillis()}-${direction}",
                symbol = normSymbol,
                direction = direction.uppercase(Locale.US),
                lotSize = safeLot,
                entryPrice = 0.0,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                strategyName = "HedgeBot Manual Entry",
                reason = "Manual Leg 1 placed from HedgeBot",
                accountMode = if (isLiveModeProvider()) AccountMode.REAL else AccountMode.DEMO,
                comment = "HedgeBot Manual",
                orderType = OrderExecutionType.MARKET,
                origin = TradeOrigin.MANUAL,
                basketId = basketId,
                magicNumber = 0
            )
        )
        if (response.isConfirmed) {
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

    suspend fun attachExistingPosition(position: BrokerPositionEntity, isAutoDetected: Boolean = false) {
        actionMutex.withLock {
            val latest = repository.getOpenBrokerPositionsSnapshot()
            cachedOpenPositions = latest
            val currentPos = latest.firstOrNull { it.id == position.id } ?: return@withLock
            if (!currentPos.basketId.isNullOrBlank()) return@withLock

            val existingBasketId = _state.value.activeBasket?.takeIf {
                InstrumentSymbolResolver.isSameInstrument(it.symbol, currentPos.symbol)
            }?.basketId ?: latest.firstOrNull {
                !it.basketId.isNullOrBlank() && InstrumentSymbolResolver.isSameInstrument(it.symbol, currentPos.symbol)
            }?.basketId ?: generateBasketId()

            orchestrator.brokerEngine.attachExistingPositionToBasket(
                positionId = currentPos.id,
                basketId = existingBasketId,
                origin = "MANUAL",
                magicNumber = 0
            )
            val tag = if (isAutoDetected) "Auto-Detected" else "Manually Attached"
            logAuditEvent(
                title = "Manual Entry Linked ($tag)",
                detail = "Ticket #${currentPos.brokerOrderId} (${currentPos.direction} ${String.format(Locale.US, "%.2f", currentPos.lotSize)} lot ${currentPos.symbol}) attached as Leg 1 · MANUAL to $existingBasketId.",
                alertType = "INFORMATION"
            )
            _state.update { it.copy(lastEventMessage = "Linked #${currentPos.brokerOrderId} as Leg 1 · MANUAL") }
            recomputeRuntimeSnapshot()
        }
    }

    private suspend fun executeOpenHedgeLeg(cfg: HedgeBotConfig, decision: HedgeBasketDecision.OpenHedgeLeg) {
        actionMutex.withLock {
            val uniqueLegId = decision.uniqueLegId
            val deterministicIdemKey = "HB-LEG-$uniqueLegId"
            if (uniqueLegId in inFlightLegIds) return@withLock

            // Re-verify fresh open positions to avoid duplicate hedge legs on rapid ticks
            val freshOpenPositions = repository.getOpenBrokerPositionsSnapshot()
            cachedOpenPositions = freshOpenPositions
            val basketLegs = freshOpenPositions.filter { it.basketId == decision.basketId }
            if (basketLegs.isEmpty()) return@withLock
            if (basketLegs.size >= cfg.effectiveMaxLegs) return@withLock
            if (cfg.maxOpenPositions > 0 && freshOpenPositions.size >= cfg.maxOpenPositions) {
                val msg = "Blocked Leg ${decision.legNumber}: max open positions (${cfg.maxOpenPositions}) reached."
                _state.update { it.copy(lastEventMessage = msg) }
                logAuditEvent("Hedge Leg Blocked", msg, "WARNING")
                return@withLock
            }
            val alreadyExists = basketLegs.any {
                it.idempotencyKey == deterministicIdemKey ||
                    it.brokerResponse.contains(uniqueLegId, ignoreCase = true)
            } || basketLegs.size + 1 != decision.legNumber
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
        useCloseBy: Boolean = _state.value.config.closeByOffsetting,
        closeReason: String = "EMERGENCY"
    ): Pair<Int, Double> = actionMutex.withLock {
        val openLegs = repository.getOpenBrokerPositionsSnapshot().filter { it.basketId == basketId }
        if (openLegs.isEmpty()) return 0 to 0.0

        val manualCount = openLegs.count { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
        val botCount = openLegs.size - manualCount
        val leg1 = openLegs.minByOrNull { it.openedAtEpochMs } ?: openLegs.first()
        val openedMs = openLegs.minOf { it.openedAtEpochMs }
        val totalSwap = round(openLegs.sumOf { it.swapUsd } * 100.0) / 100.0
        val totalComm = round(openLegs.sumOf { it.commissionUsd } * 100.0) / 100.0
        val spreadEst = round(openLegs.sumOf { leg ->
            val q = orchestrator.brokerEngine.getLiveQuote(leg.symbol)
            if (q != null) com.sidecandle.app.broker.ProfitLossCalculator.calculateSpreadCostUsd(leg.symbol, q.bid, q.ask, leg.lotSize) else 0.0
        } * 100.0) / 100.0

        val legsJson = JSONArray().apply {
            openLegs.sortedBy { it.openedAtEpochMs }.forEach { leg ->
                put(
                    JSONObject().apply {
                        put("ticketId", leg.brokerOrderId)
                        put("origin", leg.origin)
                        put("magic", leg.magicNumber)
                        put("direction", leg.direction)
                        put("lot", leg.lotSize)
                        put("entry", leg.entryPrice)
                        put("pnl", leg.floatingPnlUsd)
                    }
                )
            }
        }.toString()

        val reasonText = when (closeReason) {
            "TP" -> "Basket Target TP"
            "MAX_LOSS" -> "Basket Max Loss Stop"
            "MANUAL_PAIR" -> "Close Pair (Close By)"
            else -> "Emergency Close Basket"
        }

        val (closedCount, totalPnl) = orchestrator.brokerEngine.closeByBasket(
            basketId = basketId,
            useCloseBy = useCloseBy,
            reasonLabel = reasonText
        )
        orchestrator.refreshAccountSnapshot()

        if (closedCount <= 0) {
            logAuditEvent(
                title = "Basket Close Synced ($basketId)",
                detail = "No open legs were closed by Exness ($reasonText). Synced open positions with broker.",
                alertType = "WARNING"
            )
            _state.update {
                it.copy(lastEventMessage = "Close By settled 0 legs — verify Exness connection or refresh.")
            }
            recomputeRuntimeSnapshot()
            return 0 to 0.0
        }

        val closedMs = System.currentTimeMillis()
        val netFinal = round((totalPnl + if (_state.value.config.includeSwapsAndCommissions) totalSwap + totalComm else 0.0) * 100.0) / 100.0
        repository.saveHedgeBasket(
            HedgeBasketEntity(
                basketId = basketId,
                symbol = leg1.symbol,
                manualLegCount = manualCount,
                botLegCount = botCount,
                leg1TicketId = leg1.brokerOrderId,
                leg1Direction = leg1.direction,
                leg1EntryPrice = leg1.entryPrice,
                leg1LotSize = leg1.lotSize,
                totalSpreadUsd = spreadEst,
                totalSwapUsd = totalSwap,
                totalCommissionUsd = totalComm,
                netPnlUsd = netFinal,
                closeReason = closeReason,
                closeByUsed = useCloseBy && openLegs.size >= 2,
                legsSummaryJson = legsJson,
                openedAtEpochMs = openedMs,
                closedAtEpochMs = closedMs,
                journalKey = "BASKET-$basketId"
            )
        )

        logAuditEvent(
            title = "Basket Closed · $reasonText",
            detail = "Closed $closedCount leg(s) ($basketId · ${leg1.symbol}) · Net ${HedgeBotEngine.formatSignedUsd(netFinal)}${if (useCloseBy && openLegs.size >= 2) " via Close By" else ""}.",
            alertType = if (netFinal >= 0.0) "INFORMATION" else "WARNING"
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

        recomputeRuntimeSnapshot()
        closedCount to netFinal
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
        cachedOpenPositions = openPositions
        val quote = orchestrator.brokerEngine.getLiveQuote(cfg.symbol)
        val spreadPts = quote?.spreadPoints ?: 0.0
        val volSpec = resolveVolumeSpec(cfg.symbol)
        val basket = HedgeBotEngine.buildActiveBasket(
            config = cfg,
            openPositions = openPositions,
            currentSpreadPoints = spreadPts,
            referencePrice = quote?.lastPrice,
            bid = quote?.bid,
            ask = quote?.ask,
            volumeSpec = volSpec
        )
        _state.update {
            it.copy(
                activeBasket = basket,
                status = HedgeBotEngine.resolveStatus(cfg, basket),
                chartOverlay = HedgeBotEngine.buildChartOverlay(cfg, basket)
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

    private fun generateBasketId(): String {
        val suffix = (System.currentTimeMillis() % 1_000_000L).toString().padStart(6, '0')
        return "HB-$suffix"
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
