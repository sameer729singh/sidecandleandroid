package com.sidecandle.app.exnessreadonly

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExnessReadOnlyTest {

    @Test
    fun supabaseUrlValidation_allowsHttpsAndBlocksHttpLocalhostPrivatePlaceholderAndKeys() {
        assertEquals(
            "https://my-exness-demo.supabase.co/functions/v1/api",
            ExnessReadOnlyClient.validateBackendHttpsUrl("https://my-exness-demo.supabase.co/functions/v1/api/")
        )
        listOf(
            "",
            "http://my-exness-demo.supabase.co/functions/v1/api",
            "https://localhost:3000",
            "https://127.0.0.1:3000",
            "https://192.168.1.5",
            "https://YOUR-PROJECT.supabase.co/functions/v1/api",
            "my-exness-demo.supabase.co/functions/v1/api",
            "exnsk-1234567890abcdef",
            "a".repeat(128)
        ).forEach { bad ->
            val failed = runCatching { ExnessReadOnlyClient.validateBackendHttpsUrl(bad) }.isFailure
            assertTrue("Expected failure for URL: $bad", failed)
        }
    }

    @Test
    fun appTokenValidation_requires24CharsAndRejectsExnessKeys() {
        val validToken = "supabase_app_token_1234567890"
        assertEquals(validToken, ExnessReadOnlyClient.validateAppToken(validToken))

        listOf(
            "",
            "short_token_123",
            "exnsk-1234567890abcdef1234567890",
            "c".repeat(128)
        ).forEach { bad ->
            val failed = runCatching { ExnessReadOnlyClient.validateAppToken(bad) }.isFailure
            assertTrue("Expected failure for APP_TOKEN: $bad", failed)
        }
    }

    @Test
    fun candlesPath_encodesInstrumentAndSupportsAllTimeframes() {
        assertEquals(
            "/candles?instrument=XAUUSDm&timeframe=M5",
            ExnessReadOnlyClient.buildCandlesPath("XAUUSDm", ExnessReadOnlyTimeframe.M5)
        )
        assertEquals(
            listOf("M1", "M5", "M15", "H1", "D1"),
            ExnessReadOnlyTimeframe.entries.map { it.apiValue }
        )
    }

    @Test
    fun secretScrubber_redactsAppTokenKeysHexAndBearerHeaders() {
        val token = "super_secret_supabase_token_987654"
        val raw = "token=$token key=exnsk-abcdef123456 hex=${"d".repeat(128)} Authorization: Bearer abc.def.ghi"
        val cleaned = ExnessReadOnlySecurity.scrub(raw, token)
        assertFalse(cleaned.contains(token))
        assertFalse(cleaned.contains("exnsk-abcdef123456"))
        assertFalse(cleaned.contains("d".repeat(64)))
        assertFalse(cleaned.contains("abc.def.ghi"))
    }

    @Test
    fun jsonPrettyPrintAndFilter_workWithoutGuessingSchema() {
        val pretty = ExnessReadOnlySecurity.prettyPrintJson("""{"account":"demo","items":[{"sym":"EURUSD"},{"sym":"XAUUSDm"}]}""")
        assertTrue(pretty.contains("\n"))
        val filtered = ExnessReadOnlySecurity.filterRawJsonLines(pretty, "XAUUSDm")
        assertTrue(filtered.contains("XAUUSDm"))
        assertEquals(pretty, ExnessReadOnlySecurity.filterRawJsonLines(pretty, ""))
    }

    @Test
    fun okHttpClient_uses60SecondTimeoutForSupabaseColdStarts() {
        val client = ExnessReadOnlyClient.defaultOkHttpClient()
        assertEquals(60_000, client.connectTimeoutMillis)
        assertEquals(60_000, client.readTimeoutMillis)
        assertEquals(60_000, client.writeTimeoutMillis)
        assertEquals(60_000, client.callTimeoutMillis)
    }
}
