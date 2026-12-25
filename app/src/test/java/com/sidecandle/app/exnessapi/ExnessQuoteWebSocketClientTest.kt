package com.sidecandle.app.exnessapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExnessQuoteWebSocketClientTest {

    @Test
    fun toWebSocketUrlConvertsHttpsAndHttpAndRejectsInvalidSchemes() {
        assertEquals(
            "wss://sidecandleandroid.supabase.co/functions/v1/api/api/v1/exness/ws/quotes",
            ExnessQuoteWebSocketClient.toWebSocketUrl("https://sidecandleandroid.supabase.co/functions/v1/api/")
        )
        assertEquals(
            "wss://sidecandleandroid.supabase.co/functions/v1/api/api/v1/exness/ws/quotes",
            ExnessQuoteWebSocketClient.toWebSocketUrl("HTTPS://sidecandleandroid.supabase.co/functions/v1/api")
        )
        assertEquals(
            "ws://10.0.2.2:8000/api/v1/exness/ws/quotes",
            ExnessQuoteWebSocketClient.toWebSocketUrl("http://10.0.2.2:8000/")
        )
        assertNull(ExnessQuoteWebSocketClient.toWebSocketUrl("ftp://example.com"))
        assertNull(ExnessQuoteWebSocketClient.toWebSocketUrl(""))
    }

    @Test
    fun computeBackoffMsScalesExponentiallyAndCapsAt15Seconds() {
        assertEquals(1_000L, ExnessQuoteWebSocketClient.computeBackoffMs(0))
        assertEquals(2_000L, ExnessQuoteWebSocketClient.computeBackoffMs(1))
        assertEquals(4_000L, ExnessQuoteWebSocketClient.computeBackoffMs(2))
        assertEquals(8_000L, ExnessQuoteWebSocketClient.computeBackoffMs(3))
        assertEquals(15_000L, ExnessQuoteWebSocketClient.computeBackoffMs(4))
        assertEquals(15_000L, ExnessQuoteWebSocketClient.computeBackoffMs(99))
    }
}
