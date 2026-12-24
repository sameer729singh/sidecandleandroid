package com.sidecandle.app.exnessapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExnessApiTest {

    @Test
    fun backendUrlValidation_allowsHttpsAndBlocksHttpLocalhostPrivateAndPlaceholder() {
        assertEquals(
            "https://sidecandle-exness-api-abc.a.run.app",
            ExnessBackendClient.validateBackendHttpsUrl("https://sidecandle-exness-api-abc.a.run.app/")
        )
        listOf(
            "",
            "http://sidecandle-exness-api-abc.a.run.app",
            "https://localhost:8080",
            "https://127.0.0.1:8080",
            "https://192.168.1.10",
            "https://YOUR_CLOUD_RUN_BACKEND.a.run.app",
            "sidecandle-exness-api-abc.a.run.app"
        ).forEach { bad ->
            val failed = runCatching { ExnessBackendClient.validateBackendHttpsUrl(bad) }.isFailure
            assertTrue("Expected failure for backend URL: $bad", failed)
        }
    }

    @Test
    fun backendUrlValidation_detectsPastedExnessCredentialsWithClearMessage() {
        val fakeKey = "exnsk-0000000000000000000000000000"
        val fakeHex = "b".repeat(128)
        assertTrue(ExnessSecretScrubber.looksLikeExnessCredential(fakeKey))
        assertTrue(ExnessSecretScrubber.looksLikeExnessCredential(fakeHex))
        assertTrue(ExnessSecretScrubber.looksLikeExnessCredential("exnsk-short"))
        assertFalse(ExnessSecretScrubber.looksLikeExnessCredential("https://sidecandle-exness-api-abc.a.run.app"))

        val keyErr = ExnessBackendClient.validateBackendUrlInputOrNull(fakeKey)
        assertTrue(keyErr != null && keyErr.contains("API key", ignoreCase = true))

        val hexErr = ExnessBackendClient.validateBackendUrlInputOrNull(fakeHex)
        assertTrue(hexErr != null && hexErr.contains("API key", ignoreCase = true))

        val missingSchemeErr = ExnessBackendClient.validateBackendUrlInputOrNull("my-service.a.run.app")
        assertTrue(missingSchemeErr != null && missingSchemeErr.contains("https://", ignoreCase = true))
    }

    @Test
    fun idempotencyKey_generatesValidKeys() {
        val key = ExnessIdempotencyKey.generate("ord")
        assertTrue(ExnessIdempotencyKey.isValid(key))
        assertFalse(ExnessIdempotencyKey.isValid("ab"))
        assertFalse(ExnessIdempotencyKey.isValid("bad key with spaces"))
    }

    @Test
    fun secretScrubber_redactsKeysHexAndBearerTokens() {
        val raw = "err exnsk-1234567890abcdef ${"a".repeat(128)} Authorization: Bearer mySecretJwt123"
        val cleaned = ExnessSecretScrubber.scrub(raw)
        assertFalse(cleaned.contains("exnsk-1234567890abcdef"))
        assertFalse(cleaned.contains("a".repeat(64)))
        assertFalse(cleaned.contains("mySecretJwt123"))
    }

    @Test
    fun baseSymbolNormalization_stripsBrokerSuffixes() {
        assertEquals("XAUUSD", ExnessApiCoordinator.normalizeBaseSymbol("XAUUSDm"))
        assertEquals("EURUSD", ExnessApiCoordinator.normalizeBaseSymbol("EURUSDc"))
        assertEquals("BTCUSD", ExnessApiCoordinator.normalizeBaseSymbol("BTCUSDz"))
    }
}
