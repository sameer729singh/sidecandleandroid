package com.sidecandle.app

import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.marketdata.MarketCandle
import com.sidecandle.app.marketdata.MarketDataValidator
import com.sidecandle.app.ui.chart.LiveCandleAnimationState
import com.sidecandle.app.ui.chart.formatCompactVolume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartLiveMathAndBackoffTest {

    @Test
    fun reconnectBackoffFollowsExactExponentialCurveWith15sCap() {
        assertEquals(1_000L, MarketDataValidator.computeReconnectBackoffMs(1))
        assertEquals(2_000L, MarketDataValidator.computeReconnectBackoffMs(2))
        assertEquals(4_000L, MarketDataValidator.computeReconnectBackoffMs(3))
        assertEquals(8_000L, MarketDataValidator.computeReconnectBackoffMs(4))
        assertEquals(15_000L, MarketDataValidator.computeReconnectBackoffMs(5))
        assertEquals(15_000L, MarketDataValidator.computeReconnectBackoffMs(10))
        assertEquals(1_000L, MarketDataValidator.computeReconnectBackoffMs(0))
    }

    @Test
    fun applyTickEnforcesStrictOhlcAndSpawnsFromPreviousClose() {
        val t0 = 1_700_000_000_000L - (1_700_000_000_000L % ChartTimeframe.M5.durationMs)
        val initial = listOf(
            MarketCandle(
                openTimeEpochMs = t0,
                open = 2650.0,
                high = 2652.0,
                low = 2649.0,
                close = 2651.2,
                volume = 100.0,
                isClosed = false
            )
        )

        val tickUp = LiveQuoteTick(
            symbol = "XAUUSD",
            bid = 2654.4,
            ask = 2654.6,
            lastPrice = 2654.5,
            timestampEpochMs = t0 + 60_000L,
            volumeDelta = 12.5,
            providerId = "test"
        )
        val (updatedSameBar, closed1) = MarketDataValidator.applyTickToCandles(initial, tickUp, ChartTimeframe.M5)
        assertNull(closed1)
        assertEquals(1, updatedSameBar.size)
        val forming = updatedSameBar.last()
        assertEquals(2654.5, forming.close, 1e-6)
        assertEquals(2654.5, forming.high, 1e-6)
        assertEquals(2649.0, forming.low, 1e-6)
        assertEquals(112.5, forming.volume, 1e-6)

        val tickNextBar = LiveQuoteTick(
            symbol = "XAUUSD",
            bid = 2655.9,
            ask = 2656.1,
            lastPrice = 2656.0,
            timestampEpochMs = t0 + ChartTimeframe.M5.durationMs + 5_000L,
            volumeDelta = 5.0,
            providerId = "test"
        )
        val (rolled, closed2) = MarketDataValidator.applyTickToCandles(updatedSameBar, tickNextBar, ChartTimeframe.M5)
        assertNotNull(closed2)
        assertTrue(closed2!!.isClosed)
        assertEquals(2, rolled.size)
        val spawned = rolled.last()
        assertEquals(forming.close, spawned.open, 1e-6)
        assertEquals(2656.0, spawned.high, 1e-6)
        assertEquals(2654.5, spawned.low, 1e-6)
        assertEquals(2656.0, spawned.close, 1e-6)
        assertFalse(spawned.isClosed)
    }

    @Test
    fun applyTickRejectsInvalidPrices() {
        val t0 = 1_700_000_000_000L
        val base = listOf(MarketCandle(t0, 100.0, 102.0, 99.0, 101.0, 10.0, false))
        val zeroTick = LiveQuoteTick("BTCUSDT", 0.0, 0.0, 0.0, t0 + 1_000L, 1.0, "test")
        val nanTick = LiveQuoteTick("BTCUSDT", Double.NaN, Double.NaN, Double.NaN, t0 + 2_000L, 1.0, "test")
        val negTick = LiveQuoteTick("BTCUSDT", -5.0, -4.0, -4.5, t0 + 3_000L, 1.0, "test")

        assertEquals(base, MarketDataValidator.applyTickToCandles(base, zeroTick, ChartTimeframe.M1).first)
        assertEquals(base, MarketDataValidator.applyTickToCandles(base, nanTick, ChartTimeframe.M1).first)
        assertEquals(base, MarketDataValidator.applyTickToCandles(base, negTick, ChartTimeframe.M1).first)
    }

    @Test
    fun sanitizeAndSortCandlesDeduplicatesAndOrdersAscending() {
        val c2 = MarketCandle(2_000L, 10.0, 11.0, 9.5, 10.5, 5.0, false)
        val c1 = MarketCandle(1_000L, 9.0, 10.5, 8.8, 10.0, 4.0, true)
        val c2Updated = MarketCandle(2_000L, 10.0, 12.0, 9.5, 11.8, 9.0, false)
        val bad = MarketCandle(3_000L, Double.NaN, 12.0, 9.5, 11.8, 1.0, false)

        val cleaned = MarketDataValidator.sanitizeAndSortCandles(listOf(c2, c1, bad, c2Updated))
        assertEquals(2, cleaned.size)
        assertEquals(1_000L, cleaned[0].openTimeEpochMs)
        assertEquals(2_000L, cleaned[1].openTimeEpochMs)
        assertEquals(11.8, cleaned[1].close, 1e-6)
    }

    @Test
    fun liveCandleAnimationStateSmoothlyInterpolatesAndDecaysGlow() {
        val anim = LiveCandleAnimationState()
        val c1 = MarketCandle(1_000L, 100.0, 102.0, 99.0, 101.0, 50.0, false)
        anim.syncSeriesAndCandle("BTCUSDT|5m", c1, 100.9, 101.1)
        anim.updateYScaleTarget(95.0, 110.0, snapImmediately = true)
        assertEquals(101.0, anim.displayedClose, 1e-6)
        assertEquals(1f, anim.colorBlend, 1e-3f)

        // Bearish tick pushes close below open
        val c1Tick = c1.copy(low = 98.0, close = 98.5, volume = 80.0)
        anim.syncSeriesAndCandle("BTCUSDT|5m", c1Tick, 98.4, 98.6)
        anim.updateYScaleTarget(94.0, 108.0, snapImmediately = false)
        assertTrue(anim.hasPendingAnimation())
        assertEquals(1f, anim.flashAlpha, 1e-3f)
        assertFalse(anim.flashIsBull)

        // Step 50ms: should be between start (101.0) and target (98.5)
        anim.stepFrame(0.05f)
        assertTrue(anim.displayedClose < 101.0 && anim.displayedClose > 98.5)
        assertTrue(anim.colorBlend < 1f && anim.colorBlend > 0f)
        assertTrue(anim.displayedMinP < 95.0 && anim.displayedMinP > 94.0)

        // Step to full settle: exponential easing reaches ~95% by ~160ms and snaps cleanly to sleep
        repeat(20) { anim.stepFrame(0.05f) }
        assertFalse(anim.hasPendingAnimation())
        assertEquals(98.5, anim.displayedClose, 1e-4)
        assertEquals(0f, anim.colorBlend, 1e-3f)
        assertEquals(0f, anim.flashAlpha, 1e-3f)
        assertEquals(94.0, anim.displayedMinP, 1e-2)
    }

    @Test
    fun formatCompactVolumeHandlesScales() {
        assertEquals("0", formatCompactVolume(0.0))
        assertEquals("8.50", formatCompactVolume(8.5))
        assertEquals("425", formatCompactVolume(425.2))
        assertEquals("12.4K", formatCompactVolume(12_400.0))
        assertEquals("3.45M", formatCompactVolume(3_450_000.0))
        assertEquals("1.20B", formatCompactVolume(1_200_000_000.0))
    }
}
