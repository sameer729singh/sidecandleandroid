package com.sidecandle.app.marketdata

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class ChartDrawingType(val label: String, val defaultColorHex: String) {
    HORIZONTAL_LINE("Horizontal Line", "#38BDF8"),
    TRENDLINE("Trendline", "#F59E0B"),
    SUPPORT_ZONE("Support Level", "#00E676"),
    RESISTANCE_ZONE("Resistance Level", "#FF5370"),
    RECTANGLE("Price Zone Box", "#A78BFA"),
    FIB_RETRACEMENT("Fibonacci Retracement", "#FBBF24");

    companion object {
        fun fromRaw(raw: String?): ChartDrawingType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: HORIZONTAL_LINE
    }
}

data class IndicatorPoint(
    val timeEpochSec: Long,
    val value: Double
)

data class MacdPoint(
    val timeEpochSec: Long,
    val macd: Double,
    val signal: Double,
    val histogram: Double
)

data class BollingerPoint(
    val timeEpochSec: Long,
    val upper: Double,
    val middle: Double,
    val lower: Double
)

data class SupportResistanceLevel(
    val price: Double,
    val isResistance: Boolean,
    val touches: Int,
    val label: String
)

data class ComputedIndicators(
    val ema9: List<IndicatorPoint> = emptyList(),
    val ema20: List<IndicatorPoint> = emptyList(),
    val ema21: List<IndicatorPoint> = emptyList(),
    val ema50: List<IndicatorPoint> = emptyList(),
    val ema200: List<IndicatorPoint> = emptyList(),
    val sma: List<IndicatorPoint> = emptyList(),
    val rsi: List<IndicatorPoint> = emptyList(),
    val macd: List<MacdPoint> = emptyList(),
    val bollinger: List<BollingerPoint> = emptyList(),
    val atr: List<IndicatorPoint> = emptyList(),
    val vwap: List<IndicatorPoint> = emptyList(),
    val supportResistance: List<SupportResistanceLevel> = emptyList()
)

/**
 * Shared pure-JVM technical analysis engine.
 * Used identically by BOTH the native Lightweight Charts renderer AND [InAppChartStrategyEngine]
 * so chart visuals and strategy signals never diverge.
 */
object ChartIndicatorEngine {

    fun computeAll(
        candles: List<MarketCandle>,
        smaPeriod: Int = 20,
        rsiPeriod: Int = 14,
        bollingerPeriod: Int = 20,
        atrPeriod: Int = 14
    ): ComputedIndicators {
        if (candles.isEmpty()) return ComputedIndicators()
        return ComputedIndicators(
            ema9 = ema(candles, 9),
            ema20 = ema(candles, 20),
            ema21 = ema(candles, 21),
            ema50 = ema(candles, 50),
            ema200 = ema(candles, 200),
            sma = sma(candles, smaPeriod),
            rsi = rsi(candles, rsiPeriod),
            macd = macd(candles, 12, 26, 9),
            bollinger = bollingerBands(candles, bollingerPeriod, 2.0),
            atr = atr(candles, atrPeriod),
            vwap = vwap(candles),
            supportResistance = detectSupportResistance(candles)
        )
    }

    fun sma(candles: List<MarketCandle>, period: Int): List<IndicatorPoint> {
        val p = period.coerceAtLeast(1)
        if (candles.size < p) return emptyList()
        val result = ArrayList<IndicatorPoint>(candles.size - p + 1)
        var sum = 0.0
        for (i in candles.indices) {
            sum += candles[i].close
            if (i >= p) sum -= candles[i - p].close
            if (i >= p - 1) {
                result += IndicatorPoint(candles[i].openTimeEpochSec, sum / p)
            }
        }
        return result
    }

    fun ema(candles: List<MarketCandle>, period: Int): List<IndicatorPoint> {
        val p = period.coerceAtLeast(1)
        if (candles.size < p) return emptyList()
        val k = 2.0 / (p + 1.0)
        var seed = 0.0
        for (i in 0 until p) seed += candles[i].close
        var prev = seed / p
        val result = ArrayList<IndicatorPoint>(candles.size - p + 1)
        result += IndicatorPoint(candles[p - 1].openTimeEpochSec, prev)
        for (i in p until candles.size) {
            prev = candles[i].close * k + prev * (1.0 - k)
            result += IndicatorPoint(candles[i].openTimeEpochSec, prev)
        }
        return result
    }

