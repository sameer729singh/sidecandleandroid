package com.sidecandle.app.exnessapi

import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

class ExnessEmbeddedHostTest {

    private fun generateSyntheticHex128Key(): Pair<String, Ed25519PublicKeyParameters> {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = gen.generateKeyPair()
        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub = pair.public as Ed25519PublicKeyParameters
        val combined = priv.encoded + pub.encoded
        val hex = combined.joinToString("") { "%02x".format(it) }
        return hex to pub
    }

    @Test
    fun ed25519KeyValidationPassesValidSyntheticKeyAndRejectsCorruptKey() {
        val (validHex, _) = generateSyntheticHex128Key()
        assertEquals(128, validHex.length)
        assertTrue(ExnessEd25519Signer.validateSecretKeyHex128(validHex).valid)

        // Flip last hex digit to break seed <-> public half match
        val lastChar = if (validHex.last() == '0') '1' else '0'
        val corrupted = validHex.dropLast(1) + lastChar
        assertFalse(ExnessEd25519Signer.validateSecretKeyHex128(corrupted).valid)

        assertFalse(ExnessEd25519Signer.validateSecretKeyHex128("abcd").valid)
    }

    @Test
    fun ed25519RequestSignatureVerifiesAgainstPublicKey() {
        val (secretHex, pubKey) = generateSyntheticHex128Key()
        val signed = ExnessEd25519Signer.signRequest(
            apiKey = "exnsk-synthetic-test-key",
            secretHex = secretHex,
            method = "GET",
            pathAndQuery = "/v1/trading/access-point?account_id=123456789",
            bodyBytes = ByteArray(0),
            idempotencyKey = "",
            timestampMs = 1798288000000L
        )

        val exnData = signed.headers["EXN-DATA"]!!
        val exnSign = signed.headers["EXN-SIGN"]!!
        assertEquals("exnsk-synthetic-test-key", signed.headers["EXN-API-KEY"])
        assertEquals("", signed.headers["EXN-IDEMPOTENCY-KEY"])
        assertEquals("1", signed.headers["EXN-SIGN-VERSION"])
        assertEquals("1798288000000", signed.headers["EXN-TIMESTAMP"])

        val decodedData = Base64.getUrlDecoder().decode(exnData)
        val decodedJson = JSONObject(String(decodedData, StandardCharsets.UTF_8))
        assertEquals(ExnessEd25519Signer.EMPTY_BODY_SHA256_B64URL, decodedJson.getString("body_hash"))
        assertEquals("/v1/trading/access-point?account_id=123456789", decodedJson.getString("path"))
        assertEquals("GET", decodedJson.getString("method"))

        val sigBytes = Base64.getUrlDecoder().decode(exnSign)
        val verifier = Ed25519Signer()
        verifier.init(false, pubKey)
        verifier.update(decodedData, 0, decodedData.size)
        assertTrue(verifier.verifySignature(sigBytes))
    }

    @Test(expected = IllegalArgumentException::class)
    fun postRequestRequiresValidIdempotencyKey() {
        val (secretHex, _) = generateSyntheticHex128Key()
        ExnessEd25519Signer.signRequest(
            apiKey = "exnsk-synthetic-test-key",
            secretHex = secretHex,
            method = "POST",
            pathAndQuery = "/v1/trading/accounts/12345/positions",
            bodyBytes = "{}".toByteArray(StandardCharsets.UTF_8),
            idempotencyKey = ""
        )
    }

    @Test
    fun remoteHttpsUrlValidatorAllowsExnessHostsAndBlocksLocalhostOrHttp() {
        assertEquals("https://api.exness.com", ExnessEd25519Signer.validateRemoteHttpsUrl("api.exness.com"))
        assertEquals("https://api.exness-api.com", ExnessEd25519Signer.validateRemoteHttpsUrl("https://api.exness-api.com/"))

        val disallowed = listOf(
            "http://api.exness.com",
            "https://localhost:8765",
            "https://127.0.0.1:8765",
            "https://192.168.1.5",
            "https://10.0.0.1"
        )
        disallowed.forEach { bad ->
            val failed = runCatching { ExnessEd25519Signer.validateRemoteHttpsUrl(bad) }.isFailure
            assertTrue("Expected rejection for $bad", failed)
        }
    }

