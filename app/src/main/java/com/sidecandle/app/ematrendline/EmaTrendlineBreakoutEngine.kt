package com.sidecandle.app.ematrendline

import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.TechnicalIndicators
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM, deterministic, non-repainting strategy engine for the
 * "200 EMA Trendline Breakout" 15-minute trading system.
 *
 * Reuses Side Candle's existing [TechnicalIndicators.ema] and [TechnicalIndicators.atr]
 * calculations and never looks ahead of the current closed candle index.
 */
object EmaTrendlineBreakoutEngine {

    /**
     * Computes EMA 9, EMA 20, EMA 200, and ATR 14 on the provided closed candle sequence.
     */
    data class IndicatorSeries(
        val emaFast: List<Double>,
        val emaMid: List<Double>,
        val emaTrend: List<Double>,
        val atr: List<Double>
    )

    fun computeSeries(candles: List<OhlcvCandle>, config: EmaTrendlineConfig): IndicatorSeries {
        val closes = candles.map { it.close }
        return IndicatorSeries(
            emaFast = TechnicalIndicators.ema(closes, config.emaFastPeriod),
            emaMid = TechnicalIndicators.ema(closes, config.emaMidPeriod),
            emaTrend = TechnicalIndicators.ema(closes, config.emaTrendPeriod),
            atr = TechnicalIndicators.atr(candles, config.atrPeriod)
        )
    }

    /**
     * Detects strictly non-repainting wick-to-wick pivot highs and pivot lows.
     *
     * A pivot at bar `i` is ONLY emitted when `i + pivotLength <= lastIdx`
     * (meaning `pivotLength` subsequent candles have already fully closed).
     */
    fun detectConfirmedPivots(
        candles: List<OhlcvCandle>,
        pivotLength: Int,
        maxBarIndexInclusive: Int = candles.lastIndex
    ): List<ConfirmedPivot> {
        val p = pivotLength.coerceAtLeast(2)
        val lastIdx = min(candles.lastIndex, maxBarIndexInclusive)
        if (lastIdx < p * 2) return emptyList()

        val pivots = ArrayList<ConfirmedPivot>()
        for (i in p..(lastIdx - p)) {
            val cur = candles[i]
            var isHigh = true
            var isLow = true
            for (j in (i - p)..(i + p)) {
                if (j == i) continue
                // Strict comparison on one side prevents flat plateaus from emitting duplicate pivots
                if (candles[j].high > cur.high || (j < i && candles[j].high >= cur.high)) {
                    isHigh = false
                }
                if (candles[j].low < cur.low || (j < i && candles[j].low <= cur.low)) {
                    isLow = false
                }
                if (!isHigh && !isLow) break
            }
            if (isHigh) {
                pivots += ConfirmedPivot(
                    barIndex = i,
                    timeEpochSec = cur.timestampMs / 1000L,
                    price = cur.high,
                    isHigh = true,
                    confirmedAtBarIndex = i + p
                )
            }
            if (isLow) {
                pivots += ConfirmedPivot(
                    barIndex = i,
                    timeEpochSec = cur.timestampMs / 1000L,
                    price = cur.low,
                    isHigh = false,
                    confirmedAtBarIndex = i + p
                )
            }
        }
        return pivots
    }

    /**
     * Evaluates the directional bias and sideways-chop filter at [barIndex].
     */
    fun evaluateBias(
        candles: List<OhlcvCandle>,
        series: IndicatorSeries,
        barIndex: Int,
        config: EmaTrendlineConfig
    ): Pair<TrendBias, String> {
        if (barIndex < config.emaTrendPeriod) {
            return TrendBias.WARMING_UP to "Warming up 200 EMA (${barIndex + 1}/${config.emaTrendPeriod + 1} closed 15m bars)"
        }
        val close = candles[barIndex].close
        val ema200 = series.emaTrend[barIndex]
        val ema9 = series.emaFast[barIndex]
        val ema20 = series.emaMid[barIndex]
        val atr = series.atr[barIndex].coerceAtLeast(1e-9)

        val lookbackIdx = (barIndex - config.emaSlopeLookbackBars).coerceAtLeast(0)
        val emaSlopeAtrRatio = abs(ema200 - series.emaTrend[lookbackIdx]) / atr
        val atrPercent = (atr / close.coerceAtLeast(1e-9)) * 100.0
        val distFromEma200Atr = abs(close - ema200) / atr
        val emaSepAtr = abs(ema9 - ema20) / atr

        if (config.enableChopFilter) {
            if (atrPercent < config.minAtrPercentOfPrice) {
                return TrendBias.CHOP to String.format(
                    Locale.US,
                    "Rejected: ATR volatility too low (%.3f%% < %.3f%%)",
                    atrPercent, config.minAtrPercentOfPrice
                )
            }
            if (emaSlopeAtrRatio < config.minEma200SlopeAtrRatio) {
                return TrendBias.CHOP to String.format(
                    Locale.US,
                    "Rejected: 200 EMA is flat (slope %.2f < %.2f ATR)",
                    emaSlopeAtrRatio, config.minEma200SlopeAtrRatio
                )
            }
            if (distFromEma200Atr < config.minDistanceFromEma200Atr) {
                return TrendBias.CHOP to String.format(
                    Locale.US,
                    "Rejected: price too close to 200 EMA (%.2f < %.2f ATR)",
                    distFromEma200Atr, config.minDistanceFromEma200Atr
                )
            }
            if (config.enableEmaSeparationFilter && emaSepAtr < config.minEma9To20SeparationAtr) {
                return TrendBias.CHOP to String.format(
                    Locale.US,
                    "Rejected: 9/20 EMA tangled (%.2f < %.2f ATR)",
                    emaSepAtr, config.minEma9To20SeparationAtr
                )
            }
        }

        return when {
            close > ema200 -> TrendBias.BULLISH to "Bullish mode: 15m close strictly above 200 EMA (Longs only)"
            close < ema200 -> TrendBias.BEARISH to "Bearish mode: 15m close strictly below 200 EMA (Shorts only)"
            else -> TrendBias.CHOP to "Rejected: price sits directly on 200 EMA"
        }
    }

