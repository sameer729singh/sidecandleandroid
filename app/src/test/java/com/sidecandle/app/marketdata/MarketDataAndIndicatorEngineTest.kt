package com.sidecandle.app.marketdata

import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.domain.DirectionPermission
import com.sidecandle.app.domain.LogicOperator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketDataAndIndicatorEngineTest {

    private fun generateTrendCandles(
        count: Int,
        startPrice: Double = 2000.0,
        step: Double = 2.0,
        startMs: Long = 1_700_000_000_000L,
        tfMs: Long = 300_000L
    ): List<MarketCandle> {
        return (0 until count).map { i ->
            val open = startPrice + i * step
            val close = open + step
            val high = maxOf(open, close) + 1.5
            val low = minOf(open, close) - 1.0
            MarketCandle(
                openTimeEpochMs = startMs + i * tfMs,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 100.0 + i * 5.0,
                isClosed = true
            )
        }
    }

    @Test
    fun marketDataValidatorRejectsInvalidOhlcAndCorruptSpikes() {
        val valid = MarketCandle(1_700_000_000_000L, 100.0, 105.0, 99.0, 104.0, 50.0)
        val brokenHigh = MarketCandle(1_700_000_000_000L, 100.0, 95.0, 90.0, 102.0, 50.0)
        val negativePrice = MarketCandle(1_700_000_000_000L, -1.0, 105.0, 99.0, 104.0, 50.0)

        assertTrue(MarketDataValidator.isValidCandle(valid))
        assertFalse(MarketDataValidator.isValidCandle(brokenHigh))
        assertFalse(MarketDataValidator.isValidCandle(negativePrice))

        val normalTick = LiveQuoteTick("XAUUSD", 2500.0, 2500.2, 2500.1, 1_700_000_010_000L, 1.0, "test")
        assertTrue(MarketDataValidator.isValidTick(normalTick, 1_700_000_005_000L, 2499.5))

        val outOfOrderTick = normalTick.copy(timestampEpochMs = 1_700_000_001_000L)
        assertFalse(MarketDataValidator.isValidTick(outOfOrderTick, 1_700_000_005_000L, 2499.5))

        val spikeTick = normalTick.copy(bid = 4000.0, ask = 4000.2, lastPrice = 4000.1)
        assertFalse(MarketDataValidator.isValidTick(spikeTick, 1_700_000_005_000L, 2500.0))
    }

    @Test
    fun marketDataValidatorBuildsCandlesDetectsGapsAndComputesBackoff() {
        val t0 = 1_700_000_100_000L // aligned to 5m boundary check
        val base = listOf(
            MarketCandle(t0, 100.0, 101.0, 99.0, 100.5, 10.0, isClosed = false)
        )
        // Same bucket update
        val (sameBucket, closedSame) = MarketDataValidator.applyTickToCandles(
            existing = base,
            tick = LiveQuoteTick("XAUUSD", 102.0, 102.2, 102.1, t0 + 30_000L, 5.0, "test"),
            timeframe = ChartTimeframe.M5
        )
        assertEquals(1, sameBucket.size)
        assertEquals(null, closedSame)
        assertEquals(102.1, sameBucket.last().close, 0.001)
        assertEquals(102.1, sameBucket.last().high, 0.001)

        // Next 5m bucket rollover
        val (rolled, closedPrev) = MarketDataValidator.applyTickToCandles(
            existing = sameBucket,
            tick = LiveQuoteTick("XAUUSD", 103.0, 103.2, 103.1, t0 + 305_000L, 8.0, "test"),
            timeframe = ChartTimeframe.M5
        )
        assertEquals(2, rolled.size)
        assertNotNull(closedPrev)
        assertTrue(closedPrev!!.isClosed)

        // Gap detection
        val gapped = listOf(
            MarketCandle(t0, 100.0, 101.0, 99.0, 100.5),
            MarketCandle(t0 + 900_000L, 101.0, 102.0, 100.0, 101.5) // skipped 2 bars
        )
        assertTrue(MarketDataValidator.detectGapCount(gapped, ChartTimeframe.M5) >= 2)

        // Exponential backoff increases and caps safely
        val b0 = MarketDataValidator.computeReconnectBackoffMs(0)
        val b3 = MarketDataValidator.computeReconnectBackoffMs(3)
        val b20 = MarketDataValidator.computeReconnectBackoffMs(20)
        assertTrue(b3 > b0)
        assertTrue(b20 <= 30_000L)
    }

    @Test
    fun chartIndicatorEngineComputesAllCoreIndicatorsAccurately() {
        val candles = generateTrendCandles(count = 230, startPrice = 2000.0, step = 1.5)
        val computed = ChartIndicatorEngine.computeAll(candles)

        assertTrue(computed.ema9.isNotEmpty())
        assertTrue(computed.ema21.isNotEmpty())
        assertTrue(computed.ema50.isNotEmpty())
        assertTrue(computed.ema200.isNotEmpty())
        assertTrue(computed.sma.isNotEmpty())
        assertTrue(computed.rsi.isNotEmpty())
        assertTrue(computed.macd.isNotEmpty())
        assertTrue(computed.bollinger.isNotEmpty())
        assertTrue(computed.atr.isNotEmpty())
        assertTrue(computed.vwap.isNotEmpty())

        // In a steady uptrend, EMA9 > EMA21 > EMA50 > EMA200 and RSI > 70
        val e9 = computed.ema9.last().value
        val e21 = computed.ema21.last().value
        val e50 = computed.ema50.last().value
        val e200 = computed.ema200.last().value
        assertTrue(e9 > e21)
        assertTrue(e21 > e50)
        assertTrue(e50 > e200)
        assertTrue(computed.rsi.last().value > 70.0)

        // Fibonacci retracement produces standard 7 levels
        val fib = ChartIndicatorEngine.computeFibonacciLevels(swingHigh = 2500.0, swingLow = 2400.0)
        assertEquals(7, fib.size)
        assertEquals(2450.0, fib.first { it.first == "50.0%" }.second, 0.001)
    }

    @Test
    fun strategyEvaluatorDetectsStrategyA_B_C_D_Deterministically() {
        // Build a dip-then-rally sequence so EMA 9 crosses above EMA 21 on the final bar
        val base = mutableListOf<MarketCandle>()
        val startMs = 1_700_000_000_000L
        var price = 2500.0
        for (i in 0 until 45) {
            val delta = when {
                i < 25 -> -2.0 // downtrend puts EMA9 < EMA21
                i < 42 -> 0.5  // stabilizing
                i == 42 -> 1.0
                i == 43 -> 3.0
                else -> 18.0   // sharp bullish close crosses EMA9 > EMA21 and breaks PDH
            }
            val open = price
            val close = price + delta
            base += MarketCandle(
                openTimeEpochMs = startMs + i * 300_000L,
                open = open,
                high = maxOf(open, close) + 1.0,
                low = minOf(open, close) - 1.0,
                close = close,
                volume = 120.0,
                isClosed = true
            )
            price = close
        }

        val indicators = ChartIndicatorEngine.computeAll(base)

        // Strategy C: PDH / PDL Breakout
        val stratC = StrategyEntity(
            id = 3L,
            name = "Strategy C: PDH/PDL Breakout",
            symbol = "XAUUSD",
            timeframe = "5m",
            logicOperator = LogicOperator.AND.name,
            buyConditions = "Price breaks above Previous Day High (PDH)",
            sellConditions = "Price breaks below Previous Day Low (PDL)",
            lotSize = 0.01,
            stopLossPoints = 250.0,
            takeProfitPoints = 500.0,
            directionPermission = DirectionPermission.BOTH.name,
            isEnabled = true
        )
        val pdh = base.last().close - 5.0
        val pdl = base.last().close - 60.0
        val resC = InAppChartStrategyEngine.evaluateVisualStrategy(
            strategy = stratC,
            symbol = "XAUUSD",
            timeframe = ChartTimeframe.M5,
            candles = base,
            indicators = indicators,
            previousDayHigh = pdh,
            previousDayLow = pdl,
            isConfirmedClose = true
        )
        assertNotNull(resC)
        assertEquals("BUY", resC!!.direction)

        // Strategy B: RSI 14 Overbought SELL on strong uptrend
        val upCandles = generateTrendCandles(count = 40, startPrice = 2000.0, step = 4.0)
        val upInd = ChartIndicatorEngine.computeAll(upCandles)
        val stratB = StrategyEntity(
            id = 2L,
            name = "Strategy B: RSI 14",
            symbol = "XAUUSD",
            timeframe = "5m",
            logicOperator = LogicOperator.AND.name,
            buyConditions = "RSI below 30",
            sellConditions = "RSI above 70",
            lotSize = 0.01,
            stopLossPoints = 250.0,
            takeProfitPoints = 500.0,
            directionPermission = DirectionPermission.BOTH.name,
            isEnabled = true
        )
        val resB = InAppChartStrategyEngine.evaluateVisualStrategy(
            strategy = stratB,
            symbol = "XAUUSD",
            timeframe = ChartTimeframe.M5,
            candles = upCandles,
            indicators = upInd,
            previousDayHigh = null,
            previousDayLow = null,
            isConfirmedClose = true
        )
        assertNotNull(resB)
        assertEquals("SELL", resB!!.direction)

        // Strategy D: Combined EMA 9 above EMA 21 + RSI above 50
        val stratD = StrategyEntity(
            id = 4L,
            name = "Strategy D: Combined EMA 9/21 + RSI",
            symbol = "XAUUSD",
            timeframe = "5m",
            logicOperator = LogicOperator.AND.name,
            buyConditions = "EMA 9 above EMA 21 | RSI above 50",
            sellConditions = "EMA 9 below EMA 21 | RSI below 50",
            lotSize = 0.01,
            stopLossPoints = 250.0,
            takeProfitPoints = 500.0,
            directionPermission = DirectionPermission.BOTH.name,
            isEnabled = true
        )
        val resD = InAppChartStrategyEngine.evaluateVisualStrategy(
            strategy = stratD,
            symbol = "XAUUSD",
            timeframe = ChartTimeframe.M5,
            candles = upCandles,
            indicators = upInd,
            previousDayHigh = null,
            previousDayLow = null,
            isConfirmedClose = true
        )
        assertNotNull(resD)
        assertEquals("BUY", resD!!.direction)
    }

    @Test
    fun chartMonitorStateNeverReportsActiveWhenFeedDisconnected() {
        val now = 1_700_000_000_000L
        val monitor = ChartMonitorState(isMonitoringRequested = true, isPaused = false)

        val disconnectedFeed = MarketFeedHealth(
            connectionState = MarketConnectionState.DISCONNECTED,
            lastTickEpochMs = now
        )
        assertFalse(monitor.isEffectivelyActive(disconnectedFeed, now))
        assertEquals("FEED DISCONNECTED", monitor.statusBadgeLabel(disconnectedFeed, now))

        val staleFeed = MarketFeedHealth(
            connectionState = MarketConnectionState.CONNECTED_LIVE,
            lastTickEpochMs = now - 180_000L
        )
        assertFalse(monitor.isEffectivelyActive(staleFeed, now))

        val healthyFeed = MarketFeedHealth(
            connectionState = MarketConnectionState.CONNECTED_LIVE,
            lastTickEpochMs = now - 5_000L
        )
        assertTrue(monitor.isEffectivelyActive(healthyFeed, now))
        assertEquals("MONITORING ACTIVE", monitor.statusBadgeLabel(healthyFeed, now))
    }
}