    fun rsi(candles: List<MarketCandle>, period: Int = 14): List<IndicatorPoint> {
        val p = period.coerceAtLeast(2)
        if (candles.size <= p) return emptyList()
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..p) {
            val diff = candles[i].close - candles[i - 1].close
            if (diff > 0.0) avgGain += diff else avgLoss += -diff
        }
        avgGain /= p
        avgLoss /= p
        val result = ArrayList<IndicatorPoint>(candles.size - p)
        result += IndicatorPoint(candles[p].openTimeEpochSec, computeRsiValue(avgGain, avgLoss))
        for (i in (p + 1) until candles.size) {
            val diff = candles[i].close - candles[i - 1].close
            val gain = if (diff > 0.0) diff else 0.0
            val loss = if (diff < 0.0) -diff else 0.0
            avgGain = (avgGain * (p - 1) + gain) / p
            avgLoss = (avgLoss * (p - 1) + loss) / p
            result += IndicatorPoint(candles[i].openTimeEpochSec, computeRsiValue(avgGain, avgLoss))
        }
        return result
    }

    private fun computeRsiValue(avgGain: Double, avgLoss: Double): Double {
        if (avgLoss <= 1e-12) return if (avgGain <= 1e-12) 50.0 else 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    fun macd(
        candles: List<MarketCandle>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): List<MacdPoint> {
        if (candles.size < slowPeriod + signalPeriod) return emptyList()
        val fastMap = ema(candles, fastPeriod).associateBy { it.timeEpochSec }
        val slowList = ema(candles, slowPeriod)
        val macdLine = slowList.mapNotNull { s ->
            val f = fastMap[s.timeEpochSec] ?: return@mapNotNull null
            IndicatorPoint(s.timeEpochSec, f.value - s.value)
        }
        if (macdLine.size < signalPeriod) return emptyList()
        val k = 2.0 / (signalPeriod + 1.0)
        var sig = macdLine.take(signalPeriod).map { it.value }.average()
        val out = ArrayList<MacdPoint>(macdLine.size - signalPeriod + 1)
        out += MacdPoint(
            timeEpochSec = macdLine[signalPeriod - 1].timeEpochSec,
            macd = macdLine[signalPeriod - 1].value,
            signal = sig,
            histogram = macdLine[signalPeriod - 1].value - sig
        )
        for (i in signalPeriod until macdLine.size) {
            val m = macdLine[i].value
            sig = m * k + sig * (1.0 - k)
            out += MacdPoint(macdLine[i].timeEpochSec, m, sig, m - sig)
        }
        return out
    }

    fun bollingerBands(
        candles: List<MarketCandle>,
        period: Int = 20,
        stdDevMult: Double = 2.0
    ): List<BollingerPoint> {
        val p = period.coerceAtLeast(2)
        if (candles.size < p) return emptyList()
        val out = ArrayList<BollingerPoint>(candles.size - p + 1)
        for (i in (p - 1) until candles.size) {
            var sum = 0.0
            for (j in (i - p + 1)..i) sum += candles[j].close
            val mean = sum / p
            var varSum = 0.0
            for (j in (i - p + 1)..i) {
                val d = candles[j].close - mean
                varSum += d * d
            }
            val sd = sqrt(varSum / p)
            out += BollingerPoint(
                timeEpochSec = candles[i].openTimeEpochSec,
                upper = mean + stdDevMult * sd,
                middle = mean,
                lower = mean - stdDevMult * sd
            )
        }
        return out
    }

    fun atr(candles: List<MarketCandle>, period: Int = 14): List<IndicatorPoint> {
        val p = period.coerceAtLeast(2)
        if (candles.size <= p) return emptyList()
        val trs = DoubleArray(candles.size)
        trs[0] = candles[0].high - candles[0].low
        for (i in 1 until candles.size) {
            val prevClose = candles[i - 1].close
            val hl = candles[i].high - candles[i].low
            val hc = abs(candles[i].high - prevClose)
            val lc = abs(candles[i].low - prevClose)
            trs[i] = max(hl, max(hc, lc))
        }
        var avg = 0.0
        for (i in 1..p) avg += trs[i]
        avg /= p
        val out = ArrayList<IndicatorPoint>(candles.size - p)
        out += IndicatorPoint(candles[p].openTimeEpochSec, avg)
        for (i in (p + 1) until candles.size) {
            avg = (avg * (p - 1) + trs[i]) / p
            out += IndicatorPoint(candles[i].openTimeEpochSec, avg)
        }
        return out
    }

    fun vwap(candles: List<MarketCandle>): List<IndicatorPoint> {
        if (candles.isEmpty()) return emptyList()
        val out = ArrayList<IndicatorPoint>(candles.size)
        var cumPV = 0.0
        var cumV = 0.0
        var lastDay = -1L
        for (c in candles) {
            val day = c.openTimeEpochMs / 86_400_000L
            if (day != lastDay) {
                cumPV = 0.0
                cumV = 0.0
                lastDay = day
            }
            val typical = (c.high + c.low + c.close) / 3.0
            val vol = if (c.volume > 0.0) c.volume else 1.0
            cumPV += typical * vol
            cumV += vol
            out += IndicatorPoint(c.openTimeEpochSec, cumPV / cumV)
        }
        return out
    }

    /**
     * Detects swing-high Resistance and swing-low Support levels clustered within a dynamic tolerance.
     */
    fun detectSupportResistance(
        candles: List<MarketCandle>,
        lookback: Int = 4,
        maxLevelsPerSide: Int = 2
    ): List<SupportResistanceLevel> {
        val window = candles.takeLast(180)
        if (window.size < lookback * 2 + 3) return emptyList()
        val lastClose = window.last().close
        val tolerance = max(lastClose * 0.0018, 1e-5)

        val swingHighs = mutableListOf<Double>()
        val swingLows = mutableListOf<Double>()
        for (i in lookback until (window.size - lookback)) {
            val cur = window[i]
            var isHigh = true
            var isLow = true
            for (j in (i - lookback)..(i + lookback)) {
                if (j == i) continue
                if (window[j].high >= cur.high) isHigh = false
                if (window[j].low <= cur.low) isLow = false
            }
            if (isHigh) swingHighs += cur.high
            if (isLow) swingLows += cur.low
        }

        fun cluster(levels: List<Double>, isRes: Boolean): List<SupportResistanceLevel> {
            val clusters = mutableListOf<MutableList<Double>>()
            for (lvl in levels.sorted()) {
                val match = clusters.firstOrNull { abs(it.average() - lvl) <= tolerance }
                if (match != null) match += lvl else clusters += mutableListOf(lvl)
            }
            return clusters
                .map { group ->
                    val avg = group.average()
                    SupportResistanceLevel(
                        price = avg,
                        isResistance = isRes,
                        touches = group.size,
                        label = if (isRes) "R (${group.size}x)" else "S (${group.size}x)"
                    )
                }
                .filter { if (isRes) it.price >= lastClose * 0.995 else it.price <= lastClose * 1.005 }
                .sortedWith(
                    compareByDescending<SupportResistanceLevel> { it.touches }
                        .thenBy { abs(it.price - lastClose) }
                )
                .take(maxLevelsPerSide)
        }

        return cluster(swingHighs, isRes = true) + cluster(swingLows, isRes = false)
    }

    fun computeFibonacciLevels(swingHigh: Double, swingLow: Double): List<Pair<String, Double>> {
        val hi = max(swingHigh, swingLow)
        val lo = min(swingHigh, swingLow)
        val diff = hi - lo
        if (diff <= 0.0) return emptyList()
        return listOf(
            "0.0%" to hi,
            "23.6%" to (hi - diff * 0.236),
            "38.2%" to (hi - diff * 0.382),
            "50.0%" to (hi - diff * 0.500),
            "61.8%" to (hi - diff * 0.618),
            "78.6%" to (hi - diff * 0.786),
            "100.0%" to lo
        )
    }
}