    /**
     * Detects the best valid descending resistance trendline (for bullish breakouts)
     * and ascending support trendline (for bearish breakdowns) using ONLY pivots
     * confirmed strictly prior to [breakoutBarIndex] (no look-ahead bias).
     */
    fun detectActiveTrendlines(
        candles: List<OhlcvCandle>,
        pivots: List<ConfirmedPivot>,
        breakoutBarIndex: Int,
        atr: Double,
        config: EmaTrendlineConfig
    ): Pair<TrendlineSegment?, TrendlineSegment?> {
        val safeAtr = atr.coerceAtLeast(1e-9)
        val tolerance = safeAtr * config.touchToleranceAtr
        val minAgeBar = (breakoutBarIndex - config.maxTrendlineAgeBars).coerceAtLeast(0)

        // Resistance lines use confirmed pivot highs
        val pivotHighs = pivots.filter {
            it.isHigh &&
                it.barIndex >= minAgeBar &&
                it.barIndex < breakoutBarIndex &&
                it.confirmedAtBarIndex <= breakoutBarIndex
        }.takeLast(16)

        val resistance = findBestLine(
            candles = candles,
            pivots = pivotHighs,
            isResistance = true,
            breakoutBarIndex = breakoutBarIndex,
            safeAtr = safeAtr,
            tolerance = tolerance,
            config = config
        )

        // Support lines use confirmed pivot lows
        val pivotLows = pivots.filter {
            !it.isHigh &&
                it.barIndex >= minAgeBar &&
                it.barIndex < breakoutBarIndex &&
                it.confirmedAtBarIndex <= breakoutBarIndex
        }.takeLast(16)

        val support = findBestLine(
            candles = candles,
            pivots = pivotLows,
            isResistance = false,
            breakoutBarIndex = breakoutBarIndex,
            safeAtr = safeAtr,
            tolerance = tolerance,
            config = config
        )

        return resistance to support
    }

    private fun findBestLine(
        candles: List<OhlcvCandle>,
        pivots: List<ConfirmedPivot>,
        isResistance: Boolean,
        breakoutBarIndex: Int,
        safeAtr: Double,
        tolerance: Double,
        config: EmaTrendlineConfig
    ): TrendlineSegment? {
        if (pivots.size < 2) return null

        var best: TrendlineSegment? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (i in 0 until pivots.size - 1) {
            val p1 = pivots[i]
            for (j in i + 1 until pivots.size) {
                val p2 = pivots[j]
                val spanBars = p2.barIndex - p1.barIndex
                if (spanBars < config.minPivotDistanceBars) continue

                val slope = (p2.price - p1.price) / spanBars.toDouble()
                // Resistance must be descending; Support must be ascending
                if (isResistance && slope >= -1e-9) continue
                if (!isResistance && slope <= 1e-9) continue

                val steepnessAtrPerBar = abs(slope) / safeAtr
                if (steepnessAtrPerBar > config.maxTrendlineSteepnessAtrPerBar) continue

                val ageBars = breakoutBarIndex - p1.barIndex
                if (ageBars > config.maxTrendlineAgeBars) continue

                // Validate that closes strictly between anchor1 and breakoutBarIndex - 1 did NOT already break the line cleanly
                var invalidated = false
                for (k in (p1.barIndex + 1) until breakoutBarIndex) {
                    val lineVal = p1.price + slope * (k - p1.barIndex)
                    val c = candles[k].close
                    if (isResistance && c > lineVal + tolerance * 0.6) {
                        invalidated = true
                        break
                    }
                    if (!isResistance && c < lineVal - tolerance * 0.6) {
                        invalidated = true
                        break
                    }
                }
                if (invalidated) continue

                // Count confirmed pivot touches along this line (wicks near the line within tolerance)
                var touches = 0
                for (candPivot in pivots) {
                    if (candPivot.barIndex < p1.barIndex) continue
                    val lineVal = p1.price + slope * (candPivot.barIndex - p1.barIndex)
                    if (abs(candPivot.price - lineVal) <= tolerance) {
                        touches++
                    }
                }
                if (touches < config.minTrendlineTouches) continue

                val projected = p1.price + slope * (breakoutBarIndex - p1.barIndex)
                val recencyBonus = p2.barIndex.toDouble() / max(1, breakoutBarIndex)
                val score = touches * 10.0 + recencyBonus * 3.0 - steepnessAtrPerBar * 2.0
                if (score > bestScore) {
                    bestScore = score
                    best = TrendlineSegment(
                        id = "${if (isResistance) "R" else "S"}_${p1.timeEpochSec}_${p2.timeEpochSec}",
                        isResistance = isResistance,
                        anchor1BarIndex = p1.barIndex,
                        anchor1TimeSec = p1.timeEpochSec,
                        anchor1Price = p1.price,
                        anchor2BarIndex = p2.barIndex,
                        anchor2TimeSec = p2.timeEpochSec,
                        anchor2Price = p2.price,
                        slopePerBar = slope,
                        touchCount = touches,
                        currentProjectedPrice = projected,
                        ageBars = ageBars,
                        steepnessAtrPerBar = steepnessAtrPerBar
                    )
                }
            }
        }
        return best
    }

