package com.sidecandle.app.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthSecurityTest {

    @Test
    fun emailValidation_acceptsValidAndRejectsInvalid() {
        assertNull(AuthValidation.validateEmail("  Trader@Example.com "))
        assertEquals("trader@example.com", AuthValidation.normalizeEmail("  Trader@Example.com "))
        assertNotNull(AuthValidation.validateEmail(""))
        assertNotNull(AuthValidation.validateEmail("not-an-email"))
        assertNotNull(AuthValidation.validateEmail("missing@domain"))
    }

    @Test
    fun passwordRegistrationPolicy_enforcesStrongPasswords() {
        assertNull(AuthValidation.validatePasswordForRegister("StrongPass123"))
        assertNotNull(AuthValidation.validatePasswordForRegister("Short1A"))
        assertNotNull(AuthValidation.validatePasswordForRegister("alllowercase123"))
        assertNotNull(AuthValidation.validatePasswordForRegister("ALLUPPERCASE123"))
        assertNotNull(AuthValidation.validatePasswordForRegister("NoDigitsHereAtAll"))
    }

    @Test
    fun backendUrlValidation_allowsPublicHttpsAndBlocksUnsafeUrls() {
        assertEquals(
            "https://sidecandle-api.supabase.co/functions/v1/api",
            AuthValidation.validateHttpsBackendUrl("https://sidecandle-api.supabase.co/functions/v1/api/")
        )
        assertEquals(
            "https://sidecandle-api.supabase.co/functions/v1/api",
            AuthValidation.validateHttpsBackendUrl("https://sidecandle-api.supabase.co/functions/v1/api/health")
        )
        assertEquals(
            "https://api.example.com:8443",
            AuthValidation.validateHttpsBackendUrl("https://api.example.com:8443/health")
        )

        val rejected = listOf(
            "",
            "http://sidecandle-api.supabase.co/functions/v1/api",
            "https://localhost:8443",
            "https://127.0.0.1:8000",
            "https://192.168.1.50:8000",
            "https://10.0.0.5:8000",
            "https://172.16.0.10",
            "sidecandle-api.supabase.co/functions/v1/api",
            "exnsk-1234567890abcdef",
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            "https://YOUR_SUPABASE_PROJECT.supabase.co/functions/v1/api",
            "https://your-project-ref.supabase.co/functions/v1/api"
        )
        rejected.forEach { bad ->
            val thrown = runCatching { AuthValidation.validateHttpsBackendUrl(bad) }.exceptionOrNull()
            assertNotNull("Expected rejection for: $bad", thrown)
        }
    }

    @Test
    fun secretScrubber_redactsTokensPasswordsAndExnessKeys() {
        val raw = "Error with exnsk-abc1234567 and eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3OCJ9.signature123456 and MyPass99!"
        val scrubbed = AuthValidation.scrubSensitive(raw, password = "MyPass99!")
        assertFalse(scrubbed.contains("abc1234567"))
        assertFalse(scrubbed.contains("signature123456"))
        assertFalse(scrubbed.contains("MyPass99!"))
        assertTrue(scrubbed.contains("[REDACTED]"))
        assertTrue(scrubbed.contains("[TOKEN_REDACTED]"))
        assertTrue(scrubbed.contains("[PASSWORD_REDACTED]"))
    }

    @Test
    fun tokenExpiryHelpers_detectExpiringAccessAndExpiredRefresh() {
        val user = AuthUser(userId = "u1", email = "trader@example.com", fullName = "Alex")
        val now = 1_000_000L
        val valid = AuthTokens(
            accessToken = "acc",
            refreshToken = "ref",
            accessExpiresAtMs = now + 300_000L,
            refreshExpiresAtMs = now + 3_600_000L,
            user = user
        )
        assertFalse(valid.isAccessExpiringSoon(nowMs = now))
        assertFalse(valid.isRefreshExpired(nowMs = now))

        val soonExpiring = valid.copy(accessExpiresAtMs = now + 30_000L)
        assertTrue(soonExpiring.isAccessExpiringSoon(nowMs = now))
        assertFalse(soonExpiring.isRefreshExpired(nowMs = now))

        val expiredRefresh = valid.copy(refreshExpiresAtMs = now - 1L)
        assertTrue(expiredRefresh.isRefreshExpired(nowMs = now))
    }

    @Test
    fun backendHealth_requiresReachableDatabaseAndOkStatus() {
        val healthy = BackendHealth(
            reachable = true,
            status = "ok",
            service = "Side Candle FastAPI",
            databaseStatus = "connected",
            databaseOk = true,
            authMode = "jwt",
            exnessConfigured = true,
            latencyMs = 142
        )
        assertTrue(healthy.isHealthy)
        assertTrue(healthy.summaryLine().contains("Backend online"))
        assertTrue(healthy.summaryLine().contains("DB: connected"))
        assertTrue(healthy.summaryLine().contains("142ms"))

        val degraded = BackendHealth(
            reachable = true,
            status = "degraded",
            service = "Side Candle FastAPI",
            databaseStatus = "disconnected",
            databaseOk = false,
            exnessConfigured = false
        )
        assertFalse(degraded.isHealthy)
        assertTrue(degraded.summaryLine().contains("Backend degraded"))
        assertTrue(degraded.summaryLine().contains("DB: disconnected"))

        val offline = BackendHealth(reachable = false, status = "ok", databaseOk = true)
        assertFalse(offline.isHealthy)

        assertEquals(
            "https://sidecandleandroid.supabase.co/functions/v1/api",
            AuthValidation.validateHttpsBackendUrl("https://sidecandleandroid.supabase.co/functions/v1/api/health")
        )
    }
}
