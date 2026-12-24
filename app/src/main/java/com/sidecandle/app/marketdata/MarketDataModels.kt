package com.sidecandle.app.marketdata

import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

enum class ChartStyle(val label: String) {
    CANDLESTICK("Candles"),
    HEIKIN_ASHI("Heikin Ashi"),
    LINE("Line"),
    AREA("Area");

    companion object {
        fun fromRaw(raw: String?): ChartStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CANDLESTICK
    }
}

enum class ChartTimeframe(
    val code: String,
    val label: String,
    val durationMs: Long,
    val binanceInterval: String?,
    val yahooInterval: String?,
    val yahooRange: String?,
    val biquoteInterval: String?
) {
    S1("1s", "1s", 1_000L, "1s", null, null, null),
    S5("5s", "5s", 5_000L, null, null, null, null),
    S15("15s", "15s", 15_000L, null, null, null, null),
    M1("1m", "1m", 60_000L, "1m", "1m", "2d", "1m"),
    M5("5m", "5m", 300_000L, "5m", "5m", "5d", "5m"),
    M10("10m", "10m", 600_000L, null, null, null, null),
    M15("15m", "15m", 900_000L, "15m", "15m", "1mo", "15m"),
    M30("30m", "30m", 1_800_000L, "30m", "30m", "1mo", "30m"),
    H1("1h", "1H", 3_600_000L, "1h", "60m", "3mo", "1h"),
    H4("4h", "4H", 14_400_000L, "4h", "60m", "6mo", "4h"),
    D1("1d", "1D", 86_400_000L, "1d", "1d", "2y", "1d"),
    W1("1w", "1W", 604_800_000L, "1w", "1wk", "5y", "1w"),
    MN1("1M", "1M", 2_592_000_000L, "1M", "1mo", "10y", null);

    companion object {
        val PRIMARY_STRIP: List<ChartTimeframe> = listOf(M1, M5, M15, M30, H1, H4, D1, W1)

        fun fromCode(raw: String?): ChartTimeframe {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.code.equals(clean, ignoreCase = true) ||
                    it.label.equals(clean, ignoreCase = true) ||
                    it.name.equals(clean, ignoreCase = true)
            } ?: M5
        }
    }
}

data class MarketCandle(
    val openTimeEpochMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0,
    val isClosed: Boolean = true
) {
    val openTimeEpochSec: Long get() = openTimeEpochMs / 1000L
    val isBullish: Boolean get() = close >= open
}

data class LiveQuoteTick(
    val symbol: String,
    val bid: Double,
    val ask: Double,
    val lastPrice: Double,
    val timestampEpochMs: Long,
    val volumeDelta: Double = 0.0,
    val providerId: String
) {
    val spread: Double get() = (ask - bid).coerceAtLeast(0.0)
}

enum class MarketConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting"),
    CONNECTED_LIVE("Live Connected"),
    POLLING_LIVE("Live Feed"),
    RECONNECTING("Reconnecting"),
    ERROR("Feed Error")
}

data class MarketFeedHealth(
    val connectionState: MarketConnectionState = MarketConnectionState.DISCONNECTED,
    val activeProviderName: String = "Not Connected",
    val isWebSocketStream: Boolean = false,
    val lastTickEpochMs: Long = 0L,
    val lastHistoricalSyncEpochMs: Long = 0L,
    val latencyMs: Long = 0L,
    val reconnectAttempts: Int = 0,
    val missingCandlesRecovered: Int = 0,
    val rejectedTicksCount: Int = 0,
    val errorMessage: String? = null
) {
    fun isHealthy(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val connected = connectionState == MarketConnectionState.CONNECTED_LIVE ||
            connectionState == MarketConnectionState.POLLING_LIVE
        if (!connected) return false
        val freshnessAnchor = maxOf(lastTickEpochMs, lastHistoricalSyncEpochMs)
        if (freshnessAnchor <= 0L) return false
        return abs(nowMillis - freshnessAnchor) <= 90_000L
    }
}

data class ChartSignalMarker(
    val id: String,
    val symbol: String,
    val timeframeCode: String,
    val candleTimeEpochSec: Long,
    val direction: String, // "BUY", "SELL", "CLOSED"
    val price: Double,
    val label: String,
    val strategyName: String,
    val isConfirmedClose: Boolean = true
)