    /**
     * Evaluates the latest closed 15m candle (index [barIndex]) for a complete breakout signal.
     * Strictly non-repainting: uses only candles `[0..barIndex]`.
     */
    fun evaluateBar(
        candles15m: List<OhlcvCandle>,
        series: IndicatorSeries,
        barIndex: Int,
        config: EmaTrendlineConfig,
        contract: InstrumentContractSpec,
        equityUsd: Double,
        openTradesCount: Int,
        usedSetupKeys: Set<String>,
        dailyStats: DailyRiskStats,
        pending1m: Pending1mSetup? = null,
        candles1m: List<OhlcvCandle> = emptyList(),
        existingSignals: List<EmaTrendlineChartSignal> = emptyList()
    ): BarEvaluationResult {
        val bar = candles15m[barIndex]
        val safeAtr = series.atr.getOrElse(barIndex) { 0.0 }.coerceAtLeast(1e-9)
        val ema9 = series.emaFast.getOrElse(barIndex) { bar.close }
        val ema20 = series.emaMid.getOrElse(barIndex) { bar.close }
        val ema200 = series.emaTrend.getOrElse(barIndex) { bar.close }
        val lookbackIdx = (barIndex - config.emaSlopeLookbackBars).coerceAtLeast(0)
        val slopeAtr = abs(ema200 - series.emaTrend.getOrElse(lookbackIdx) { ema200 }) / safeAtr
        val distAtr = abs(bar.close - ema200) / safeAtr
        val sepAtr = abs(ema9 - ema20) / safeAtr

        val indSnapshot = EmaTrendlineIndicatorSnapshot(
            ema9 = ema9,
            ema20 = ema20,
            ema200 = ema200,
            atr = safeAtr,
            ema200SlopeAtrRatio = slopeAtr,
            distanceFromEma200Atr = distAtr,
            ema9To20SeparationAtr = sepAtr,
            latestClose = bar.close
        )

        val pivots = detectConfirmedPivots(candles15m, config.pivotLength, barIndex)
        val (bias, biasReason) = evaluateBias(candles15m, series, barIndex, config)
        val (resistance, support) = detectActiveTrendlines(candles15m, pivots, barIndex, safeAtr, config)

        fun buildOverlay(statusLine: String, candidate: BreakoutSignalCandidate? = null): EmaTrendlineOverlaySnapshot {
            val startSlice = (barIndex - 140).coerceAtLeast(0)
            val ema20Series = (startSlice..barIndex).map { candles15m[it].timestampMs / 1000L to series.emaMid[it] }
            val ema200Series = (startSlice..barIndex).map { candles15m[it].timestampMs / 1000L to series.emaTrend[it] }
            val visPivots = pivots.filter { it.barIndex >= startSlice }
            return EmaTrendlineOverlaySnapshot(
                symbol = config.symbol,
                timeframe = config.primaryTimeframe,
                bias = bias,
                ema9 = ema9,
                ema20 = ema20,
                ema200 = ema200,
                atr = safeAtr,
                ema200SlopeRatio = slopeAtr,
                ema20Series = ema20Series,
                ema200Series = ema200Series,
                pivots = visPivots,
                activeResistance = if (bias == TrendBias.BULLISH || bias == TrendBias.CHOP) resistance else null,
                activeSupport = if (bias == TrendBias.BEARISH || bias == TrendBias.CHOP) support else null,
                signals = existingSignals,
                activeEntry = candidate?.entryPrice,
                activeStopLoss = candidate?.initialStopLoss,
                activeTakeProfit = candidate?.firstTakeProfit,
                activeIsLong = candidate?.direction != "SELL",
                showEma20 = config.showEma20Overlay,
                showEma200 = config.showEma200Overlay,
                showTrendlines = config.showTrendlinesOverlay,
                showPivots = config.showPivotsOverlay,
                showTradeLevels = config.showTradeLevelsOverlay,
                statusLine = statusLine
            )
        }

        if (bias == TrendBias.WARMING_UP) {
            return BarEvaluationResult(bias, BotExecutionStatus.WARMING_UP, biasReason, indSnapshot, pivots, resistance, support, null, buildOverlay(biasReason))
        }

        // Daily account protection checks
        val maxDailyLossUsd = equityUsd * (config.maxDailyLossPercent / 100.0)
        if (dailyStats.realizedPnlUsd <= -maxDailyLossUsd && maxDailyLossUsd > 0.0) {
            val msg = String.format(Locale.US, "Risk lock: daily loss limit reached (-$%.2f / -$%.2f)", -dailyStats.realizedPnlUsd, maxDailyLossUsd)
            return BarEvaluationResult(bias, BotExecutionStatus.RISK_LOCKED, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }
        if (dailyStats.consecutiveLosses >= config.maxConsecutiveLosses) {
            val msg = "Risk lock: max consecutive losses reached (${dailyStats.consecutiveLosses}/${config.maxConsecutiveLosses})"
            return BarEvaluationResult(bias, BotExecutionStatus.RISK_LOCKED, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }
        if (dailyStats.tradesTaken >= config.maxDailyTrades) {
            val msg = "Risk lock: max daily trades reached (${dailyStats.tradesTaken}/${config.maxDailyTrades})"
            return BarEvaluationResult(bias, BotExecutionStatus.RISK_LOCKED, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }
        if (openTradesCount >= config.maxOpenPositions) {
            val msg = "In trade: max open positions active ($openTradesCount/${config.maxOpenPositions})"
            return BarEvaluationResult(bias, BotExecutionStatus.IN_TRADE, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }

        // Handle pending 1-minute confirmation if active
        if (config.use1mConfirmation && pending1m != null && candles1m.isNotEmpty()) {
            val isLong = pending1m.direction == "BUY"
            val recent1m = candles1m.filter { it.timestampMs >= pending1m.sourceBarTimeMs && it.timestampMs <= pending1m.expiresAfterBarTimeMs }
            val confirmed = recent1m.lastOrNull()?.let { c1m ->
                if (isLong) c1m.close > pending1m.breakoutLevel else c1m.close < pending1m.breakoutLevel
            } == true
            if (confirmed && !usedSetupKeys.contains(pending1m.setupKey)) {
                val entryPrice = recent1m.last().close
                val sizing = computePositionSize(equityUsd, entryPrice, pending1m.initialStopLoss, config, contract)
                if (!sizing.accepted) {
                    val msg = sizing.rejectReason ?: "Rejected by position sizing"
                    return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
                }
                val line = (if (isLong) resistance else support) ?: TrendlineSegment(
                    id = pending1m.setupKey,
                    isResistance = isLong,
                    anchor1BarIndex = (barIndex - 1).coerceAtLeast(0),
                    anchor1TimeSec = pending1m.sourceBarTimeMs / 1000L,
                    anchor1Price = pending1m.breakoutLevel,
                    anchor2BarIndex = barIndex,
                    anchor2TimeSec = recent1m.last().timestampMs / 1000L,
                    anchor2Price = pending1m.breakoutLevel,
                    slopePerBar = 0.0,
                    touchCount = config.minTrendlineTouches,
                    currentProjectedPrice = pending1m.breakoutLevel,
                    ageBars = 1,
                    steepnessAtrPerBar = 0.0
                )
                val candidate = BreakoutSignalCandidate(
                    setupKey = pending1m.setupKey,
                    direction = pending1m.direction,
                    symbol = config.symbol,
                    timeframe = config.primaryTimeframe,
                    barIndex = barIndex,
                    barTimeMs = recent1m.last().timestampMs,
                    entryPrice = entryPrice,
                    initialStopLoss = pending1m.initialStopLoss,
                    firstTakeProfit = pending1m.firstTakeProfit,
                    projectedRiskReward = pending1m.projectedRiskReward,
                    trendline = line,
                    ema9 = ema9,
                    ema20 = ema20,
                    ema200 = ema200,
                    atr = safeAtr,
                    reason = "${pending1m.direction} 15m ${pending1m.trendlineLabel} breakout confirmed on 1m close (R:R 1:${String.format(Locale.US, "%.2f", pending1m.projectedRiskReward)})",
                    sizing = sizing
                )
                return BarEvaluationResult(bias, BotExecutionStatus.IN_TRADE, candidate.reason, indSnapshot, pivots, resistance, support, candidate, buildOverlay(candidate.reason, candidate))
            }
            val latest1mMs = candles1m.lastOrNull()?.timestampMs ?: bar.timestampMs
            if (latest1mMs <= pending1m.expiresAfterBarTimeMs) {
                val msg = "Pending 1m confirmation for ${pending1m.direction} above/below ${String.format(Locale.US, "%.2f", pending1m.breakoutLevel)}"
                return BarEvaluationResult(bias, BotExecutionStatus.PENDING_1M_CONFIRM, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg), pending1m)
            }
        }

        if (bias == TrendBias.CHOP) {
            return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, biasReason, indSnapshot, pivots, resistance, support, null, buildOverlay(biasReason))
        }

        // Select matching directional trendline
        val isLong = bias == TrendBias.BULLISH
        val activeLine = if (isLong) resistance else support
        if (activeLine == null) {
            val needed = if (isLong) "descending resistance trendline (≥${config.minTrendlineTouches} pivot highs)" else "ascending support trendline (≥${config.minTrendlineTouches} pivot lows)"
            val msg = "Waiting for valid $needed"
            return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }

        // Require confirmed candle close break across the trendline (previous close inside, current close outside)
        val prevIdx = (barIndex - 1).coerceAtLeast(0)
        val prevBar = candles15m[prevIdx]
        val prevLinePrice = activeLine.priceAtBar(prevIdx)
        val curLinePrice = activeLine.priceAtBar(barIndex)
        val brokeUp = isLong && prevBar.close <= prevLinePrice && bar.close > curLinePrice
        val brokeDown = !isLong && prevBar.close >= prevLinePrice && bar.close < curLinePrice

        if (!brokeUp && !brokeDown) {
            val dist = abs(curLinePrice - bar.close)
            val msg = String.format(
                Locale.US,
                "Monitoring %s (${activeLine.label}) • %.2f away from close break",
                if (isLong) "resistance" else "support",
                dist
            )
            return BarEvaluationResult(bias, BotExecutionStatus.MONITORING_BREAKOUT, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }

        // Duplicate signal prevention
        val setupKey = "${config.symbol}_${if (isLong) "BUY" else "SELL"}_${activeLine.id}_${bar.timestampMs}"
        if (usedSetupKeys.contains(setupKey)) {
            val msg = "Skipped duplicate breakout signal on ${activeLine.label}"
            return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }

        // Candle-strength confirmation filter
        if (config.enableCandleStrengthFilter) {
            val body = abs(bar.close - bar.open)
            val range = (bar.high - bar.low).coerceAtLeast(1e-9)
            val bodyToRange = body / range
            val bodyToAtr = body / safeAtr
            if (bodyToRange < config.minBreakoutBodyToRange || bodyToAtr < config.minBreakoutBodyToAtr) {
                val msg = String.format(
                    Locale.US,
                    "Rejected: breakout candle body too weak (body/range %.0f%%, body/ATR %.2f)",
                    bodyToRange * 100.0, bodyToAtr
                )
                return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
            }
            if (isLong && bar.close <= bar.open) {
                return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, "Rejected: bullish breakout candle did not close green", indSnapshot, pivots, resistance, support, null, buildOverlay("Rejected: weak candle direction"))
            }
            if (!isLong && bar.close >= bar.open) {
                return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, "Rejected: bearish breakdown candle did not close red", indSnapshot, pivots, resistance, support, null, buildOverlay("Rejected: weak candle direction"))
            }
        }

        // Initial hard Stop Loss with configurable buffer
        val buffer = computeSlBuffer(bar.close, safeAtr, contract.tickSize, config)
        val initialSl = if (isLong) bar.low - buffer else bar.high + buffer
        val riskDist = abs(bar.close - initialSl)
        if (riskDist <= contract.tickSize) {
            return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, "Rejected: stop loss distance too tight", indSnapshot, pivots, resistance, support, null, buildOverlay("Rejected: invalid SL"))
        }

        // First target (TP1): previous confirmed swing high (Long) or swing low (Short)
        val targetPivot = if (isLong) {
            pivots.lastOrNull { it.isHigh && it.barIndex < barIndex && it.price > bar.close }
        } else {
            pivots.lastOrNull { !it.isHigh && it.barIndex < barIndex && it.price < bar.close }
        }
        val firstTp = targetPivot?.price
            ?: if (isLong) bar.close + riskDist * config.minRiskRewardRatio else bar.close - riskDist * config.minRiskRewardRatio

        val rewardDist = if (isLong) firstTp - bar.close else bar.close - firstTp
        val projectedRR = rewardDist / riskDist
        if (projectedRR + 1e-6 < config.minRiskRewardRatio) {
            val msg = String.format(
                Locale.US,
                "Rejected: projected R:R 1:%.2f below minimum 1:%.2f to swing %s",
                projectedRR,
                config.minRiskRewardRatio,
                if (isLong) "high" else "low"
            )
            return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }

        // Optional 1-minute confirmation hold
        if (config.use1mConfirmation) {
            val pending = Pending1mSetup(
                setupKey = setupKey,
                direction = if (isLong) "BUY" else "SELL",
                breakoutLevel = curLinePrice,
                sourceBarTimeMs = bar.timestampMs,
                expiresAfterBarTimeMs = bar.timestampMs + config.confirm1mWindowBars * 60_000L,
                initialStopLoss = initialSl,
                firstTakeProfit = firstTp,
                projectedRiskReward = projectedRR,
                trendlineLabel = activeLine.label
            )
            val msg = "15m ${pending.direction} break detected (${activeLine.label}) — awaiting 1m close confirmation"
            return BarEvaluationResult(bias, BotExecutionStatus.PENDING_1M_CONFIRM, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg), pending)
        }

