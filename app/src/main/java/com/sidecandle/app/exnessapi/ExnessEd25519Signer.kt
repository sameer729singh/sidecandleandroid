package com.sidecandle.app.exnessapi

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

data class ExnessSignedHeaders(
    val headers: Map<String, String>,
    val payloadJson: String
)

data class KeyValidationResult(
    val valid: Boolean,
    val message: String
)

/**
 * Pure Kotlin/BouncyCastle Ed25519 request signer implementing the official
 * Exness API v1 request-signing contract (Host Discovery, Trading, Account, WebSockets).
 *
 * Works identically on Android (minSdk 26+) and in JVM unit tests.
 */
object ExnessEd25519Signer {
    const val SIGN_VERSION = 1
    const val EMPTY_BODY_SHA256_B64URL = "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU"
    const val DEFAULT_PRIMARY_GATEWAY = "https://api.exness.com"
    const val DEFAULT_FALLBACK_GATEWAY = "https://api.exness-api.com"

    private val hex128Regex = Regex("^[0-9a-fA-F]{128}$")
    private val accountIdRegex = Regex("^[0-9]{1,20}$")

    fun isValidAccountId(accountId: String): Boolean =
        accountIdRegex.matches(accountId.trim())

    fun b64UrlNoPad(data: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(data)

    fun sha256B64Url(body: ByteArray): String {
        if (body.isEmpty()) return EMPTY_BODY_SHA256_B64URL
        val digest = MessageDigest.getInstance("SHA-256").digest(body)
        return b64UrlNoPad(digest)
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex string must have even length." }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    /**
     * Validates Exness-generated 128-hex-char Ed25519 key material (32-byte seed + 32-byte public key)
     * and checks that the derived public key matches the embedded public key half.
     */
    fun validateSecretKeyHex128(secretHex: String): KeyValidationResult {
        val clean = secretHex.trim()
        if (!hex128Regex.matches(clean)) {
            return KeyValidationResult(
                valid = false,
                message = "Exness secret key must be exactly 128 hexadecimal characters (got ${clean.length})."
            )
        }
        return runCatching {
            val raw = hexToBytes(clean)
            val seed = raw.copyOfRange(0, 32)
            val expectedPub = raw.copyOfRange(32, 64)
            val privateParams = Ed25519PrivateKeyParameters(seed, 0)
            val derivedPub = privateParams.generatePublicKey().encoded
            if (!derivedPub.contentEquals(expectedPub)) {
                KeyValidationResult(
                    valid = false,
                    message = "Ed25519 key mismatch: public half does not match the 32-byte seed."
                )
            } else {
                KeyValidationResult(valid = true, message = "Valid Ed25519 key pair.")
            }
        }.getOrElse {
            KeyValidationResult(
                valid = false,
                message = "Secret key could not be parsed as a valid Ed25519 key pair."
            )
        }
    }

    /**
     * Normalizes and validates an upstream Exness HTTPS URL.
     * Rejects non-HTTPS schemes, localhost, private/loopback/link-local IPs.
     */
    fun validateRemoteHttpsUrl(rawUrl: String): String {
        var trimmed = rawUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Exness host URL must not be empty." }
        if (!trimmed.lowercase(Locale.US).startsWith("https://") &&
            !trimmed.lowercase(Locale.US).startsWith("http://")
        ) {
            trimmed = "https://$trimmed"
        }
        val uri = java.net.URI(trimmed)
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        require(scheme == "https") { "Only HTTPS URLs are permitted for Exness upstream requests." }
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        require(host.isNotEmpty()) { "Invalid Exness host URL." }
        require(host != "localhost" && !host.endsWith(".local") && !host.endsWith(".localhost")) {
            "Localhost hosts are not permitted for Exness upstream requests."
        }
        if (isDisallowedIpLiteral(host)) {
            throw IllegalArgumentException("Private or loopback IP addresses are not permitted for Exness upstream requests.")
        }
        val portPart = if (uri.port != -1 && uri.port != 443) ":${uri.port}" else ""
        return "https://$host$portPart"
    }

    private fun isDisallowedIpLiteral(host: String): Boolean {
        val clean = host.trim('[', ']')
        val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(clean)
        if (ipv4 != null) {
            val (a, b) = ipv4.destructured.let { it.component1().toInt() to it.component2().toInt() }
            return a == 127 || a == 10 || a == 0 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254)
        }
        if (clean == "::1" || clean == "::" || clean.startsWith("fe80:") || clean.startsWith("fc") || clean.startsWith("fd")) {
            return true
        }
        return false
    }

    /**
     * Signs an HTTP REST or WebSocket GET handshake request per Exness API v1 specification.
     *
     * Note: JSONObject serialization produces compact UTF-8 JSON without spaces.
     * We build the exact JSON string manually with proper escaping to guarantee byte-for-byte
     * determinism across JVM and Android runtimes.
     */
    fun signRequest(
        apiKey: String,
        secretHex: String,
        method: String,
        pathAndQuery: String,
        bodyBytes: ByteArray = ByteArray(0),
        idempotencyKey: String = "",
        timestampMs: Long = System.currentTimeMillis()
    ): ExnessSignedHeaders {
        val cleanApiKey = apiKey.trim()
        val cleanHex = secretHex.trim().lowercase(Locale.US)
        val cleanMethod = method.trim().uppercase(Locale.US)
        val cleanPath = if (pathAndQuery.startsWith("/")) pathAndQuery else "/$pathAndQuery"

        require(cleanApiKey.isNotEmpty()) { "Exness API key must not be empty." }
        require(hex128Regex.matches(cleanHex)) { "Exness secret key must be 128 hexadecimal characters." }

        if (cleanMethod == "GET" || cleanMethod == "HEAD") {
            require(idempotencyKey.isEmpty()) { "EXN-IDEMPOTENCY-KEY must be empty for $cleanMethod requests." }
        } else {
            require(ExnessIdempotencyKey.isValid(idempotencyKey)) {
                "EXN-IDEMPOTENCY-KEY must match [A-Za-z0-9._~-]{5,128} for $cleanMethod requests."
            }
        }

        val bodyHash = sha256B64Url(bodyBytes)
        val payloadJson = buildString {
            append('{')
            append("\"api_key\":").append(JSONObject.quote(cleanApiKey)).append(',')
            append("\"idempotency_key\":").append(JSONObject.quote(idempotencyKey)).append(',')
            append("\"timestamp\":").append(timestampMs).append(',')
            append("\"sign_version\":").append(SIGN_VERSION).append(',')
            append("\"method\":").append(JSONObject.quote(cleanMethod)).append(',')
            append("\"path\":").append(JSONObject.quote(cleanPath)).append(',')
            append("\"body_hash\":").append(JSONObject.quote(bodyHash))
            append('}')
        }
        val payloadBytes = payloadJson.toByteArray(StandardCharsets.UTF_8)

        val seed = hexToBytes(cleanHex.substring(0, 64))
        val privateKey = Ed25519PrivateKeyParameters(seed, 0)
        val signer = Ed25519Signer()
        signer.init(true, privateKey)
        signer.update(payloadBytes, 0, payloadBytes.size)
        val signature = signer.generateSignature()

        val headers = linkedMapOf(
            "EXN-API-KEY" to cleanApiKey,
            "EXN-IDEMPOTENCY-KEY" to idempotencyKey,
            "EXN-TIMESTAMP" to timestampMs.toString(),
            "EXN-SIGN-VERSION" to SIGN_VERSION.toString(),
            "EXN-DATA" to b64UrlNoPad(payloadBytes),
            "EXN-SIGN" to b64UrlNoPad(signature)
        )
        return ExnessSignedHeaders(headers = headers, payloadJson = payloadJson)
    }

    /** Produces a safe masked display string showing only prefix and last 4 characters. */
    fun maskApiKey(apiKey: String): String {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return ""
        if (clean.length <= 10) return "****"
        return "${clean.take(6)}...${clean.takeLast(4)}"
    }
}