data class MarketDataSnapshot(
    val symbol: String = "XAUUSD",
    val displayName: String = "Gold / US Dollar",
    val assetClass: String = "METALS",
    val pricePrecision: Int = 2,
    val timeframe: ChartTimeframe = ChartTimeframe.M5,
    val candles: List<MarketCandle> = emptyList(),
    val latestQuote: LiveQuoteTick? = null,
    val previousDayHigh: Double? = null,
    val previousDayLow: Double? = null,
    val change24hPercent: Double? = null,
    val candleCountdownText: String = "--:--",
    val isLoadingHistory: Boolean = false,
    val supportedTimeframes: Set<ChartTimeframe> = ChartTimeframe.PRIMARY_STRIP.toSet(),
    val feedHealth: MarketFeedHealth = MarketFeedHealth()
) {
    val currentPrice: Double? get() = latestQuote?.lastPrice ?: candles.lastOrNull()?.close
}

/**
 * Pure-JVM market data validator, candle builder, gap detector, and timeframe aggregator.
 */
object MarketDataValidator {

    fun isValidCandle(candle: MarketCandle): Boolean {
        if (candle.openTimeEpochMs <= 0L) return false
        if (!candle.open.isFinite() || !candle.high.isFinite() || !candle.low.isFinite() || !candle.close.isFinite()) {
            return false
        }
        if (candle.open <= 0.0 || candle.high <= 0.0 || candle.low <= 0.0 || candle.close <= 0.0) {
            return false
        }
        if (candle.high < candle.low) return false
        if (candle.high < maxOf(candle.open, candle.close) - 1e-9) return false
        if (candle.low > minOf(candle.open, candle.close) + 1e-9) return false
        if (!candle.volume.isFinite() || candle.volume < 0.0) return false
        return true
    }

    fun isValidTick(tick: LiveQuoteTick, lastAcceptedTimestampMs: Long, lastAcceptedPrice: Double?): Boolean {
        if (!tick.lastPrice.isFinite() || tick.lastPrice <= 0.0) return false
        if (!tick.bid.isFinite() || !tick.ask.isFinite() || tick.bid <= 0.0 || tick.ask <= 0.0) return false
        if (tick.ask < tick.bid - 1e-9) return false
        if (tick.timestampEpochMs <= 0L) return false
        // Reject out-of-order / duplicate older ticks
        if (lastAcceptedTimestampMs > 0L && tick.timestampEpochMs < lastAcceptedTimestampMs) return false
        // Guard against extreme single-tick corrupt spikes (> 25% instant jump)
        if (lastAcceptedPrice != null && lastAcceptedPrice > 0.0) {
            val pctMove = abs(tick.lastPrice - lastAcceptedPrice) / lastAcceptedPrice
            if (pctMove > 0.25) return false
        }
        return true
    }

    fun sanitizeAndSortCandles(candles: List<MarketCandle>): List<MarketCandle> {
        val byTime = LinkedHashMap<Long, MarketCandle>()
        for (c in candles) {
            if (!isValidCandle(c)) continue
            byTime[c.openTimeEpochMs] = c
        }
        return byTime.values.sortedBy { it.openTimeEpochMs }
    }

    /**
     * Merges a live quote tick into the active candle list, rolling over cleanly to a new bar
     * when the timeframe bucket advances and returning the closed candle if one just completed.
     */
    fun applyTickToCandles(
        existing: List<MarketCandle>,
        tick: LiveQuoteTick,
        timeframe: ChartTimeframe
    ): Pair<List<MarketCandle>, MarketCandle?> {
        if (!tick.lastPrice.isFinite() || tick.lastPrice <= 0.0) return existing to null
        val bucketMs = timeframe.durationMs.coerceAtLeast(1_000L)
        val bucketOpen = (tick.timestampEpochMs / bucketMs) * bucketMs
        val list = existing.toMutableList()
        val last = list.lastOrNull()
        var closedCandle: MarketCandle? = null

        if (last == null) {
            list += MarketCandle(
                openTimeEpochMs = bucketOpen,
                open = tick.lastPrice,
                high = tick.lastPrice,
                low = tick.lastPrice,
                close = tick.lastPrice,
                volume = tick.volumeDelta.coerceAtLeast(0.0),
                isClosed = false
            )
            return list to null
        }

        return when {
            bucketOpen < last.openTimeEpochMs -> existing to null
            bucketOpen == last.openTimeEpochMs -> {
                val safePrice = tick.lastPrice
                val updated = last.copy(
                    high = maxOf(last.high, last.open, safePrice),
                    low = minOf(last.low, last.open, safePrice),
                    close = safePrice,
                    volume = last.volume + tick.volumeDelta.coerceAtLeast(0.0),
                    isClosed = false
                )
                list[list.lastIndex] = updated
                list to null
            }
            else -> {
                closedCandle = last.copy(isClosed = true)
                list[list.lastIndex] = closedCandle
                val spawnOpen = closedCandle.close.takeIf { it.isFinite() && it > 0.0 } ?: tick.lastPrice
                list += MarketCandle(
                    openTimeEpochMs = bucketOpen,
                    open = spawnOpen,
                    high = maxOf(spawnOpen, tick.lastPrice),
                    low = minOf(spawnOpen, tick.lastPrice),
                    close = tick.lastPrice,
                    volume = tick.volumeDelta.coerceAtLeast(0.0),
                    isClosed = false
                )
                if (list.size > 600) {
                    list.subList(list.size - 600, list.size) to closedCandle
                } else {
                    list to closedCandle
                }
            }
        }
    }

