package com.sidecandle.app

import com.sidecandle.app.broker.NewsFilterEngine
import com.sidecandle.app.ui.components.splitCurrencyParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class V3FeaturesTest {

    @Test
    fun splitCurrencyParts_formatsThousandsAndDecimalsCleanly() {
        val (whole, cents) = splitCurrencyParts(9953.69)
        assertEquals("$9,953", whole)
        assertEquals(".69", cents)
    }

    @Test
    fun splitCurrencyParts_handlesSignedPositiveAndNegative() {
        val pos = splitCurrencyParts(4.85, showSign = true)
        assertEquals("+$4", pos.first)
        assertEquals(".85", pos.second)

        val neg = splitCurrencyParts(-19.60, showSign = true)
        assertEquals("-$19", neg.first)
        assertEquals(".60", neg.second)
    }

    @Test
    fun splitCurrencyParts_handlesZeroAndSmallRounding() {
        val zero = splitCurrencyParts(0.0, showSign = true)
        assertEquals("$0", zero.first)
        assertEquals(".00", zero.second)
    }

    @Test
    fun newsFilter_generatesCpiNfpAndFomcEvents() {
        val baseMs = LocalDateTime.of(2026, 12, 1, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val events = NewsFilterEngine.generateUpcomingEvents(baseMs, lookAheadDays = 70)
        assertTrue(events.any { it.shortCode == "NFP" })
        assertTrue(events.any { it.shortCode == "CPI" })
        assertTrue(events.any { it.shortCode == "FOMC" })
        assertTrue(events.zipWithNext().all { (a, b) -> a.eventTimeUtcMs <= b.eventTimeUtcMs })
    }

    @Test
    fun newsFilter_pausesInsideBufferWindowAndClearsOutside() {
        val baseMs = LocalDateTime.of(2026, 12, 1, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val events = NewsFilterEngine.generateUpcomingEvents(baseMs, lookAheadDays = 40)
        val target = events.first { it.shortCode == "NFP" }

        // 10 minutes before release with ±15m buffer -> PAUSED
        val inside = NewsFilterEngine.evaluate(target.eventTimeUtcMs - 10 * 60_000L, enabled = true, bufferMinutes = 15)
        assertTrue(inside.isPausedForNews)
        assertNotNull(inside.activeEvent)
        assertEquals("NFP", inside.activeEvent?.shortCode)

        // 20 minutes after release with ±15m buffer -> CLEAR
        val outside = NewsFilterEngine.evaluate(target.eventTimeUtcMs + 20 * 60_000L, enabled = true, bufferMinutes = 15)
        assertFalse(outside.isPausedForNews)
        assertNull(outside.activeEvent)

        // Disabled inside window -> NEVER paused
        val disabled = NewsFilterEngine.evaluate(target.eventTimeUtcMs, enabled = false, bufferMinutes = 15)
        assertFalse(disabled.isPausedForNews)
        assertEquals("OFF", disabled.statusBadgeText)
    }

    @Test
    fun newsFilter_formatUtcEventTimeContainsUtc() {
        val ms = LocalDateTime.of(2026, 12, 4, 13, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val formatted = NewsFilterEngine.formatUtcEventTime(ms)
        assertTrue(formatted.contains("Dec 04"))
        assertTrue(formatted.contains("13:30 UTC"))
    }
}