    @Test
    fun parsesSnapshotCandlesDealsAndWebSocketTick() {
        val snapshotJson = """
            {
              "account_state": { "balance": "1000.50", "equity": "1025.75", "used_margin": "100.00" },
              "positions": [{
                "position_id": "9001", "instrument": "XAUUSDm", "direction": "buy",
                "volume": "0.05", "open_price": "2650.10", "state": "open"
              }],
              "orders": [{
                "order_id": "7001", "position_id": "9001", "order_type": "sltp", "state": "placed"
              }]
            }
        """.trimIndent()
        val snap = ExnessDirectClient.parseSnapshot(snapshotJson)
        assertEquals("1000.50", snap.accountState.balance)
        assertEquals("1025.75", snap.accountState.equity)
        assertEquals("925.75", snap.accountState.freeMargin)
        assertEquals("25.25", snap.accountState.unrealizedPnl)
        assertEquals(1, snap.openPositions.size)
        assertEquals("9001", snap.activeOrders.single().positionId)

        val candlesJson = """
            { "candles": [{ "time": "2026-12-26T12:00:00Z", "open": 2650.0, "high": 2655.0, "low": 2648.5, "close": 2653.25, "volume": 120.0 }] }
        """.trimIndent()
        val bars = ExnessDirectClient.parseCandles(candlesJson)
        assertEquals(1, bars.size)
        assertEquals(2653.25, bars.first().close, 0.0001)

        val dealsJson = """
            {
              "items": [{
                "event_time": "2026-12-26T11:50:00Z",
                "deal": {
                  "deal_id": "555", "instrument": "EURUSDm", "direction": "sell",
                  "volume": "0.10", "price": "1.08500", "profit": { "amount": "12.40" }
                }
              }]
            }
        """.trimIndent()
        val deals = ExnessDirectClient.parseDealsHistory(dealsJson)
        assertEquals(1, deals.size)
        assertEquals("555", deals.first().dealId)
        assertEquals("12.40", deals.first().profit)

        val tick = ExnessDirectWebSocketClient.parseTickMessage(
            """{"instrument":"XAUUSDm","bid":2650.10,"ask":2650.35,"timestamp":"2026-12-26T12:00:01Z"}"""
        )
        assertNotNull(tick)
        assertEquals("XAUUSDm", tick!!.instrument)
        assertEquals("25.0", tick.spreadPoints)
    }

    @Test
    fun embeddedServerServesHealthAndGuardsProtectedRoutes() {
        val port = ServerSocket(0).use { it.localPort }
        val token = "test-local-token-abcdefghijklmnopqrstuvwxyz-123456"
        val server = EmbeddedExnessServer(
            host = "127.0.0.1",
            port = port,
            authTokenProvider = { token },
            directClient = ExnessDirectClient(credentialsProvider = { ExnessCredentials() }),
            uiStateProvider = {
                ExnessApiUiState(
                    accountId = "21000216242",
                    embeddedServerRunning = true,
                    embeddedServerUrl = "http://127.0.0.1:$port"
                )
            },
            liveQuotesFlow = MutableStateFlow(emptyMap())
        )
        val started = server.start()
        assertTrue(started.isSuccess)
        try {
            val client = OkHttpClient()
            // /health is open on loopback
            client.newCall(Request.Builder().url("http://127.0.0.1:$port/health").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = JSONObject(resp.body!!.string())
                assertTrue(body.getBoolean("ok"))
                assertEquals("RUNNING", body.getString("server_state"))
            }
            // /api/v1/exness/status rejects unauthenticated requests
            client.newCall(Request.Builder().url("http://127.0.0.1:$port/api/v1/exness/status").build()).execute().use { resp ->
                assertEquals(401, resp.code)
            }
            // /api/v1/exness/status succeeds with local token
            client.newCall(
                Request.Builder()
                    .url("http://127.0.0.1:$port/api/v1/exness/status")
                    .header("X-SideCandle-Local-Token", token)
                    .build()
            ).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = JSONObject(resp.body!!.string())
                assertEquals("21000216242", body.getString("account_id"))
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun secretScrubberRedactsExnessKeysAndHexSecrets() {
        val (syntheticHex, _) = generateSyntheticHex128Key()
        val raw = "Error with exnsk-abcdef1234567890 and $syntheticHex"
        val scrubbed = ExnessSecretScrubber.scrub(raw)
        assertFalse(scrubbed.contains("abcdef1234567890"))
        assertFalse(scrubbed.contains(syntheticHex))
        assertTrue(scrubbed.contains("exnsk-[REDACTED]"))
        assertTrue(scrubbed.contains("[SECRET_REDACTED]"))
    }
}