    /**
     * Detects gaps larger than 2x timeframe duration among recent intraday bars.
     */
    fun detectGapCount(candles: List<MarketCandle>, timeframe: ChartTimeframe): Int {
        if (candles.size < 2 || timeframe.durationMs >= ChartTimeframe.D1.durationMs) return 0
        val step = timeframe.durationMs
        var gaps = 0
        val tail = candles.takeLast(80)
        for (i in 1 until tail.size) {
            val delta = tail[i].openTimeEpochMs - tail[i - 1].openTimeEpochMs
            // Ignore weekend gaps (> 36h) for FX/metals; flag intraday missing bars
            if (delta in (step * 2)..(36 * 3_600_000L)) {
                gaps += ((delta / step).toInt() - 1).coerceAtLeast(1)
            }
        }
        return gaps
    }

    /**
     * Aggregates lower-timeframe candles (e.g. 1H -> 4H, 5m -> 10m) mathematically without inventing data.
     */
    fun aggregateCandles(source: List<MarketCandle>, targetTimeframe: ChartTimeframe): List<MarketCandle> {
        if (source.isEmpty()) return emptyList()
        val bucketMs = targetTimeframe.durationMs
        val grouped = LinkedHashMap<Long, MutableList<MarketCandle>>()
        for (c in sanitizeAndSortCandles(source)) {
            val bucket = (c.openTimeEpochMs / bucketMs) * bucketMs
            grouped.getOrPut(bucket) { mutableListOf() }.add(c)
        }
        return grouped.entries.sortedBy { it.key }.mapIndexed { idx, (bucket, items) ->
            val sorted = items.sortedBy { it.openTimeEpochMs }
            MarketCandle(
                openTimeEpochMs = bucket,
                open = sorted.first().open,
                high = sorted.maxOf { it.high },
                low = sorted.minOf { it.low },
                close = sorted.last().close,
                volume = sorted.sumOf { it.volume },
                isClosed = idx < grouped.size - 1 || sorted.last().isClosed
            )
        }
    }

    fun formatCandleCountdown(timeframe: ChartTimeframe, nowMillis: Long): String {
        val dur = timeframe.durationMs.coerceAtLeast(1_000L)
        val remainingMs = dur - (nowMillis % dur)
        val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
        val days = totalSec / 86400L
        val hours = (totalSec % 86400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            days > 0 -> String.format(Locale.US, "%dd %02dh", days, hours)
            hours > 0 -> String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
            else -> String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun computeReconnectBackoffMs(attempt: Int): Long {
        // Exponential backoff: 1s -> 2s -> 4s -> 8s -> max 15s
        val exp = 2.0.pow((attempt.coerceAtLeast(1) - 1).coerceAtMost(4).toDouble()).toLong()
        return min(15_000L, 1_000L * exp)
    }

    fun formatPrice(price: Double, precision: Int): String {
        val p = precision.coerceIn(0, 5)
        return String.format(Locale.US, "%.${p}f", price)
    }
}

/**
 * Pure-JVM candle series transforms (e.g., Heikin Ashi smoothing) preserving original timestamps.
 */
object MarketCandleTransforms {

    fun toHeikinAshi(candles: List<MarketCandle>): List<MarketCandle> {
        if (candles.isEmpty()) return emptyList()
        val result = ArrayList<MarketCandle>(candles.size)
        var prevHaOpen = 0.0
        var prevHaClose = 0.0
        for (i in candles.indices) {
            val c = candles[i]
            val haClose = (c.open + c.high + c.low + c.close) / 4.0
            val haOpen = if (i == 0) {
                (c.open + c.close) / 2.0
            } else {
                (prevHaOpen + prevHaClose) / 2.0
            }
            val haHigh = maxOf(c.high, maxOf(haOpen, haClose))
            val haLow = minOf(c.low, minOf(haOpen, haClose))
            result += c.copy(
                open = haOpen,
                high = haHigh,
                low = haLow,
                close = haClose
            )
            prevHaOpen = haOpen
            prevHaClose = haClose
        }
        return result
    }
}
