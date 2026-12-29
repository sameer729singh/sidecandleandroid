package com.sidecandle.app.marketdata

import com.sidecandle.app.alerts.AlertRuntimeCoordinator
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeCoordinator
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.domain.DirectionPermission
import com.sidecandle.app.domain.LogicOperator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class StrategyEvalResult(
    val signalId: String,
    val direction: String, // "BUY", "SELL", "HOLD"
    val strategyName: String,
    val symbol: String,
    val timeframe: ChartTimeframe,
    val candleOpenTimeEpochMs: Long,
    val price: Double,
    val reason: String,
    val marketTrend: String,
    val isConfirmedClose: Boolean,
    val stopLossPrice: Double?,
    val takeProfitPrice: Double?
)

data class ChartMonitorState(
    val isMonitoringRequested: Boolean = false,
    val isPaused: Boolean = false,
    val activeStrategiesCount: Int = 0,
    val evaluationModeLabel: String = "Candle Close (Anti-Repaint)",
    val lastEvaluationEpochMs: Long = 0L,
    val lastEvaluatedSymbol: String = "--",
    val lastEvaluatedTimeframe: String = "--",
    val lastSignalSummary: String = "Waiting for next verified candle close",
    val marketTrendLabel: String = "Neutral",
    val latestEma9: Double? = null,
    val latestEma21: Double? = null,
    val latestEma50: Double? = null,
    val latestEma200: Double? = null,
    val latestRsi14: Double? = null,
    val signalMarkers: List<ChartSignalMarker> = emptyList(),
    val conditionsBeingChecked: String = "Idle — start monitoring to inspect EMA / RSI / Breakout conditions",
    val currentActivityLabel: String = "Monitoring stopped",
    val nextActionLabel: String = "Tap Start Monitoring to begin live market scanning",
    val lastSignalDirection: String? = null,
    val lastSignalPrice: Double? = null,
    val lastSignalStrategy: String? = null
) {
    /**
     * Never reports MONITORING ACTIVE when the underlying market feed is disconnected or stale.
     */
    fun isEffectivelyActive(feedHealth: MarketFeedHealth, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return isMonitoringRequested && !isPaused && feedHealth.isHealthy(nowMillis)
    }

    fun statusBadgeLabel(feedHealth: MarketFeedHealth, nowMillis: Long = System.currentTimeMillis()): String = when {
        !isMonitoringRequested -> "MONITORING STOPPED"
        isPaused -> "MONITORING PAUSED"
        !feedHealth.isHealthy(nowMillis) -> "FEED DISCONNECTED"
        else -> "MONITORING ACTIVE"
    }
}

/**
 * Native In-App Strategy Monitoring Engine with strict anti-repainting protection.
 *
 * - Evaluates Strategies A (EMA 9/21 Crossover), B (RSI 14), C (PDH/PDL Breakout),
 *   D (Combined EMA 9/21 + RSI), custom visual rules, and isolated `:strategy_sandbox` scripts
 *   using the exact same [ChartIndicatorEngine] math displayed on the chart.
 * - Default mode waits for confirmed candle close and locks each (symbol, timeframe, candleOpenMs, strategyId)
 *   so signals never repaint or duplicate.
 */