        // Position sizing (separate Risk % and Max Equity Allocation %)
        val sizing = computePositionSize(equityUsd, bar.close, initialSl, config, contract)
        if (!sizing.accepted) {
            val msg = sizing.rejectReason ?: "Rejected by position sizing"
            return BarEvaluationResult(bias, BotExecutionStatus.WAITING_FOR_SETUP, msg, indSnapshot, pivots, resistance, support, null, buildOverlay(msg))
        }

        val dir = if (isLong) "BUY" else "SELL"
        val reason = String.format(
            Locale.US,
            "%s breakout on %s • R:R 1:%.2f • %.2f lot (%.1f%% alloc)",
            dir, activeLine.label, projectedRR, sizing.lotSize, sizing.allocationPercentUsed
        )
        val candidate = BreakoutSignalCandidate(
            setupKey = setupKey,
            direction = dir,
            symbol = config.symbol,
            timeframe = config.primaryTimeframe,
            barIndex = barIndex,
            barTimeMs = bar.timestampMs,
            entryPrice = bar.close,
            initialStopLoss = initialSl,
            firstTakeProfit = firstTp,
            projectedRiskReward = projectedRR,
            trendline = activeLine,
            ema9 = ema9,
            ema20 = ema20,
            ema200 = ema200,
            atr = safeAtr,
            reason = reason,
            sizing = sizing
        )
        return BarEvaluationResult(
            bias = bias,
            status = BotExecutionStatus.IN_TRADE,
            reason = reason,
            indicators = indSnapshot,
            confirmedPivots = pivots,
            activeResistance = resistance,
            activeSupport = support,
            candidate = candidate,
            overlay = buildOverlay(reason, candidate)
        )
    }

    fun computeSlBuffer(
        price: Double,
        atr: Double,
        tickSize: Double,
        config: EmaTrendlineConfig
    ): Double = when (config.slBufferMode) {
        StopLossBufferMode.ATR_FRACTION -> atr * config.slBufferValue
        StopLossBufferMode.PERCENT -> price * (config.slBufferValue / 100.0)
        StopLossBufferMode.FIXED_POINTS -> tickSize * config.slBufferValue
    }.coerceAtLeast(0.0)

    /**
     * Separates Risk % per trade from Max Equity Allocation % (default 25%–30%).
     * Accounts for contract size, leverage, tick value, spread, fees, and volume step/min bounds.
     */
    fun computePositionSize(
        equityUsd: Double,
        entryPrice: Double,
        stopLoss: Double,
        config: EmaTrendlineConfig,
        contract: InstrumentContractSpec
    ): SizingResult {
        if (equityUsd <= 0.0 || entryPrice <= 0.0) {
            return SizingResult(false, 0.0, 0.0, 0.0, 0.0, 0.0, "Rejected: invalid equity or entry price")
        }
        val stopDist = abs(entryPrice - stopLoss)
        if (stopDist <= contract.tickSize) {
            return SizingResult(false, 0.0, 0.0, 0.0, 0.0, 0.0, "Rejected: stop distance too narrow")
        }

        val riskBudgetUsd = equityUsd * (config.riskPercentPerTrade / 100.0)
        val ticksToStop = (stopDist + contract.spreadPrice) / contract.tickSize.coerceAtLeast(1e-9)
        val lossPerLotUsd = (ticksToStop * contract.tickValueUsd + contract.feePerLotUsd).coerceAtLeast(1e-6)
        val rawLotByRisk = riskBudgetUsd / lossPerLotUsd

        // Enforce Max Equity Allocation % cap independently from Risk %
        val maxMarginUsd = equityUsd * (config.maxEquityAllocationPercent / 100.0)
        val marginPerLotUsd = (entryPrice * contract.contractSize / contract.leverage.coerceAtLeast(1.0)).coerceAtLeast(1e-6)
        val rawLotByAllocation = maxMarginUsd / marginPerLotUsd

        val cappedRawLot = min(rawLotByRisk, rawLotByAllocation).coerceAtMost(contract.maxLot)
        val step = contract.lotStep.coerceAtLeast(0.001)
        val steppedLot = floor(cappedRawLot / step) * step
        val roundedLot = (kotlin.math.round(steppedLot * 1000.0) / 1000.0)

        if (roundedLot + 1e-9 < contract.minLot) {
            return SizingResult(
                accepted = false,
                lotSize = 0.0,
                riskAmountUsd = riskBudgetUsd,
                notionalUsd = 0.0,
                marginRequiredUsd = 0.0,
                allocationPercentUsed = 0.0,
                rejectReason = String.format(
                    Locale.US,
                    "Rejected: sized volume %.3f below min lot %.2f (risk $%.2f, alloc cap %.0f%%)",
                    roundedLot, contract.minLot, riskBudgetUsd, config.maxEquityAllocationPercent
                )
            )
        }

        val notional = roundedLot * entryPrice * contract.contractSize
        val marginReq = roundedLot * marginPerLotUsd
        val allocPct = (marginReq / equityUsd) * 100.0
        val effectiveRisk = roundedLot * lossPerLotUsd
        return SizingResult(
            accepted = true,
            lotSize = roundedLot,
            riskAmountUsd = effectiveRisk,
            notionalUsd = notional,
            marginRequiredUsd = marginReq,
            allocationPercentUsed = allocPct
        )
    }

    /**
     * Evaluates an open trade on a newly closed 15m bar for:
     * 1. Hard SL / TP1 hit (including partial close at TP1)
     * 2. Monotonic breakeven shift at configurable R-multiple (incl. trading cost buffer)
     * 3. Trailing stop Mode A (9/20 EMA cross or trailing EMA line) or Mode B (confirmed 15m pivot low/high)
     */
    fun updateOpenTradeOnBar(
        trade: EmaTrendlineTrade,
        bar: OhlcvCandle,
        prevBar: OhlcvCandle,
        ema9: Double,
        ema20: Double,
        prevEma9: Double,
        prevEma20: Double,
        latestConfirmedPivotLow: ConfirmedPivot?,
        latestConfirmedPivotHigh: ConfirmedPivot?,
        config: EmaTrendlineConfig,
        contract: InstrumentContractSpec,
        slippagePrice: Double = 0.0
    ): EmaTrendlineTrade {
        if (trade.status != "OPEN") return trade

        val isBuy = trade.isBuy
        val riskDist = trade.initialRiskDistance
        val pricePerUnit = contract.tickValueUsd / contract.tickSize.coerceAtLeast(1e-9)

        // Helper to close remaining position cleanly
        fun closeTrade(rawExit: Double, reason: String): EmaTrendlineTrade {
            val fillExit = if (isBuy) rawExit - slippagePrice else rawExit + slippagePrice
            val remPnlGross = if (isBuy) {
                (fillExit - trade.entryPrice) * trade.remainingLotSize * pricePerUnit
            } else {
                (trade.entryPrice - fillExit) * trade.remainingLotSize * pricePerUnit
            }
            val exitFee = contract.feePerLotUsd * trade.remainingLotSize * 0.5
            val totalRealized = trade.partialRealizedPnlUsd + remPnlGross - exitFee
            val initialRiskUsd = riskDist * trade.initialLotSize * pricePerUnit
            val rMult = if (initialRiskUsd > 1e-6) totalRealized / initialRiskUsd else 0.0
            return trade.copy(
                status = "CLOSED",
                closedAtMs = bar.timestampMs,
                exitPrice = fillExit,
                remainingLotSize = 0.0,
                realizedPnlUsd = totalRealized,
                feesUsd = trade.feesUsd + exitFee,
                rMultiple = rMult,
                exitReason = reason
            )
        }

        // 1. Conservative check: Hard Stop Loss checked BEFORE Take Profit on the same bar
        val slHit = if (isBuy) bar.low <= trade.activeStopLoss else bar.high >= trade.activeStopLoss
        if (slHit) {
            val reason = when {
                trade.partialClosed -> "Trailing/BE stop hit after partial TP1"
                trade.breakevenMoved -> "Breakeven stop hit"
                else -> "Initial hard Stop Loss hit"
            }
            return closeTrade(trade.activeStopLoss, reason)
        }

        var updated = trade

        // 2. First Target (TP1) check with optional partial profit booking
        val tpHit = if (isBuy) bar.high >= updated.firstTakeProfit else bar.low <= updated.firstTakeProfit
        if (tpHit && !updated.partialClosed) {
            if (config.enablePartialTakeProfit && config.partialTakeProfitPercent < 99.0) {
                val closeFraction = (config.partialTakeProfitPercent / 100.0).coerceIn(0.1, 0.9)
                val partialLot = (updated.remainingLotSize * closeFraction).coerceAtLeast(0.0)
                val remainingLot = (updated.remainingLotSize - partialLot).coerceAtLeast(0.0)
                if (remainingLot >= contract.minLot * 0.5) {
                    val fillTp = if (isBuy) updated.firstTakeProfit - slippagePrice else updated.firstTakeProfit + slippagePrice
                    val pGross = if (isBuy) {
                        (fillTp - updated.entryPrice) * partialLot * pricePerUnit
                    } else {
                        (updated.entryPrice - fillTp) * partialLot * pricePerUnit
                    }
                    val pFee = contract.feePerLotUsd * partialLot * 0.5
                    val costOffset = config.estimatedCostBufferPoints * contract.tickSize
                    val beStop = if (isBuy) updated.entryPrice + costOffset else updated.entryPrice - costOffset
                    val saferSl = if (isBuy) max(updated.activeStopLoss, beStop) else min(updated.activeStopLoss, beStop)
                    updated = updated.copy(
                        partialClosed = true,
                        partialClosePrice = fillTp,
                        partialRealizedPnlUsd = updated.partialRealizedPnlUsd + pGross - pFee,
                        remainingLotSize = remainingLot,
                        feesUsd = updated.feesUsd + pFee,
                        breakevenMoved = true,
                        activeStopLoss = saferSl
                    )
                } else {
                    return closeTrade(updated.firstTakeProfit, "TP1 hit (full close)")
                }
            } else {
                return closeTrade(updated.firstTakeProfit, "TP1 hit (full close)")
            }
        }

        // 3. Monotonic Breakeven move at configurable R-multiple (default 1:1)
        if (config.enableBreakeven && !updated.breakevenMoved) {
            val triggerDist = riskDist * config.breakevenTriggerR
            val reachedBe = if (isBuy) {
                bar.high >= updated.entryPrice + triggerDist
            } else {
                bar.low <= updated.entryPrice - triggerDist
            }
            if (reachedBe) {
                val costOffset = config.estimatedCostBufferPoints * contract.tickSize
                val bePrice = if (isBuy) updated.entryPrice + costOffset else updated.entryPrice - costOffset
                val nextSl = if (isBuy) max(updated.activeStopLoss, bePrice) else min(updated.activeStopLoss, bePrice)
                updated = updated.copy(
                    breakevenMoved = true,
                    activeStopLoss = nextSl
                )
            }
        }

        // 4. Trailing Stop Management (strictly monotonic — never widens risk)
        when (config.trailingMode) {
            TrailingStopMode.EMA_9_20 -> {
                when (config.emaTrailReference) {
                    EmaTrailReference.EMA_9_20_CROSS -> {
                        // Exit runner on 9 EMA crossunder/crossover of 20 EMA once profitable/breakeven
                        if (updated.breakevenMoved || updated.partialClosed) {
                            val crossDown = prevEma9 >= prevEma20 && ema9 < ema20
                            val crossUp = prevEma9 <= prevEma20 && ema9 > ema20
                            if (isBuy && crossDown) return closeTrade(bar.close, "9/20 EMA crossunder trail exit")
                            if (!isBuy && crossUp) return closeTrade(bar.close, "9/20 EMA crossover trail exit")
                        }
                    }
                    EmaTrailReference.EMA_9 -> {
                        if (updated.breakevenMoved) {
                            val trailLevel = if (isBuy) max(updated.activeStopLoss, ema9) else min(updated.activeStopLoss, ema9)
                            if (isBuy && trailLevel < bar.close) updated = updated.copy(activeStopLoss = trailLevel)
                            if (!isBuy && trailLevel > bar.close) updated = updated.copy(activeStopLoss = trailLevel)
                        }
                    }
                    EmaTrailReference.EMA_20 -> {
                        if (updated.breakevenMoved) {
                            val trailLevel = if (isBuy) max(updated.activeStopLoss, ema20) else min(updated.activeStopLoss, ema20)
                            if (isBuy && trailLevel < bar.close) updated = updated.copy(activeStopLoss = trailLevel)
                            if (!isBuy && trailLevel > bar.close) updated = updated.copy(activeStopLoss = trailLevel)
                        }
                    }
                }
            }
            TrailingStopMode.SWING_PIVOT -> {
                if (updated.breakevenMoved) {
                    if (isBuy && latestConfirmedPivotLow != null && latestConfirmedPivotLow.price < bar.close) {
                        val candidateSl = latestConfirmedPivotLow.price
                        if (candidateSl > updated.activeStopLoss) {
                            updated = updated.copy(activeStopLoss = candidateSl)
                        }
                    } else if (!isBuy && latestConfirmedPivotHigh != null && latestConfirmedPivotHigh.price > bar.close) {
                        val candidateSl = latestConfirmedPivotHigh.price
                        if (candidateSl < updated.activeStopLoss) {
                            updated = updated.copy(activeStopLoss = candidateSl)
                        }
                    }
                }
            }
        }

        // Prevent unused warning on prevBar while keeping signature stable for future bar-engulfing trail extensions
        if (prevBar.timestampMs > bar.timestampMs) return updated
        return updated
    }
}
