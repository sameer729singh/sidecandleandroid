package com.sidecandle.app.exnessreadonly

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Strictly read-only GET client matching the user's attached Node server.js contract:
 *  - GET /account
 *  - GET /instruments
 *  - GET /candles?instrument=SYMBOL&timeframe=M5
 *
 * Uses a 60-second timeout for Render free-tier cold starts, HTTPS-only URL enforcement,
 * Authorization: Bearer <APP_TOKEN>, and zero hardcoded credentials or write methods.
 */
class ExnessReadOnlyClient(
    private val httpClient: OkHttpClient = defaultOkHttpClient()
) {

    suspend fun fetchAccount(config: ExnessReadOnlyConfig): Result<ExnessJsonUiState.Success> =
        executeGet(config, "/account")

    suspend fun fetchInstruments(config: ExnessReadOnlyConfig): Result<ExnessJsonUiState.Success> =
        executeGet(config, "/instruments")

    suspend fun fetchCandles(
        config: ExnessReadOnlyConfig,
        instrument: String,
        timeframe: ExnessReadOnlyTimeframe
    ): Result<ExnessJsonUiState.Success> = runCatching {
        val sym = instrument.trim()
        if (sym.isBlank()) {
            throw ExnessReadOnlyException(null, "Enter an instrument symbol first (e.g., XAUUSDm or EURUSD).")
        }
        if (ExnessReadOnlySecurity.looksLikeExnessCredential(sym)) {
            throw ExnessReadOnlyException(null, "Invalid instrument symbol.")
        }
        val path = buildCandlesPath(sym, timeframe)
        executeGet(config, path).getOrThrow()
    }

    private suspend fun executeGet(
        config: ExnessReadOnlyConfig,
        pathAndQuery: String
    ): Result<ExnessJsonUiState.Success> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = validateBackendHttpsUrl(config.backendUrl)
            val safeToken = validateAppToken(config.appToken)
            val request = Request.Builder()
                .url("$safeBase$pathAndQuery")
                .header("Authorization", "Bearer $safeToken")
                .header("Accept", "application/json")
                .get()
                .build()

            val startedNs = System.nanoTime()
            try {
                httpClient.newCall(request).execute().use { response ->
                    val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).toInt().coerceAtLeast(0)
                    val bodyRaw = response.body?.string().orEmpty()
                    val scrubbedRaw = ExnessReadOnlySecurity.scrub(bodyRaw, safeToken)
                    if (!response.isSuccessful) {
                        throw ExnessReadOnlyException(
                            httpStatus = response.code,
                            message = mapHttpErrorMessage(response.code, scrubbedRaw),
                            detailJson = ExnessReadOnlySecurity.prettyPrintJson(scrubbedRaw)
                        )
                    }
                    ExnessJsonUiState.Success(
                        rawJson = scrubbedRaw,
                        prettyJson = ExnessReadOnlySecurity.prettyPrintJson(scrubbedRaw),
                        httpStatus = response.code,
                        latencyMs = elapsedMs
                    )
                }
            } catch (e: ExnessReadOnlyException) {
                throw e
            } catch (e: SocketTimeoutException) {
                throw ExnessReadOnlyException(
                    httpStatus = null,
                    message = "Request timed out after 60 seconds. Your Render free server may still be waking up—please tap Retry."
                )
            } catch (e: InterruptedIOException) {
                throw ExnessReadOnlyException(
                    httpStatus = null,
                    message = "Connection timed out after 60 seconds. Check your Render service status and tap Retry."
                )
            } catch (e: UnknownHostException) {
                throw ExnessReadOnlyException(
                    httpStatus = null,
                    message = "Could not reach that hostname. Double-check your https://...onrender.com URL."
                )
            } catch (e: Exception) {
                val safeMsg = ExnessReadOnlySecurity.scrub(e.message ?: "Network error.", safeToken)
                throw ExnessReadOnlyException(httpStatus = null, message = safeMsg)
            }
        }
    }

    private fun mapHttpErrorMessage(status: Int, bodyRaw: String): String {
        val parsed = runCatching { JSONObject(bodyRaw) }.getOrNull()
        val serverErr = parsed?.optString("error").orEmpty()
        return when (status) {
            401 -> "Unauthorized (HTTP 401). Make sure APP_TOKEN matches the value set on Render."
            404 -> "Endpoint not found (HTTP 404). Make sure your backend is running server.js."
            405 -> "Method blocked (HTTP 405). server.js is strictly read-only (GET only)."
            429 -> "Rate limited by Exness (HTTP 429). Wait a few seconds and tap Retry."
            502 -> "Exness request failed via server.js (HTTP 502). Check the JSON detail below or Render logs."
            else -> if (serverErr.isNotBlank()) "HTTP $status: $serverErr" else "Server returned HTTP $status."
        }
    }

    companion object {
        const val TIMEOUT_SECONDS = 60L

        fun buildCandlesPath(instrument: String, timeframe: ExnessReadOnlyTimeframe): String {
            val encodedInstrument = URLEncoder.encode(instrument.trim(), StandardCharsets.UTF_8.name())
            return "/candles?instrument=$encodedInstrument&timeframe=${timeframe.apiValue}"
        }

        fun validateBackendUrlInputOrNull(rawUrl: String): String? {
            if (rawUrl.isBlank()) return null
            return runCatching { validateBackendHttpsUrl(rawUrl) }.exceptionOrNull()?.message
        }

        fun validateAppTokenInputOrNull(rawToken: String): String? {
            if (rawToken.isBlank()) return null
            return runCatching { validateAppToken(rawToken) }.exceptionOrNull()?.message
        }

        fun validateBackendHttpsUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) {
                throw IllegalArgumentException("Enter your Render HTTPS URL first (e.g., https://your-app.onrender.com).")
            }
            if (ExnessReadOnlySecurity.looksLikeExnessCredential(trimmed)) {
                throw IllegalArgumentException(
                    "That looks like an Exness API key or secret, not a server URL. Keep Exness keys strictly on Render."
                )
            }
            if (trimmed.contains("YOUR-APP", ignoreCase = true) || trimmed.contains("YOUR_APP", ignoreCase = true)) {
                throw IllegalArgumentException("Replace the placeholder with your real Render https://...onrender.com URL.")
            }
            if (!trimmed.contains("://") && trimmed.contains('.') && !trimmed.contains(' ')) {
                throw IllegalArgumentException("Include https:// at the start (e.g., https://your-app.onrender.com).")
            }
            val parsed = trimmed.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Invalid backend URL. Paste your https://...onrender.com URL.")
            if (!parsed.isHttps) {
                throw IllegalArgumentException("Backend URL must use HTTPS (https://...).")
            }
            val host = parsed.host.lowercase(Locale.US)
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".localhost")) {
                throw IllegalArgumentException("Use your public Render HTTPS URL (localhost is blocked).")
            }
            if (isPrivateOrLoopbackIp(host)) {
                throw IllegalArgumentException("Private or loopback IPs are blocked. Use your public Render HTTPS URL.")
            }
            val portPart = if (parsed.port != 443) ":${parsed.port}" else ""
            return "https://${parsed.host}$portPart"
        }

        fun validateAppToken(rawToken: String): String {
            val trimmed = rawToken.trim()
            if (trimmed.isBlank()) {
                throw IllegalArgumentException("Enter your APP_TOKEN (24+ characters) set in Render environment variables.")
            }
            if (ExnessReadOnlySecurity.looksLikeExnessCredential(trimmed)) {
                throw IllegalArgumentException(
                    "Do NOT enter your Exness API key or secret here. Enter the separate APP_TOKEN you set on Render."
                )
            }
            if (trimmed.length < ExnessReadOnlyConfig.MIN_APP_TOKEN_LENGTH) {
                throw IllegalArgumentException(
                    "APP_TOKEN must be at least ${ExnessReadOnlyConfig.MIN_APP_TOKEN_LENGTH} characters (matching server.js)."
                )
            }
            return trimmed
        }

        private fun isPrivateOrLoopbackIp(host: String): Boolean {
            val looksNumeric = host.all { it.isDigit() || it == '.' } || host.contains(':')
            if (!looksNumeric) return false
            return runCatching {
                val addr = InetAddress.getByName(host)
                addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isAnyLocalAddress
            }.getOrDefault(false)
        }

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
