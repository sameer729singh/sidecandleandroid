package com.sidecandle.app.customstrategy

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class MacdSeries(
    val line: List<Double>,
    val signal: List<Double>,
    val hist: List<Double>
)

data class HeikinAshiSeries(
    val open: List<Double>,
    val high: List<Double>,
    val low: List<Double>,
    val close: List<Double>
)

data class BollingerSeries(
    val upper: List<Double>,
    val middle: List<Double>,
    val lower: List<Double>
)

/**
 * Pure-Kotlin, deterministic technical indicator library used inside the sandboxed strategy engine.
 * Safe on short series (never crashes or returns NaN/Infinity; uses graceful warmup initialization).
 */
object TechnicalIndicators {

    fun sma(series: List<Double>, period: Int): List<Double> {
        if (series.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(1)
        val out = ArrayList<Double>(series.size)
        var runningSum = 0.0
        for (i in series.indices) {
            runningSum += series[i]
            if (i >= p) {
                runningSum -= series[i - p]
            }
            val count = min(i + 1, p)
            out.add(runningSum / count)
        }
        return out
    }

    fun ema(series: List<Double>, period: Int): List<Double> {
        if (series.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(1)
        val alpha = 2.0 / (p + 1.0)
        val out = ArrayList<Double>(series.size)
        var prev = series.first()
        out.add(prev)
        for (i in 1 until series.size) {
            val next = alpha * series[i] + (1.0 - alpha) * prev
            out.add(next)
            prev = next
        }
        return out
    }

    fun rsi(series: List<Double>, period: Int = 14): List<Double> {
        if (series.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(2)
        val out = ArrayList<Double>(series.size)
        out.add(50.0)
        if (series.size == 1) return out

        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1 until series.size) {
            val delta = series[i] - series[i - 1]
            val gain = if (delta > 0.0) delta else 0.0
            val loss = if (delta < 0.0) -delta else 0.0
            if (i <= p) {
                avgGain = ((avgGain * (i - 1)) + gain) / i
                avgLoss = ((avgLoss * (i - 1)) + loss) / i
            } else {
                avgGain = ((avgGain * (p - 1)) + gain) / p
                avgLoss = ((avgLoss * (p - 1)) + loss) / p
            }
            val rsiValue = when {
                avgLoss == 0.0 && avgGain == 0.0 -> 50.0
                avgLoss == 0.0 -> 100.0
                avgGain == 0.0 -> 0.0
                else -> {
                    val rs = avgGain / avgLoss
                    100.0 - (100.0 / (1.0 + rs))
                }
            }
            out.add(rsiValue.coerceIn(0.0, 100.0))
        }
        return out
    }

    fun macd(
        series: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): MacdSeries {
        if (series.isEmpty()) return MacdSeries(emptyList(), emptyList(), emptyList())
        val fast = ema(series, fastPeriod.coerceAtLeast(1))
        val slow = ema(series, slowPeriod.coerceAtLeast(2))
        val line = List(series.size) { i -> fast[i] - slow[i] }
        val signal = ema(line, signalPeriod.coerceAtLeast(1))
        val hist = List(series.size) { i -> line[i] - signal[i] }
        return MacdSeries(line = line, signal = signal, hist = hist)
    }

    fun atr(candles: List<OhlcvCandle>, period: Int = 14): List<Double> {
        if (candles.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(1)
        val tr = ArrayList<Double>(candles.size)
        for (i in candles.indices) {
            val c = candles[i]
            val range = if (i == 0) {
                c.high - c.low
            } else {
                val prevClose = candles[i - 1].close
                max(
                    c.high - c.low,
                    max(abs(c.high - prevClose), abs(c.low - prevClose))
                )
            }
            tr.add(range.coerceAtLeast(0.0))
        }
        return ema(tr, p)
    }

    fun highest(series: List<Double>, period: Int): List<Double> {
        if (series.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(1)
        val out = ArrayList<Double>(series.size)
        for (i in series.indices) {
            val start = max(0, i - p + 1)
            var best = series[start]
            for (j in start + 1..i) {
                if (series[j] > best) best = series[j]
            }
            out.add(best)
        }
        return out
    }

    fun lowest(series: List<Double>, period: Int): List<Double> {
        if (series.isEmpty()) return emptyList()
        val p = period.coerceAtLeast(1)
        val out = ArrayList<Double>(series.size)
        for (i in series.indices) {
            val start = max(0, i - p + 1)
            var best = series[start]
            for (j in start + 1..i) {
                if (series[j] < best) best = series[j]
            }
            out.add(best)
        }
        return out
    }

    fun crossover(a: List<Double>, b: List<Double>): Boolean {
        if (a.size < 2 || b.size < 2) return false
        val aPrev = a[a.size - 2]
        val aCurr = a[a.size - 1]
        val bPrev = b[b.size - 2]
        val bCurr = b[b.size - 1]
        return aPrev <= bPrev && aCurr > bCurr
    }

    fun crossunder(a: List<Double>, b: List<Double>): Boolean {
        if (a.size < 2 || b.size < 2) return false
        val aPrev = a[a.size - 2]
        val aCurr = a[a.size - 1]
        val bPrev = b[b.size - 2]
        val bCurr = b[b.size - 1]
        return aPrev >= bPrev && aCurr < bCurr
    }

    fun heikinAshi(candles: List<OhlcvCandle>): HeikinAshiSeries {
        if (candles.isEmpty()) return HeikinAshiSeries(emptyList(), emptyList(), emptyList(), emptyList())
        val haOpen = ArrayList<Double>(candles.size)
        val haHigh = ArrayList<Double>(candles.size)
        val haLow = ArrayList<Double>(candles.size)
        val haClose = ArrayList<Double>(candles.size)

        for (i in candles.indices) {
            val c = candles[i]
            val closeVal = (c.open + c.high + c.low + c.close) / 4.0
            val openVal = if (i == 0) (c.open + c.close) / 2.0 else (haOpen[i - 1] + haClose[i - 1]) / 2.0
            val highVal = max(c.high, max(openVal, closeVal))
            val lowVal = min(c.low, min(openVal, closeVal))
            haOpen.add(openVal)
            haHigh.add(highVal)
            haLow.add(lowVal)
            haClose.add(closeVal)
        }
        return HeikinAshiSeries(haOpen, haHigh, haLow, haClose)
    }

    fun bollingerBands(series: List<Double>, period: Int = 20, multiplier: Double = 2.0): BollingerSeries {
        if (series.isEmpty()) return BollingerSeries(emptyList(), emptyList(), emptyList())
        val p = period.coerceAtLeast(2)
        val mid = sma(series, p)
        val upper = ArrayList<Double>(series.size)
        val lower = ArrayList<Double>(series.size)

        for (i in series.indices) {
            val start = max(0, i - p + 1)
            val count = i - start + 1
            val mean = mid[i]
            var variance = 0.0
            for (j in start..i) {
                val diff = series[j] - mean
                variance += diff * diff
            }
            val std = sqrt(variance / count)
            upper.add(mean + multiplier * std)
            lower.add(mean - multiplier * std)
        }
        return BollingerSeries(upper = upper, middle = mid, lower = lower)
    }

    /**
     * Previous calendar day's high (UTC). If all available bars belong to the same calendar day,
     * uses the prior lookback segment (excluding the latest bar) so breakouts remain deterministic.
     */
    fun prevDayHigh(candles: List<OhlcvCandle>): Double {
        if (candles.isEmpty()) return 0.0
        if (candles.size == 1) return candles.first().high
        val lastDay = Instant.ofEpochMilli(candles.last().timestampMs).atOffset(ZoneOffset.UTC).toLocalDate()
        val priorDayBars = candles.filter {
            Instant.ofEpochMilli(it.timestampMs).atOffset(ZoneOffset.UTC).toLocalDate().isBefore(lastDay)
        }
        if (priorDayBars.isNotEmpty()) {
            val prevDate = Instant.ofEpochMilli(priorDayBars.last().timestampMs).atOffset(ZoneOffset.UTC).toLocalDate()
            return priorDayBars
                .filter { Instant.ofEpochMilli(it.timestampMs).atOffset(ZoneOffset.UTC).toLocalDate() == prevDate }
                .maxOf { it.high }
        }
        val lookbackEnd = (candles.size - 1).coerceAtLeast(1)
        val lookbackStart = max(0, lookbackEnd - 24)
        return candles.subList(lookbackStart, lookbackEnd).maxOf { it.high }
    }

    fun prevDayLow(candles: List<OhlcvCandle>): Double {
        if (candles.isEmpty()) return 0.0
        if (candles.size == 1) return candles.first().low
        val lastDay = Instant.ofEpochMilli(candles.last().timestampMs).atOffset(ZoneOffset.UTC).toLocalDate()
        val priorDayBars = candles.filter {
            Instant.ofEpochMilli(it.timestampMs).atOffset(ZoneOffset.UTC).toLocalDate().isBefore(lastDay)
        }
        if (priorDayBars.isNotEmpty()) {
            val prevDate = Instant.ofEpochMilli(priorDayBars.last().timestampMs).atOffset(ZoneOffset.UTC).toLocalDate()
            return priorDayBars
                .filter { Instant.ofEpochMilli(it.timestampMs).atOffset(ZoneOffset.UTC).toLocalDate() == prevDate }
                .minOf { it.low }
        }
        val lookbackEnd = (candles.size - 1).coerceAtLeast(1)
        val lookbackStart = max(0, lookbackEnd - 24)
        return candles.subList(lookbackStart, lookbackEnd).minOf { it.low }
    }

    fun supportLevel(candles: List<OhlcvCandle>, lookback: Int = 20): Double {
        if (candles.isEmpty()) return 0.0
        val end = (candles.size - 1).coerceAtLeast(1)
        val start = max(0, end - lookback.coerceAtLeast(2))
        return candles.subList(start, end).minOf { it.low }
    }

    fun resistanceLevel(candles: List<OhlcvCandle>, lookback: Int = 20): Double {
        if (candles.isEmpty()) return 0.0
        val end = (candles.size - 1).coerceAtLeast(1)
        val start = max(0, end - lookback.coerceAtLeast(2))
        return candles.subList(start, end).maxOf { it.high }
    }

    /**
     * Detects a stop-hunt / liquidity sweep on the latest bar:
     * - BULLISH_SWEEP: candle wicks below prior lookback low and closes back above that low.
     * - BEARISH_SWEEP: candle wicks above prior lookback high and closes back below that high.
     */
    fun detectLiquiditySweep(candles: List<OhlcvCandle>, lookback: Int = 15): String {
        if (candles.size < 4) return "NONE"
        val current = candles.last()
        val priorLow = supportLevel(candles, lookback)
        val priorHigh = resistanceLevel(candles, lookback)
        val bullishSweep = current.low < priorLow && current.close > priorLow && current.close >= current.open
        val bearishSweep = current.high > priorHigh && current.close < priorHigh && current.close <= current.open
        return when {
            bullishSweep && !bearishSweep -> "BULLISH_SWEEP"
            bearishSweep && !bullishSweep -> "BEARISH_SWEEP"
            else -> "NONE"
        }
    }
}
