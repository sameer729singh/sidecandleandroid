package com.sidecandle.app.ematrendline

import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.marketdata.BackgroundBotStreamTarget
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.marketdata.MarketCandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Runtime coordinator for the independent "200 EMA Trendline Breakout" bot.
 *
 * - Reuses Side Candle's existing market feed events (15m primary + optional 1m confirmation)
 * - Runs completely isolated from existing custom/rule bots
 * - Paper Trading is the safe default; Live Trading requires explicit user confirmation
 * - Persists config, execution state, trade history, duplicate-suppression keys, and decision logs
 */
class EmaTrendlineCoordinator(
    private val persistence: EmaTrendlinePersistence,
    private val scope: CoroutineScope,
    private val accountEquityProvider: () -> Double = { 10_000.0 },
    private val onPaperTradeRealized: suspend (Double) -> Unit = {},
    private val onMessage: (String) -> Unit = {}
) {
    @Volatile
    var onLiveSignalEmitted: ((strategyName: String, symbol: String, side: String, candleTsMs: Long, lotSize: Double?, sl: Double?, tp: Double?) -> Unit)? = null
    private val mutex = Mutex()
    private val dayFormatter = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC)

    private val _state = MutableStateFlow(EmaTrendlineRuntimeState())
    val state: StateFlow<EmaTrendlineRuntimeState> = _state.asStateFlow()

    private val usedSetupKeys = mutableSetOf<String>()
    private var cached15mCandles: List<OhlcvCandle> = emptyList()
    private var cached1mCandles: List<OhlcvCandle> = emptyList()
    private val signalMarkers = mutableListOf<EmaTrendlineChartSignal>()
    private var backtestJob: Job? = null
    private var initialized = false

    suspend fun initializeIfNeeded() {
        mutex.withLock {
            if (initialized) return
            val saved = persistence.load()
            usedSetupKeys.clear()
            usedSetupKeys.addAll(saved.usedSetupKeys)

        val stats = EmaTrendlineBacktester.computePerformanceStats(
            closedTrades = saved.closedTrades,
            startingEquityUsd = effectiveEquityUsd(saved.config.executionMode)
        )
        val status = when {
            saved.emergencyStopped -> BotExecutionStatus.EMERGENCY_STOPPED
            saved.isPaused -> BotExecutionStatus.PAUSED
            saved.isEnabled && saved.openTrades.isNotEmpty() -> BotExecutionStatus.IN_TRADE
            saved.isEnabled -> BotExecutionStatus.WAITING_FOR_SETUP
            else -> BotExecutionStatus.STOPPED
        }
        val reason = when (status) {
            BotExecutionStatus.EMERGENCY_STOPPED -> "Emergency Stop active — new entries halted."
            BotExecutionStatus.PAUSED -> "Paused by user. Existing stop losses stay active."
            BotExecutionStatus.WAITING_FOR_SETUP -> "Restored active bot — waiting for closed 15m ${saved.config.symbol} candles."
            BotExecutionStatus.IN_TRADE -> "${saved.openTrades.size} open position(s) active — monitoring SL/TP/BE/trail."
            else -> "Bot is stopped. Start in Paper mode to monitor 15m setups."
        }
        _state.value = EmaTrendlineRuntimeState(
            config = saved.config,
            isEnabled = saved.isEnabled,
            isPaused = saved.isPaused,
            emergencyStopped = saved.emergencyStopped,
            liveModeConfirmed = saved.liveModeConfirmed,
            status = status,
            bias = TrendBias.WARMING_UP,
            statusReason = reason,
            openTrades = saved.openTrades,
            closedTrades = saved.closedTrades,
            decisionLogs = saved.decisionLogs,
            dailyStats = saved.dailyStats,
            stats = stats,
            lastProcessed15mBarMs = saved.lastProcessed15mBarMs
        )
        initialized = true
        }
    }

    /**
     * Resolves background stream targets needed so the bot keeps receiving 15m (and optional 1m)
     * candles even when the user is viewing a different symbol/timeframe on the main chart.
     */
    fun requiredStreamTargets(
        primaryChartSymbol: String,
        primaryChartTimeframe: ChartTimeframe
    ): List<BackgroundBotStreamTarget> {
        val cur = _state.value
        if (!cur.config.showChartOverlay && (!cur.isEnabled || cur.isPaused || cur.emergencyStopped)) {
            return emptyList()
        }
        val targets = mutableListOf<BackgroundBotStreamTarget>()
        val sym = cur.config.symbol
        if (!InstrumentSymbolResolver.isSameInstrument(primaryChartSymbol, sym) || primaryChartTimeframe != ChartTimeframe.M15) {
            targets += BackgroundBotStreamTarget(sym, ChartTimeframe.M15)
        }
        if (cur.isEnabled && !cur.isPaused && !cur.emergencyStopped && cur.config.use1mConfirmation) {
            if (!InstrumentSymbolResolver.isSameInstrument(primaryChartSymbol, sym) || primaryChartTimeframe != ChartTimeframe.M1) {
                targets += BackgroundBotStreamTarget(sym, ChartTimeframe.M1)
            }
        }
        return targets
    }

    fun onCandlesUpdated(
        symbol: String,
        timeframe: ChartTimeframe,
        marketCandles: List<MarketCandle>,
        isClosedEvent: Boolean
    ) {
        val cfg = _state.value.config
        if (!InstrumentSymbolResolver.isSameInstrument(symbol, cfg.symbol)) return
        val closedOnly = marketCandles.filter { it.isClosed }.ifEmpty { marketCandles }
        if (closedOnly.isEmpty()) return
        val ohlcv = closedOnly.map { it.toOhlcv() }.sortedUniqueByTime()

        scope.launch(Dispatchers.Default) {
            mutex.withLock {
                initializeLocked()
                when (timeframe) {
                    ChartTimeframe.M15 -> {
                        cached15mCandles = ohlcv
                        process15mLocked(ohlcv, isClosedEvent = isClosedEvent)
                    }
                    ChartTimeframe.M1 -> {
                        cached1mCandles = ohlcv
                        if (isClosedEvent &&
                            cached15mCandles.isNotEmpty() &&
                            _state.value.config.use1mConfirmation &&
                            _state.value.pending1mSetup != null
                        ) {
                            process15mLocked(cached15mCandles, isClosedEvent = true, is1mConfirmationTrigger = true)
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    fun onLivePriceTick(symbol: String, tick: LiveQuoteTick) {
        val cur = _state.value
        if (cur.openTrades.isEmpty()) return
        if (!InstrumentSymbolResolver.isSameInstrument(symbol, cur.config.symbol)) return
        val price = tick.lastPrice
        if (price <= 0.0) return

        scope.launch(Dispatchers.Default) {
            mutex.withLock {
                val st = _state.value
                if (st.openTrades.isEmpty()) return@withLock
                val contract = InstrumentContractSpec.forSymbol(st.config.symbol)
                val pricePerUnit = contract.tickValueUsd / contract.tickSize.coerceAtLeast(1e-9)
                var changed = false
                val nextOpen = mutableListOf<EmaTrendlineTrade>()
                val newlyClosed = mutableListOf<EmaTrendlineTrade>()
                val newLogs = st.decisionLogs.toMutableList()
                var nextDaily = rollDailyStats(st.dailyStats, tick.timestampEpochMs)

                for (t in st.openTrades) {
                    val slHit = if (t.isBuy) price <= t.activeStopLoss else price >= t.activeStopLoss
                    val tpHit = if (t.isBuy) price >= t.firstTakeProfit else price <= t.firstTakeProfit
                    when {
                        slHit -> {
                            val remGross = if (t.isBuy) (t.activeStopLoss - t.entryPrice) * t.remainingLotSize * pricePerUnit
                            else (t.entryPrice - t.activeStopLoss) * t.remainingLotSize * pricePerUnit
                            val exitFee = contract.feePerLotUsd * t.remainingLotSize * 0.5
                            val totalPnl = t.partialRealizedPnlUsd + remGross - exitFee
                            val initRiskUsd = t.initialRiskDistance * t.initialLotSize * pricePerUnit
                            val reason = when {
                                t.partialClosed -> "Trailing/BE stop hit (live tick)"
                                t.breakevenMoved -> "Breakeven stop hit (live tick)"
                                else -> "Hard Stop Loss hit (live tick)"
                            }
                            val closed = t.copy(
                                status = "CLOSED",
                                closedAtMs = tick.timestampEpochMs,
                                exitPrice = t.activeStopLoss,
                                remainingLotSize = 0.0,
                                realizedPnlUsd = totalPnl,
                                feesUsd = t.feesUsd + exitFee,
                                rMultiple = if (initRiskUsd > 1e-6) totalPnl / initRiskUsd else 0.0,
                                exitReason = reason
                            )
                            newlyClosed += closed
                            nextDaily = nextDaily.copy(
                                realizedPnlUsd = nextDaily.realizedPnlUsd + totalPnl,
                                consecutiveLosses = if (totalPnl < 0.0) nextDaily.consecutiveLosses + 1 else 0
                            )
                            newLogs += DecisionLogEntry(
                                timestampMs = System.currentTimeMillis(),
                                barTimeMs = tick.timestampEpochMs,
                                symbol = t.symbol,
                                category = "TRADE",
                                message = String.format(Locale.US, "%s closed (%s) P/L: %+.2f USD", t.direction, reason, totalPnl)
                            )
                            if (t.mode == EmaTrendlineExecutionMode.PAPER) {
                                onPaperTradeRealized(totalPnl - if (t.partialClosed) t.partialRealizedPnlUsd else 0.0)
                            }
                            changed = true
                        }
                        tpHit && !t.partialClosed -> {
                            val fraction = (st.config.partialTakeProfitPercent / 100.0).coerceIn(0.1, 0.9)
                            val partialLot = t.remainingLotSize * fraction
                            val remLot = t.remainingLotSize - partialLot
                            if (st.config.enablePartialTakeProfit && st.config.partialTakeProfitPercent < 99.0 && remLot >= contract.minLot * 0.5) {
                                val pGross = if (t.isBuy) (t.firstTakeProfit - t.entryPrice) * partialLot * pricePerUnit
                                else (t.entryPrice - t.firstTakeProfit) * partialLot * pricePerUnit
                                val pFee = contract.feePerLotUsd * partialLot * 0.5
                                val costOff = st.config.estimatedCostBufferPoints * contract.tickSize
                                val beStop = if (t.isBuy) t.entryPrice + costOff else t.entryPrice - costOff
                                val saferSl = if (t.isBuy) max(t.activeStopLoss, beStop) else min(t.activeStopLoss, beStop)
                                nextOpen += t.copy(
                                    partialClosed = true,
                                    partialClosePrice = t.firstTakeProfit,
                                    partialRealizedPnlUsd = t.partialRealizedPnlUsd + pGross - pFee,
                                    remainingLotSize = remLot,
                                    feesUsd = t.feesUsd + pFee,
                                    breakevenMoved = true,
                                    activeStopLoss = saferSl
                                )
                                newLogs += DecisionLogEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    barTimeMs = tick.timestampEpochMs,
                                    symbol = t.symbol,
                                    category = "TRADE",
                                    message = String.format(Locale.US, "TP1 partial close (%.0f%%) booked %+.2f USD; SL moved to breakeven", st.config.partialTakeProfitPercent, pGross - pFee)
                                )
                                if (t.mode == EmaTrendlineExecutionMode.PAPER) onPaperTradeRealized(pGross - pFee)
                                changed = true
                            } else {
                                val remGross = if (t.isBuy) (t.firstTakeProfit - t.entryPrice) * t.remainingLotSize * pricePerUnit
                                else (t.entryPrice - t.firstTakeProfit) * t.remainingLotSize * pricePerUnit
                                val exitFee = contract.feePerLotUsd * t.remainingLotSize * 0.5
                                val totalPnl = t.partialRealizedPnlUsd + remGross - exitFee
                                val initRiskUsd = t.initialRiskDistance * t.initialLotSize * pricePerUnit
                                val closed = t.copy(
                                    status = "CLOSED",
                                    closedAtMs = tick.timestampEpochMs,
                                    exitPrice = t.firstTakeProfit,
                                    remainingLotSize = 0.0,
                                    realizedPnlUsd = totalPnl,
                                    feesUsd = t.feesUsd + exitFee,
                                    rMultiple = if (initRiskUsd > 1e-6) totalPnl / initRiskUsd else 0.0,
                                    exitReason = "TP1 hit (full close, live tick)"
                                )
                                newlyClosed += closed
                                nextDaily = nextDaily.copy(
                                    realizedPnlUsd = nextDaily.realizedPnlUsd + totalPnl,
                                    consecutiveLosses = if (totalPnl < 0.0) nextDaily.consecutiveLosses + 1 else 0
                                )
                                newLogs += DecisionLogEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    barTimeMs = tick.timestampEpochMs,
                                    symbol = t.symbol,
                                    category = "TRADE",
                                    message = String.format(Locale.US, "%s closed (TP1 full close, live tick) P/L: %+.2f USD", t.direction, totalPnl)
                                )
                                if (t.mode == EmaTrendlineExecutionMode.PAPER) onPaperTradeRealized(totalPnl)
                                changed = true
                            }
                        }
                        else -> {
                            // Live breakeven protection check (monotonic)
                            if (st.config.enableBreakeven && !t.breakevenMoved) {
                                val triggerDist = t.initialRiskDistance * st.config.breakevenTriggerR
                                val hitBe = if (t.isBuy) price >= t.entryPrice + triggerDist else price <= t.entryPrice - triggerDist
                                if (hitBe) {
                                    val costOff = st.config.estimatedCostBufferPoints * contract.tickSize
                                    val beStop = if (t.isBuy) t.entryPrice + costOff else t.entryPrice - costOff
                                    val saferSl = if (t.isBuy) max(t.activeStopLoss, beStop) else min(t.activeStopLoss, beStop)
                                    nextOpen += t.copy(breakevenMoved = true, activeStopLoss = saferSl)
                                    newLogs += DecisionLogEntry(
                                        timestampMs = System.currentTimeMillis(),
                                        barTimeMs = tick.timestampEpochMs,
                                        symbol = t.symbol,
                                        category = "TRADE",
                                        message = "Breakeven activated at 1:${st.config.breakevenTriggerR} R:R — SL moved to ${formatPrice(saferSl, st.config.symbol)}"
                                    )
                                    changed = true
                                } else nextOpen += t
                            } else nextOpen += t
                        }
                    }
                }

                if (changed) {
                    val allClosed = st.closedTrades + newlyClosed
                    val stats = EmaTrendlineBacktester.computePerformanceStats(allClosed, effectiveEquityUsd(st.config.executionMode))
                    val nextStatus = when {
                        st.emergencyStopped -> BotExecutionStatus.EMERGENCY_STOPPED
                        nextOpen.isNotEmpty() -> BotExecutionStatus.IN_TRADE
                        st.isEnabled && !st.isPaused -> BotExecutionStatus.WAITING_FOR_SETUP
                        else -> BotExecutionStatus.STOPPED
                    }
                    _state.update {
                        it.copy(
                            openTrades = nextOpen,
                            closedTrades = allClosed.takeLast(300),
                            decisionLogs = newLogs.takeLast(200),
                            dailyStats = nextDaily,
                            stats = stats,
                            status = nextStatus
                        )
                    }
                    persistCurrentLocked()
                    if (newlyClosed.isNotEmpty()) {
                        onMessage("200 EMA Bot closed ${newlyClosed.size} position(s).")
                    }
                }
            }
        }
    }

    private suspend fun process15mLocked(
        candles: List<OhlcvCandle>,
        isClosedEvent: Boolean,
        is1mConfirmationTrigger: Boolean = false
    ) {
        if (candles.isEmpty()) return
        val st = _state.value
        val cfg = st.config
        val contract = InstrumentContractSpec.forSymbol(cfg.symbol)
        val series = EmaTrendlineBreakoutEngine.computeSeries(candles, cfg)
        val barIdx = candles.lastIndex
        val latestBar = candles[barIdx]
        val prevBar = candles[(barIdx - 1).coerceAtLeast(0)]
        val equity = effectiveEquityUsd(cfg.executionMode)
        var nextDaily = rollDailyStats(st.dailyStats, latestBar.timestampMs)
        val nextOpen = mutableListOf<EmaTrendlineTrade>()
        val newlyClosed = mutableListOf<EmaTrendlineTrade>()
        val newLogs = st.decisionLogs.toMutableList()
        var tradeUpdatedOnBar = false

        // Update open trades on newly closed 15m bar (for EMA/pivot trailing stops)
        if (!is1mConfirmationTrigger && isClosedEvent && latestBar.timestampMs > st.lastProcessed15mBarMs && st.openTrades.isNotEmpty()) {
            val pivots = EmaTrendlineBreakoutEngine.detectConfirmedPivots(candles, cfg.pivotLength, barIdx)
            val latestPivotLow = pivots.lastOrNull { !it.isHigh && it.confirmedAtBarIndex <= barIdx }
            val latestPivotHigh = pivots.lastOrNull { it.isHigh && it.confirmedAtBarIndex <= barIdx }
            val ema9 = series.emaFast[barIdx]
            val ema20 = series.emaMid[barIdx]
            val prevEma9 = series.emaFast[(barIdx - 1).coerceAtLeast(0)]
            val prevEma20 = series.emaMid[(barIdx - 1).coerceAtLeast(0)]

            for (t in st.openTrades) {
                val prevSl = t.activeStopLoss
                val prevPartial = t.partialRealizedPnlUsd
                val updated = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
                    trade = t,
                    bar = latestBar,
                    prevBar = prevBar,
                    ema9 = ema9,
                    ema20 = ema20,
                    prevEma9 = prevEma9,
                    prevEma20 = prevEma20,
                    latestConfirmedPivotLow = latestPivotLow,
                    latestConfirmedPivotHigh = latestPivotHigh,
                    config = cfg,
                    contract = contract
                )
                if (updated.activeStopLoss != prevSl && updated.status == "OPEN") {
                    newLogs += DecisionLogEntry(
                        System.currentTimeMillis(), latestBar.timestampMs, t.symbol, "TRADE",
                        "Trailing stop tightened to ${formatPrice(updated.activeStopLoss, t.symbol)}"
                    )
                    tradeUpdatedOnBar = true
                }
                if (updated.partialRealizedPnlUsd != prevPartial && updated.status == "OPEN") {
                    if (t.mode == EmaTrendlineExecutionMode.PAPER) {
                        onPaperTradeRealized(updated.partialRealizedPnlUsd - prevPartial)
                    }
                    tradeUpdatedOnBar = true
                }
                if (updated.status == "CLOSED") {
                    newlyClosed += updated
                    nextDaily = nextDaily.copy(
                        realizedPnlUsd = nextDaily.realizedPnlUsd + updated.realizedPnlUsd,
                        consecutiveLosses = if (updated.realizedPnlUsd < 0.0) nextDaily.consecutiveLosses + 1 else 0
                    )
                    if (t.mode == EmaTrendlineExecutionMode.PAPER) {
                        onPaperTradeRealized(updated.realizedPnlUsd - if (t.partialClosed) t.partialRealizedPnlUsd else 0.0)
                    }
                    newLogs += DecisionLogEntry(
                        System.currentTimeMillis(), latestBar.timestampMs, t.symbol, "TRADE",
                        String.format(Locale.US, "%s closed (%s) P/L: %+.2f USD", t.direction, updated.exitReason, updated.realizedPnlUsd)
                    )
                    tradeUpdatedOnBar = true
                } else {
                    nextOpen += updated
                }
            }
        } else {
            nextOpen.addAll(st.openTrades)
        }

        val eval = EmaTrendlineBreakoutEngine.evaluateBar(
            candles15m = candles,
            series = series,
            barIndex = barIdx,
            config = cfg,
            contract = contract,
            equityUsd = equity,
            openTradesCount = nextOpen.size,
            usedSetupKeys = usedSetupKeys,
            dailyStats = nextDaily,
            pending1m = st.pending1mSetup,
            candles1m = cached1mCandles,
            existingSignals = signalMarkers.takeLast(20)
        )

        val shouldProcessEntry = st.isEnabled && !st.isPaused && !st.emergencyStopped &&
            ((is1mConfirmationTrigger && st.pending1mSetup != null) ||
                (isClosedEvent && latestBar.timestampMs > st.lastProcessed15mBarMs))
        var nextPending = if (st.isEnabled && !st.isPaused && !st.emergencyStopped) eval.pending1m else null
        val candidate = eval.candidate

        if (shouldProcessEntry && candidate != null) {
            usedSetupKeys += candidate.setupKey
            if (cfg.executionMode == EmaTrendlineExecutionMode.LIVE && !st.liveModeConfirmed) {
                newLogs += DecisionLogEntry(
                    System.currentTimeMillis(), candidate.barTimeMs, candidate.symbol, "RISK",
                    "LIVE signal blocked — explicit Live Trading confirmation required."
                )
            } else {
                val trade = EmaTrendlineTrade(
                    id = "ETB-${UUID.randomUUID().toString().take(8).uppercase(Locale.US)}",
                    setupKey = candidate.setupKey,
                    symbol = candidate.symbol,
                    timeframe = candidate.timeframe,
                    direction = candidate.direction,
                    mode = cfg.executionMode,
                    status = "OPEN",
                    openedAtMs = candidate.barTimeMs,
                    entryPrice = candidate.entryPrice,
                    initialLotSize = candidate.sizing.lotSize,
                    remainingLotSize = candidate.sizing.lotSize,
                    initialHardStopLoss = candidate.initialStopLoss,
                    activeStopLoss = candidate.initialStopLoss,
                    firstTakeProfit = candidate.firstTakeProfit,
                    trailingMode = cfg.trailingMode,
                    entryReason = candidate.reason
                )
                nextOpen += trade
                nextDaily = nextDaily.copy(tradesTaken = nextDaily.tradesTaken + 1)
                nextPending = null
                signalMarkers += EmaTrendlineChartSignal(
                    timeEpochSec = candidate.barTimeMs / 1000L,
                    price = candidate.entryPrice,
                    direction = candidate.direction,
                    label = "${candidate.direction} ${candidate.trendline.touchCount}T"
                )
                val liveNote = if (cfg.executionMode == EmaTrendlineExecutionMode.LIVE) {
                    " [Published to Trade with Exness (Demo) desktop signal bridge]"
                } else {
                    ""
                }
                newLogs += DecisionLogEntry(
                    System.currentTimeMillis(), candidate.barTimeMs, candidate.symbol, "SIGNAL",
                    "${candidate.reason}$liveNote"
                )
                onMessage("200 EMA Bot ${candidate.direction} ${candidate.symbol} @ ${formatPrice(candidate.entryPrice, candidate.symbol)}")
                if (cfg.executionMode == EmaTrendlineExecutionMode.LIVE && st.liveModeConfirmed) {
                    runCatching {
                        onLiveSignalEmitted?.invoke(
                            "200 EMA Trendline Breakout",
                            candidate.symbol,
                            candidate.direction,
                            candidate.barTimeMs,
                            candidate.sizing.lotSize,
                            candidate.initialStopLoss,
                            candidate.firstTakeProfit
                        )
                    }
                }
            }
        } else if (shouldProcessEntry) {
            val cat = when {
                eval.reason.startsWith("Rejected:") -> "REJECTED"
                eval.reason.startsWith("Risk lock:") -> "RISK"
                else -> "WAITING"
            }
            if (newLogs.lastOrNull()?.message != eval.reason) {
                newLogs += DecisionLogEntry(System.currentTimeMillis(), latestBar.timestampMs, cfg.symbol, cat, eval.reason)
            }
        }

        val allClosed = st.closedTrades + newlyClosed
        val stats = EmaTrendlineBacktester.computePerformanceStats(allClosed, equity)
        val openForOverlay = nextOpen.firstOrNull()
        val overlayWithTrade = eval.overlay.copy(
            signals = signalMarkers.takeLast(20),
            activeEntry = openForOverlay?.entryPrice ?: eval.overlay.activeEntry,
            activeStopLoss = openForOverlay?.activeStopLoss ?: eval.overlay.activeStopLoss,
            activeTakeProfit = openForOverlay?.firstTakeProfit ?: eval.overlay.activeTakeProfit,
            activeBreakeven = if (openForOverlay?.breakevenMoved == true) openForOverlay.activeStopLoss else null,
            activeIsLong = openForOverlay?.isBuy ?: eval.overlay.activeIsLong
        )

        val effectiveStatus = when {
            st.emergencyStopped -> BotExecutionStatus.EMERGENCY_STOPPED
            st.isPaused -> BotExecutionStatus.PAUSED
            !st.isEnabled -> BotExecutionStatus.STOPPED
            nextOpen.isNotEmpty() -> BotExecutionStatus.IN_TRADE
            eval.status == BotExecutionStatus.IN_TRADE -> BotExecutionStatus.WAITING_FOR_SETUP
            else -> eval.status
        }

        _state.update {
            it.copy(
                status = effectiveStatus,
                bias = eval.bias,
                statusReason = eval.reason,
                indicators = eval.indicators,
                overlaySnapshot = overlayWithTrade,
                pending1mSetup = nextPending,
                openTrades = nextOpen,
                closedTrades = allClosed.takeLast(300),
                decisionLogs = newLogs.takeLast(200),
                dailyStats = nextDaily,
                stats = stats,
                lastProcessed15mBarMs = if (isClosedEvent && !is1mConfirmationTrigger) {
                    max(it.lastProcessed15mBarMs, latestBar.timestampMs)
                } else {
                    it.lastProcessed15mBarMs
                },
                lastEvaluatedAtMs = System.currentTimeMillis(),
                candleCountLoaded = candles.size
            )
        }
        if (shouldProcessEntry || tradeUpdatedOnBar || newlyClosed.isNotEmpty()) {
            persistCurrentLocked()
        }
    }

    fun startBot() {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                val st = _state.value
                val log = DecisionLogEntry(
                    System.currentTimeMillis(), System.currentTimeMillis(), st.config.symbol, "SYSTEM",
                    "Bot started in ${st.config.executionMode.label} mode on ${st.config.symbol} (15m)."
                )
                _state.update {
                    it.copy(
                        isEnabled = true,
                        isPaused = false,
                        emergencyStopped = false,
                        status = if (it.openTrades.isNotEmpty()) BotExecutionStatus.IN_TRADE else BotExecutionStatus.WAITING_FOR_SETUP,
                        statusReason = "Active — monitoring closed 15m ${it.config.symbol} bars",
                        decisionLogs = (it.decisionLogs + log).takeLast(200)
                    )
                }
                if (cached15mCandles.isNotEmpty()) {
                    process15mLocked(cached15mCandles, isClosedEvent = false)
                }
                persistCurrentLocked()
            }
            onMessage("200 EMA Trendline Breakout bot started (${_state.value.config.executionMode.label}).")
        }
    }

    fun pauseBot() {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                _state.update {
                    it.copy(
                        isPaused = true,
                        status = BotExecutionStatus.PAUSED,
                        statusReason = "Paused by user. Open trade stop losses remain protected.",
                        decisionLogs = (it.decisionLogs + DecisionLogEntry(
                            System.currentTimeMillis(), System.currentTimeMillis(), it.config.symbol, "SYSTEM",
                            "Bot paused by user."
                        )).takeLast(200)
                    )
                }
                persistCurrentLocked()
            }
            onMessage("200 EMA Trendline Breakout bot paused.")
        }
    }

    fun stopBot() {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                _state.update {
                    it.copy(
                        isEnabled = false,
                        isPaused = false,
                        pending1mSetup = null,
                        status = BotExecutionStatus.STOPPED,
                        statusReason = "Stopped by user.",
                        decisionLogs = (it.decisionLogs + DecisionLogEntry(
                            System.currentTimeMillis(), System.currentTimeMillis(), it.config.symbol, "SYSTEM",
                            "Bot stopped by user."
                        )).takeLast(200)
                    )
                }
                persistCurrentLocked()
            }
            onMessage("200 EMA Trendline Breakout bot stopped.")
        }
    }

    fun triggerEmergencyStop() {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                _state.update {
                    it.copy(
                        isEnabled = false,
                        isPaused = false,
                        emergencyStopped = true,
                        pending1mSetup = null,
                        status = BotExecutionStatus.EMERGENCY_STOPPED,
                        statusReason = "Emergency Stop engaged — all new entries halted (open SL levels preserved).",
                        decisionLogs = (it.decisionLogs + DecisionLogEntry(
                            System.currentTimeMillis(), System.currentTimeMillis(), it.config.symbol, "RISK",
                            "EMERGENCY STOP activated. New entries blocked."
                        )).takeLast(200)
                    )
                }
                persistCurrentLocked()
            }
            onMessage("Emergency Stop active on 200 EMA Trendline Breakout bot.")
        }
    }

    fun closeAllBotPositions(currentPriceOverride: Double? = null) {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                val st = _state.value
                if (st.openTrades.isEmpty()) return@withLock
                val contract = InstrumentContractSpec.forSymbol(st.config.symbol)
                val pricePerUnit = contract.tickValueUsd / contract.tickSize.coerceAtLeast(1e-9)
                val exitFallback = currentPriceOverride ?: cached15mCandles.lastOrNull()?.close
                val now = System.currentTimeMillis()
                val closedList = st.openTrades.map { t ->
                    val exitPrice = exitFallback ?: t.entryPrice
                    val remGross = if (t.isBuy) (exitPrice - t.entryPrice) * t.remainingLotSize * pricePerUnit
                    else (t.entryPrice - exitPrice) * t.remainingLotSize * pricePerUnit
                    val exitFee = contract.feePerLotUsd * t.remainingLotSize * 0.5
                    val total = t.partialRealizedPnlUsd + remGross - exitFee
                    val initRiskUsd = t.initialRiskDistance * t.initialLotSize * pricePerUnit
                    if (t.mode == EmaTrendlineExecutionMode.PAPER) {
                        onPaperTradeRealized(total - if (t.partialClosed) t.partialRealizedPnlUsd else 0.0)
                    }
                    t.copy(
                        status = "CLOSED",
                        closedAtMs = now,
                        exitPrice = exitPrice,
                        remainingLotSize = 0.0,
                        realizedPnlUsd = total,
                        feesUsd = t.feesUsd + exitFee,
                        rMultiple = if (initRiskUsd > 1e-6) total / initRiskUsd else 0.0,
                        exitReason = "Manual Close All"
                    )
                }
                val allClosed = st.closedTrades + closedList
                val stats = EmaTrendlineBacktester.computePerformanceStats(allClosed, effectiveEquityUsd(st.config.executionMode))
                _state.update {
                    it.copy(
                        openTrades = emptyList(),
                        closedTrades = allClosed.takeLast(300),
                        stats = stats,
                        status = if (it.emergencyStopped) BotExecutionStatus.EMERGENCY_STOPPED else if (it.isEnabled && !it.isPaused) BotExecutionStatus.WAITING_FOR_SETUP else BotExecutionStatus.STOPPED,
                        decisionLogs = (it.decisionLogs + DecisionLogEntry(
                            now, now, st.config.symbol, "TRADE",
                            "Manually closed ${closedList.size} bot position(s)."
                        )).takeLast(200)
                    )
                }
                persistCurrentLocked()
            }
            onMessage("All 200 EMA bot positions closed.")
        }
    }

    fun updateConfig(newConfig: EmaTrendlineConfig) {
        val clean = newConfig.sanitized()
        scope.launch {
            mutex.withLock {
                initializeLocked()
                val previousSymbol = _state.value.config.symbol
                val symbolChanged = !InstrumentSymbolResolver.isSameInstrument(previousSymbol, clean.symbol)
                val switchingBackToPaper = clean.executionMode == EmaTrendlineExecutionMode.PAPER
                if (symbolChanged) {
                    cached15mCandles = emptyList()
                    cached1mCandles = emptyList()
                    signalMarkers.clear()
                }
                _state.update {
                    it.copy(
                        config = clean,
                        liveModeConfirmed = if (switchingBackToPaper) false else it.liveModeConfirmed,
                        pending1mSetup = if (symbolChanged) null else it.pending1mSetup,
                        lastProcessed15mBarMs = if (symbolChanged) 0L else it.lastProcessed15mBarMs,
                        candleCountLoaded = if (symbolChanged) 0 else it.candleCountLoaded,
                        decisionLogs = (it.decisionLogs + DecisionLogEntry(
                            System.currentTimeMillis(), System.currentTimeMillis(), clean.symbol, "SYSTEM",
                            "Settings updated (${clean.symbol} 15m, R:R 1:${clean.minRiskRewardRatio}, Alloc ${clean.maxEquityAllocationPercent.toInt()}%, Trail ${clean.trailingMode.shortLabel})."
                        )).takeLast(200)
                    )
                }
                if (!symbolChanged && cached15mCandles.isNotEmpty()) {
                    process15mLocked(cached15mCandles, isClosedEvent = false)
                }
                persistCurrentLocked()
            }
            onMessage("Bot settings saved.")
        }
    }

    fun confirmAndEnableLiveMode() {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                val updatedCfg = _state.value.config.copy(executionMode = EmaTrendlineExecutionMode.LIVE)
                _state.update {
                    it.copy(
                        config = updatedCfg,
                        liveModeConfirmed = true,
                        decisionLogs = (it.decisionLogs + DecisionLogEntry(
                            System.currentTimeMillis(), System.currentTimeMillis(), updatedCfg.symbol, "RISK",
                            "Live Trading explicitly enabled by user. Orders require active broker/backend connection."
                        )).takeLast(200)
                    )
                }
                persistCurrentLocked()
            }
            onMessage("Live Trading mode enabled — ensure your backend/broker is connected.")
        }
    }

    fun resetConfigToDefaults() {
        updateConfig(EmaTrendlineConfig())
    }

    fun clearTradeHistory() {
        scope.launch {
            mutex.withLock {
                initializeLocked()
                usedSetupKeys.clear()
                signalMarkers.clear()
                _state.update {
                    it.copy(
                        closedTrades = emptyList(),
                        decisionLogs = emptyList(),
                        dailyStats = DailyRiskStats(),
                        stats = EmaTrendlinePerformanceStats()
                    )
                }
                persistCurrentLocked()
            }
            onMessage("200 EMA bot history cleared.")
        }
    }

    fun runBacktest(
        candles15m: List<OhlcvCandle>,
        params: BacktestParams,
        datasetLabel: String,
        candles1m: List<OhlcvCandle> = emptyList()
    ) {
        backtestJob?.cancel()
        _state.update { it.copy(isBacktesting = true, backtestError = null) }
        val cfg = _state.value.config
        val source15m = candles15m.ifEmpty { cached15mCandles }
        val source1m = candles1m.ifEmpty { cached1mCandles }
        backtestJob = scope.launch(Dispatchers.Default) {
            val report = EmaTrendlineBacktester.run(
                candles15mRaw = source15m,
                config = cfg,
                params = params,
                datasetLabel = datasetLabel,
                candles1mRaw = source1m
            )
            _state.update {
                it.copy(
                    isBacktesting = false,
                    latestBacktest = report,
                    backtestError = report.errorMessage
                )
            }
            if (report.errorMessage == null) {
                onMessage("Backtest done: ${report.stats.totalTrades} trades, Net ${String.format(Locale.US, "%+.2f", report.stats.netProfitUsd)} USD")
            }
        }
    }

    fun cancelBacktest() {
        backtestJob?.cancel()
        _state.update { it.copy(isBacktesting = false) }
    }

    private suspend fun initializeLocked() {
        if (!initialized) {
            val saved = persistence.load()
            usedSetupKeys.clear()
            usedSetupKeys.addAll(saved.usedSetupKeys)
            _state.value = EmaTrendlineRuntimeState(
                config = saved.config,
                isEnabled = saved.isEnabled,
                isPaused = saved.isPaused,
                emergencyStopped = saved.emergencyStopped,
                liveModeConfirmed = saved.liveModeConfirmed,
                lastProcessed15mBarMs = saved.lastProcessed15mBarMs,
                openTrades = saved.openTrades,
                closedTrades = saved.closedTrades,
                decisionLogs = saved.decisionLogs,
                dailyStats = saved.dailyStats,
                stats = EmaTrendlineBacktester.computePerformanceStats(saved.closedTrades, effectiveEquityUsd(saved.config.executionMode)),
                status = when {
                    saved.emergencyStopped -> BotExecutionStatus.EMERGENCY_STOPPED
                    saved.isPaused -> BotExecutionStatus.PAUSED
                    saved.isEnabled -> BotExecutionStatus.WAITING_FOR_SETUP
                    else -> BotExecutionStatus.STOPPED
                }
            )
            initialized = true
        }
    }

    private suspend fun persistCurrentLocked() {
        val st = _state.value
        persistence.save(
            PersistedEmaTrendlineSnapshot(
                config = st.config,
                isEnabled = st.isEnabled,
                isPaused = st.isPaused,
                emergencyStopped = st.emergencyStopped,
                liveModeConfirmed = st.liveModeConfirmed,
                lastProcessed15mBarMs = st.lastProcessed15mBarMs,
                openTrades = st.openTrades,
                closedTrades = st.closedTrades,
                decisionLogs = st.decisionLogs,
                usedSetupKeys = usedSetupKeys.toSet(),
                dailyStats = st.dailyStats
            )
        )
    }

    private fun rollDailyStats(existing: DailyRiskStats, timestampMs: Long): DailyRiskStats {
        val key = dayFormatter.format(Instant.ofEpochMilli(timestampMs))
        return if (existing.dayKeyUtc == key) existing else DailyRiskStats(dayKeyUtc = key)
    }

    private fun MarketCandle.toOhlcv() = OhlcvCandle(
        timestampMs = openTimeEpochMs,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume
    )

    private fun effectiveEquityUsd(mode: EmaTrendlineExecutionMode): Double {
        val raw = accountEquityProvider()
        return when {
            raw.isFinite() && raw > 0.0 -> raw.coerceAtLeast(100.0)
            mode == EmaTrendlineExecutionMode.PAPER -> DEFAULT_PAPER_EQUITY_USD
            else -> 100.0
        }
    }

    private fun formatPrice(price: Double, symbol: String): String {
        val s = symbol.uppercase(Locale.US)
        val digits = when {
            s.contains("JPY") -> 3
            s.contains("EUR") || s.contains("GBP") || s.contains("AUD") -> 5
            else -> 2
        }
        return String.format(Locale.US, "%.${digits}f", price)
    }

    companion object {
        const val DEFAULT_PAPER_EQUITY_USD = 10_000.0
    }
}