class InAppChartStrategyEngine(
    private val marketDataEngine: MarketDataEngine,
    private val repository: SideCandleRepository,
    private val preferences: SideCandlePreferencesRepository,
    private val alertCoordinator: AlertRuntimeCoordinator,
    private val customStrategyCoordinator: CustomStrategyRuntimeCoordinator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(ChartMonitorState())
    val state: StateFlow<ChartMonitorState> = _state.asStateFlow()

    private val lockedCandleKeys = ConcurrentHashMap<String, Boolean>()
    private val lastSignalTimestampByGroup = ConcurrentHashMap<String, Long>()
    private var collectorJob: Job? = null
    private var lastMonitorHeartbeatMs = 0L

    @Volatile
    var onBotActivityEvent: ((stage: String, symbol: String, message: String, severity: String, currentActivity: String?, nextAction: String?) -> Unit)? = null

    fun startMonitoring() {
        val snapNow = marketDataEngine.snapshot.value
        _state.update {
            it.copy(
                isMonitoringRequested = true,
                isPaused = false,
                currentActivityLabel = "Monitoring ${snapNow.symbol} (${snapNow.timeframe.label})",
                nextActionLabel = "Waiting for verified candle confirmation"
            )
        }
        onBotActivityEvent?.invoke(
            "MONITOR",
            snapNow.symbol,
            "Monitoring ${snapNow.symbol} ${snapNow.timeframe.label} live chart stream.",
            "INFO",
            "Monitoring ${snapNow.symbol} ${snapNow.timeframe.label}",
            "Evaluating enabled strategy indicators"
        )
        marketDataEngine.ensureStarted()
        if (collectorJob == null || collectorJob?.isActive != true) {
            collectorJob = scope.launch {
                launch {
                    marketDataEngine.candleClosedEvents.collect { evt ->
                        val st = _state.value
                        if (st.isMonitoringRequested && !st.isPaused) {
                            processEvaluationCycle(
                                symbol = evt.symbol,
                                timeframe = evt.timeframe,
                                candles = evt.allCandles,
                                previousDayHigh = evt.previousDayHigh,
                                previousDayLow = evt.previousDayLow,
                                isConfirmedClose = true
                            )
                        }
                    }
                }
                launch {
                    marketDataEngine.liveTickEvents.collect { evt ->
                        val st = _state.value
                        val cwPrefs = preferences.getChartWorkspacePrefsSnapshot()
                        updateTelemetryIndicatorsOnly(evt.allCandles, cwPrefs.rsiPeriod, cwPrefs.evaluateOnTick)
                        if (st.isMonitoringRequested && !st.isPaused) {
                            alertCoordinator.onLiveChartPriceTick(
                                symbol = evt.symbol,
                                timeframe = evt.timeframe.label,
                                livePrice = evt.tick.lastPrice,
                                marketTrend = _state.value.marketTrendLabel
                            )
                            if (cwPrefs.evaluateOnTick) {
                                processEvaluationCycle(
                                    symbol = evt.symbol,
                                    timeframe = evt.timeframe,
                                    candles = evt.allCandles,
                                    previousDayHigh = evt.previousDayHigh,
                                    previousDayLow = evt.previousDayLow,
                                    isConfirmedClose = false
                                )
                            }
                        }
                    }
                }
            }
        }
        // Trigger an immediate indicator & active bot count snapshot refresh on currently loaded candles
        scope.launch {
            val enabledBots = repository.getStrategiesSnapshot().count { it.isEnabled } +
                repository.getCustomStrategiesSnapshot().count { it.isEnabled && !it.isPaused }
            _state.update { it.copy(activeStrategiesCount = enabledBots) }
            val snap = marketDataEngine.snapshot.value
            if (snap.candles.size >= 2) {
                val cwPrefs = preferences.getChartWorkspacePrefsSnapshot()
                updateTelemetryIndicatorsOnly(snap.candles, cwPrefs.rsiPeriod, cwPrefs.evaluateOnTick)
            }
        }
    }

    fun pauseMonitoring() {
        val sym = marketDataEngine.snapshot.value.symbol
        _state.update {
            it.copy(
                isPaused = true,
                currentActivityLabel = "Monitoring paused on $sym",
                nextActionLabel = "Tap Resume to continue live evaluation"
            )
        }
        onBotActivityEvent?.invoke(
            "MONITOR",
            sym,
            "Strategy monitoring paused by user.",
            "WARN",
            "Monitoring paused on $sym",
            "Tap Resume to continue"
        )
    }

    fun resumeMonitoring() {
        if (_state.value.isMonitoringRequested) {
            val snap = marketDataEngine.snapshot.value
            _state.update {
                it.copy(
                    isPaused = false,
                    currentActivityLabel = "Monitoring ${snap.symbol} (${snap.timeframe.label})",
                    nextActionLabel = "Waiting for next candle confirmation"
                )
            }
            onBotActivityEvent?.invoke(
                "MONITOR",
                snap.symbol,
                "Resumed live monitoring on ${snap.symbol} ${snap.timeframe.label}.",
                "INFO",
                "Monitoring ${snap.symbol} ${snap.timeframe.label}",
                "Checking live strategy conditions"
            )
        } else {
            startMonitoring()
        }
    }

    fun stopMonitoring() {
        val sym = marketDataEngine.snapshot.value.symbol
        _state.update {
            it.copy(
                isMonitoringRequested = false,
                isPaused = false,
                currentActivityLabel = "Monitoring stopped",
                nextActionLabel = "Tap Start Monitoring to resume"
            )
        }
        onBotActivityEvent?.invoke(
            "MONITOR",
            sym,
            "Strategy monitoring stopped.",
            "WARN",
            "Monitoring stopped",
            "Idle"
        )
        collectorJob?.cancel()
        collectorJob = null
    }

    private fun updateTelemetryIndicatorsOnly(
        candles: List<MarketCandle>,
        rsiPeriod: Int,
        evaluateOnTick: Boolean
    ) {
        if (candles.size < 2) return
        val ind = ChartIndicatorEngine.computeAll(candles, rsiPeriod = rsiPeriod)
        val e9 = ind.ema9.lastOrNull()?.value
        val e21 = ind.ema21.lastOrNull()?.value
        val e50 = ind.ema50.lastOrNull()?.value
        val e200 = ind.ema200.lastOrNull()?.value
        val rsiVal = ind.rsi.lastOrNull()?.value
        val trend = inferTrend(e9, e21, e50, e200)
        _state.update {
            it.copy(
                evaluationModeLabel = if (evaluateOnTick) "Provisional (Intrabar)" else "Candle Close (Anti-Repaint)",
                marketTrendLabel = trend,
                latestEma9 = e9,
                latestEma21 = e21,
                latestEma50 = e50,
                latestEma200 = e200,
                latestRsi14 = rsiVal
            )
        }
    }

    private suspend fun processEvaluationCycle(
        symbol: String,
        timeframe: ChartTimeframe,
        candles: List<MarketCandle>,
        previousDayHigh: Double?,
        previousDayLow: Double?,
        isConfirmedClose: Boolean
    ) {
        val snap = marketDataEngine.snapshot.value
        if (!snap.feedHealth.isHealthy()) return

        // Use closed bars strictly for anti-repainting confirmed evaluation
        val evalCandles = if (isConfirmedClose) {
            candles.filter { it.isClosed }.ifEmpty { candles.dropLast(1) }
        } else {
            candles
        }
        if (evalCandles.size < 3) return

        val cwPrefs = preferences.getChartWorkspacePrefsSnapshot()
        val strategies = repository.getStrategiesSnapshot().filter { it.isEnabled }
        val customStrategies = repository.getCustomStrategiesSnapshot().filter { it.isEnabled && !it.isPaused }
        val now = System.currentTimeMillis()
        val indicators = ChartIndicatorEngine.computeAll(evalCandles, rsiPeriod = cwPrefs.rsiPeriod)
        val trend = inferTrend(
            indicators.ema9.lastOrNull()?.value,
            indicators.ema21.lastOrNull()?.value,
            indicators.ema50.lastOrNull()?.value,
            indicators.ema200.lastOrNull()?.value
        )

        val matchingStrategies = strategies.filter { matchesSymbolAndTimeframe(it, symbol, timeframe) }
        val cooldownMs = cwPrefs.signalCooldownSec.coerceAtLeast(10) * 1000L
        val e9 = indicators.ema9.lastOrNull()?.value
        val e21 = indicators.ema21.lastOrNull()?.value
        val rsi = indicators.rsi.lastOrNull()?.value
        val conditionsSummary = buildString {
            append("EMA9 ${fmt(e9)} vs EMA21 ${fmt(e21)} • RSI14 ${fmt(rsi)}")
            if (matchingStrategies.isNotEmpty()) {
                append(" • Active: ${matchingStrategies.joinToString(", ") { it.name.take(18) }}")
            }
        }
        val shouldEmitHeartbeat = isConfirmedClose || (now - lastMonitorHeartbeatMs >= 30_000L)
        if (shouldEmitHeartbeat) {
            lastMonitorHeartbeatMs = now
            onBotActivityEvent?.invoke(
                "INDICATOR",
                symbol,
                "Checked $symbol ${timeframe.label}: EMA9=${fmt(e9)}, EMA21=${fmt(e21)}, RSI=${fmt(rsi)} (${matchingStrategies.size + customStrategies.size} active).",
                "INFO",
                "Checking ${matchingStrategies.firstOrNull()?.name ?: "indicators"} on $symbol ${timeframe.label}",
                if (isConfirmedClose) "Waiting for next candle close" else "Monitoring intrabar ticks"
            )
        }

        for (strategy in matchingStrategies) {
            val result = evaluateVisualStrategy(
                strategy = strategy,
                symbol = symbol,
                timeframe = timeframe,
                candles = evalCandles,
                indicators = indicators,
                previousDayHigh = previousDayHigh,
                previousDayLow = previousDayLow,
                isConfirmedClose = isConfirmedClose
            ) ?: continue

            if (result.direction == "BUY" || result.direction == "SELL") {
                val barLockKey = "${strategy.id}|$symbol|${timeframe.code}|${result.candleOpenTimeEpochMs}|${result.direction}"
                if (isConfirmedClose && lockedCandleKeys.putIfAbsent(barLockKey, true) != null) {
                    continue
                }
                val groupKey = "${strategy.id}|$symbol|${timeframe.code}"
                val lastAt = lastSignalTimestampByGroup[groupKey] ?: 0L
                if (now - lastAt < cooldownMs) continue
                lastSignalTimestampByGroup[groupKey] = now

                addChartMarker(
                    ChartSignalMarker(
                        id = result.signalId,
                        symbol = symbol,
                        timeframeCode = timeframe.code,
                        candleTimeEpochSec = result.candleOpenTimeEpochMs / 1000L,
                        direction = result.direction,
                        price = result.price,
                        label = "${result.direction} (${strategy.name.take(14)})",
                        strategyName = strategy.name,
                        isConfirmedClose = isConfirmedClose
                    )
                )

                alertCoordinator.onLiveChartStrategySignal(
                    signalId = result.signalId,
                    symbol = symbol,
                    timeframe = timeframe.label,
                    direction = result.direction,
                    strategyName = strategy.name,
                    price = result.price,
                    stopLossPrice = result.stopLossPrice,
                    takeProfitPrice = result.takeProfitPrice,
                    reason = result.reason,
                    marketCondition = result.marketTrend,
                    isConfirmedClose = isConfirmedClose
                )

                _state.update {
                    it.copy(
                        lastSignalSummary = "${result.direction} $symbol @ ${SmartAlertEngine.formatPrice(result.price)} (${strategy.name})",
                        lastSignalDirection = result.direction,
                        lastSignalPrice = result.price,
                        lastSignalStrategy = strategy.name,
                        currentActivityLabel = "${result.direction} condition detected (${strategy.name})",
                        nextActionLabel = "Passed signal to Side Candle Broker pipeline"
                    )
                }
            }
        }

        // Also evaluate sandboxed custom-code strategies on the exact same verified candles
        if (customStrategies.isNotEmpty()) {
            val lastClose = evalCandles.last().close
            customStrategyCoordinator.onLiveMarketCandles(
                symbol = symbol,
                timeframe = timeframe,
                marketCandles = evalCandles,
                latestPrice = lastClose,
                nowMillis = now,
                onSignalEmitted = { stratName, dir, price, _ ->
                    addChartMarker(
                        ChartSignalMarker(
                            id = "SC-CUSTOM-${symbol}-${timeframe.code}-${evalCandles.last().openTimeEpochMs}-$dir",
                            symbol = symbol,
                            timeframeCode = timeframe.code,
                            candleTimeEpochSec = evalCandles.last().openTimeEpochSec,
                            direction = dir,
                            price = price,
                            label = "$dir ($stratName)",
                            strategyName = stratName,
                            isConfirmedClose = isConfirmedClose
                        )
                    )
                }
            )
        }

        _state.update {
            it.copy(
                activeStrategiesCount = strategies.size + customStrategies.size,
                lastEvaluationEpochMs = now,
                lastEvaluatedSymbol = symbol,
                lastEvaluatedTimeframe = timeframe.label,
                marketTrendLabel = trend,
                latestEma9 = e9,
                latestEma21 = e21,
                latestEma50 = indicators.ema50.lastOrNull()?.value,
                latestEma200 = indicators.ema200.lastOrNull()?.value,
                latestRsi14 = rsi,
                conditionsBeingChecked = conditionsSummary,
                currentActivityLabel = "Monitoring $symbol (${timeframe.label}) • ${matchingStrategies.size + customStrategies.size} active",
                nextActionLabel = if (cwPrefs.evaluateOnTick) "Evaluating live intrabar updates" else "Waiting for confirmed candle close"
            )
        }
    }

    private fun addChartMarker(marker: ChartSignalMarker) {
        _state.update { cur ->
            val updated = (cur.signalMarkers.filterNot { it.id == marker.id } + marker).takeLast(40)
            cur.copy(signalMarkers = updated)
        }
    }

    companion object {
        fun inferTrend(ema9: Double?, ema21: Double?, ema50: Double?, ema200: Double?): String = when {
            ema9 != null && ema21 != null && ema9 > ema21 && (ema50 == null || ema200 == null || ema50 >= ema200) -> "Bullish"
            ema9 != null && ema21 != null && ema9 < ema21 && (ema50 == null || ema200 == null || ema50 <= ema200) -> "Bearish"
            ema50 != null && ema200 != null -> if (ema50 > ema200) "Bullish" else "Bearish"
            else -> "Neutral"
        }

        fun matchesSymbolAndTimeframe(strategy: StrategyEntity, symbol: String, timeframe: ChartTimeframe): Boolean {
            val sSym = strategy.symbol.trim().uppercase(Locale.US)
            val symMatch = sSym.isEmpty() || sSym == "ALL" || sSym == "*" || sSym == symbol.uppercase(Locale.US)
            val sTf = strategy.timeframe.trim()
            val tfMatch = sTf.isEmpty() || sTf.equals("ALL", ignoreCase = true) ||
                ChartTimeframe.fromCode(sTf) == timeframe
            return symMatch && tfMatch
        }

        /**
         * Pure-JVM deterministic visual strategy evaluator supporting:
         * - Strategy A: EMA 9 / EMA 21 Crossover
         * - Strategy B: RSI 14 Oversold / Overbought
         * - Strategy C: Previous Day High / Low (PDH / PDL) Breakout
         * - Strategy D: Combined EMA 9/21 + RSI Momentum
         * - Plus EMA 50/200, MACD, Candle Direction, Support/Resistance rules.
         */
        fun evaluateVisualStrategy(
            strategy: StrategyEntity,
            symbol: String,
            timeframe: ChartTimeframe,
            candles: List<MarketCandle>,
            indicators: ComputedIndicators,
            previousDayHigh: Double?,
            previousDayLow: Double?,
            isConfirmedClose: Boolean
        ): StrategyEvalResult? {
            if (candles.size < 2) return null
            val last = candles.last()
            val dirPerm = runCatching { DirectionPermission.valueOf(strategy.directionPermission) }
                .getOrDefault(DirectionPermission.BOTH)
            val useOr = strategy.logicOperator.equals(LogicOperator.OR.name, ignoreCase = true)

            val buyRules = strategy.buyConditions.split("|").map { it.trim() }.filter { it.isNotEmpty() }
            val sellRules = strategy.sellConditions.split("|").map { it.trim() }.filter { it.isNotEmpty() }

            val buyMatched = if (dirPerm != DirectionPermission.SELL_ONLY && buyRules.isNotEmpty()) {
                val results = buyRules.map { evaluateSingleRule(it, candles, indicators, previousDayHigh, previousDayLow) }
                if (useOr) results.any { it.first } else results.all { it.first }
            } else false

            val sellMatched = if (dirPerm != DirectionPermission.BUY_ONLY && sellRules.isNotEmpty()) {
                val results = sellRules.map { evaluateSingleRule(it, candles, indicators, previousDayHigh, previousDayLow) }
                if (useOr) results.any { it.first } else results.all { it.first }
            } else false

            val direction = when {
                buyMatched && !sellMatched -> "BUY"
                sellMatched && !buyMatched -> "SELL"
                else -> return null
            }

            val matchedDescriptions = (if (direction == "BUY") buyRules else sellRules)
                .map { evaluateSingleRule(it, candles, indicators, previousDayHigh, previousDayLow) }
                .filter { it.first }
                .map { it.second }

            val (sl, tp) = SmartAlertEngine.calculateConfiguredLevels(
                symbol = symbol,
                direction = direction,
                entryPrice = last.close,
                stopLossPoints = strategy.stopLossPoints,
                takeProfitPoints = strategy.takeProfitPoints
            )

            val trend = inferTrend(
                indicators.ema9.lastOrNull()?.value,
                indicators.ema21.lastOrNull()?.value,
                indicators.ema50.lastOrNull()?.value,
                indicators.ema200.lastOrNull()?.value
            )
            val confirmLabel = if (isConfirmedClose) "Confirmed candle close" else "Provisional intrabar tick"
            val signalId = "SC-SIG-${symbol.uppercase(Locale.US)}-${timeframe.code}-${last.openTimeEpochMs}-$direction-${strategy.id}"

            return StrategyEvalResult(
                signalId = signalId,
                direction = direction,
                strategyName = strategy.name,
                symbol = symbol,
                timeframe = timeframe,
                candleOpenTimeEpochMs = last.openTimeEpochMs,
                price = last.close,
                reason = "${matchedDescriptions.joinToString(" • ")} ($confirmLabel).",
                marketTrend = trend,
                isConfirmedClose = isConfirmedClose,
                stopLossPrice = sl,
                takeProfitPrice = tp
            )
        }

        private fun evaluateSingleRule(
            ruleText: String,
            candles: List<MarketCandle>,
            ind: ComputedIndicators,
            pdh: Double?,
            pdl: Double?
        ): Pair<Boolean, String> {
            val r = ruleText.lowercase(Locale.US)
            val last = candles.last()
            val prev = candles[candles.lastIndex - 1]
            val e9Cur = ind.ema9.lastOrNull()?.value
            val e9Prev = ind.ema9.getOrNull(ind.ema9.lastIndex - 1)?.value
            val e21Cur = ind.ema21.lastOrNull()?.value
            val e21Prev = ind.ema21.getOrNull(ind.ema21.lastIndex - 1)?.value
            val e50Cur = ind.ema50.lastOrNull()?.value
            val e200Cur = ind.ema200.lastOrNull()?.value
            val rsiCur = ind.rsi.lastOrNull()?.value
            val rsiPrev = ind.rsi.getOrNull(ind.rsi.lastIndex - 1)?.value
            val macdCur = ind.macd.lastOrNull()
            val macdPrev = ind.macd.getOrNull(ind.macd.lastIndex - 1)

            return when {
                r.contains("ema 9") && r.contains("ema 21") && (r.contains("above") || r.contains("bullish")) -> {
                    val requireCross = r.contains("cross") || r.contains("bullish")
                    val ok = if (requireCross) {
                        e9Cur != null && e21Cur != null && e9Prev != null && e21Prev != null &&
                            e9Prev <= e21Prev && e9Cur > e21Cur
                    } else {
                        e9Cur != null && e21Cur != null && e9Cur > e21Cur
                    }
                    val verb = if (requireCross) "crossed above" else "above"
                    ok to "EMA 9 (${fmt(e9Cur)}) $verb EMA 21 (${fmt(e21Cur)})"
                }
                r.contains("ema 9") && r.contains("ema 21") && (r.contains("below") || r.contains("bearish")) -> {
                    val requireCross = r.contains("cross") || r.contains("bearish")
                    val ok = if (requireCross) {
                        e9Cur != null && e21Cur != null && e9Prev != null && e21Prev != null &&
                            e9Prev >= e21Prev && e9Cur < e21Cur
                    } else {
                        e9Cur != null && e21Cur != null && e9Cur < e21Cur
                    }
                    val verb = if (requireCross) "crossed below" else "below"
                    ok to "EMA 9 (${fmt(e9Cur)}) $verb EMA 21 (${fmt(e21Cur)})"
                }
                r.contains("ema 50") && r.contains("ema 200") && r.contains("above") -> {
                    val ok = e50Cur != null && e200Cur != null && e50Cur > e200Cur
                    ok to "EMA 50 (${fmt(e50Cur)}) > EMA 200 (${fmt(e200Cur)})"
                }
                r.contains("ema 50") && r.contains("ema 200") && r.contains("below") -> {
                    val ok = e50Cur != null && e200Cur != null && e50Cur < e200Cur
                    ok to "EMA 50 (${fmt(e50Cur)}) < EMA 200 (${fmt(e200Cur)})"
                }
                r.contains("close above ema 50") -> {
                    val ok = e50Cur != null && last.close > e50Cur
                    ok to "Close (${fmt(last.close)}) > EMA 50 (${fmt(e50Cur)})"
                }
                r.contains("close below ema 50") -> {
                    val ok = e50Cur != null && last.close < e50Cur
                    ok to "Close (${fmt(last.close)}) < EMA 50 (${fmt(e50Cur)})"
                }
                r.contains("rsi oversold") || r.contains("< 30") || r.contains("rsi below 30") -> {
                    val ok = rsiCur != null && ((rsiPrev != null && rsiPrev <= 30.0 && rsiCur > 30.0) || rsiCur < 30.0)
                    ok to "RSI 14 oversold reversal (${fmt(rsiCur)})"
                }
                r.contains("rsi overbought") || r.contains("> 70") || r.contains("rsi above 70") -> {
                    val ok = rsiCur != null && ((rsiPrev != null && rsiPrev >= 70.0 && rsiCur < 70.0) || rsiCur > 70.0)
                    ok to "RSI 14 overbought reversal (${fmt(rsiCur)})"
                }
                r.contains("rsi above 50") -> {
                    val ok = rsiCur != null && rsiCur > 50.0
                    ok to "RSI 14 (${fmt(rsiCur)}) > 50"
                }
                r.contains("rsi below 50") -> {
                    val ok = rsiCur != null && rsiCur < 50.0
                    ok to "RSI 14 (${fmt(rsiCur)}) < 50"
                }
                r.contains("macd bullish") -> {
                    val ok = macdCur != null && macdPrev != null &&
                        macdPrev.macd <= macdPrev.signal && macdCur.macd > macdCur.signal
                    ok to "MACD bullish crossover"
                }
                r.contains("macd bearish") -> {
                    val ok = macdCur != null && macdPrev != null &&
                        macdPrev.macd >= macdPrev.signal && macdCur.macd < macdCur.signal
                    ok to "MACD bearish crossover"
                }
                r.contains("previous day high") || r.contains("pdh") -> {
                    val ok = pdh != null && prev.close <= pdh && last.close > pdh
                    ok to "Breakout above PDH (${fmt(pdh)})"
                }
                r.contains("previous day low") || r.contains("pdl") -> {
                    val ok = pdl != null && prev.close >= pdl && last.close < pdl
                    ok to "Breakdown below PDL (${fmt(pdl)})"
                }
                r.contains("bullish candle") -> {
                    val ok = last.close > last.open
                    ok to "Bullish candle close"
                }
                r.contains("bearish candle") -> {
                    val ok = last.close < last.open
                    ok to "Bearish candle close"
                }
                r.contains("support") -> {
                    val sup = ind.supportResistance.firstOrNull { !it.isResistance }
                    val ok = sup != null && last.low <= sup.price * 1.0015 && last.close > sup.price
                    ok to "Bounce off Support (${fmt(sup?.price)})"
                }
                r.contains("resistance") -> {
                    val res = ind.supportResistance.firstOrNull { it.isResistance }
                    val ok = res != null && last.high >= res.price * 0.9985 && last.close < res.price
                    ok to "Rejection at Resistance (${fmt(res?.price)})"
                }
                r.contains("price") && (r.contains("crosses") || r.contains("above") || r.contains("below")) -> {
                    val level = Regex("""(\d+(?:\.\d+)?)""").find(r)?.value?.toDoubleOrNull()
                    if (level != null && level > 0.0) {
                        val ok = when {
                            r.contains("below") -> prev.close >= level && last.close < level
                            r.contains("above") -> prev.close <= level && last.close > level
                            else -> (prev.close <= level && last.close > level) || (prev.close >= level && last.close < level)
                        }
                        ok to "Price crossed level ${fmt(level)}"
                    } else {
                        false to ruleText
                    }
                }
                else -> false to ruleText
            }
        }

        private fun fmt(v: Double?): String =
            if (v == null) "--" else String.format(Locale.US, "%.2f", v)
    }
}
