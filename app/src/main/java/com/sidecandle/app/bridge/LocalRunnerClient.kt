package com.sidecandle.app.bridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

data class ExnessDemoBridgePrefs(
    val runnerBaseUrl: String = "http://192.168.1.100:8787",
    val pairingToken: String = "",
    val autoPublishEnabled: Boolean = true,
    val defaultLotSize: Double = 0.01,
    val stopLossPoints: Double = 0.0,
    val takeProfitPoints: Double = 0.0
)

data class RunnerHealthStatus(
    val reachable: Boolean = false,
    val authorized: Boolean = false,
    val accountMode: String = "UNKNOWN",
    val autoTrading: Boolean = false,
    val browserOpen: Boolean = false,
    val browserMinimized: Boolean = false,
    val message: String = "Not connected"
)

data class BridgeSignalEvent(
    val signalId: String,
    val strategyName: String,
    val symbol: String,
    val side: String,
    val lotSize: Double,
    val stopLossPoints: Double = 0.0,
    val takeProfitPoints: Double = 0.0,
    val status: String,
    val detail: String,
    val createdAtEpochMs: Long
)

/**
 * Direct local HTTP client talking to the user's Python + Playwright desktop companion.
 * Zero Exness API keys, passwords, OTPs, or cookies are ever included in requests.
 */
object LocalRunnerClient {

    /**
     * Allows HTTPS anywhere, and plain HTTP strictly on localhost or private LAN (RFC1918) IPs.
     */
    fun isAllowedRunnerUrl(rawUrl: String): Boolean {
        val cleaned = rawUrl.trim()
        if (cleaned.isEmpty()) return false
        return runCatching {
            val uri = URI(cleaned)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
            val host = uri.host?.lowercase(Locale.US) ?: return false
            when (scheme) {
                "https" -> host.isNotBlank()
                "http" -> isLocalOrPrivateHost(host)
                else -> false
            }
        }.getOrDefault(false)
    }

    fun normalizeBaseUrl(rawUrl: String): String =
        rawUrl.trim().trimEnd('/')

    private fun isLocalOrPrivateHost(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1") return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        val (a, b) = nums[0] to nums[1]
        return a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    }

    suspend fun checkHealth(baseUrl: String, pairingToken: String): RunnerHealthStatus =
        withContext(Dispatchers.IO) {
            val cleanUrl = normalizeBaseUrl(baseUrl)
            if (!isAllowedRunnerUrl(cleanUrl)) {
                return@withContext RunnerHealthStatus(
                    message = "Use a local LAN IP (e.g. http://192.168.1.x:8787), http://127.0.0.1:8787, or https:// URL."
                )
            }
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("$cleanUrl/api/health").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 4000
                    if (pairingToken.isNotBlank()) {
                        setRequestProperty("X-Pairing-Token", pairingToken.trim())
                    }
                }
                val code = conn.responseCode
                val body = readBody(conn)
                if (code == 401 || code == 403) {
                    return@withContext RunnerHealthStatus(
                        reachable = true,
                        authorized = false,
                        message = "Pairing token rejected. Copy the token shown in the desktop UI."
                    )
                }
                if (code !in 200..299) {
                    return@withContext RunnerHealthStatus(
                        reachable = true,
                        authorized = false,
                        message = "Runner returned HTTP $code."
                    )
                }
                val json = JSONObject(body)
                val mode = json.optString("account_mode", "UNKNOWN")
                val autoOn = json.optBoolean("auto_trading", false)
                val browserOpen = json.optBoolean("browser_open", false)
                val minimized = json.optBoolean("browser_minimized", false)
                val authOk = json.optBoolean("authorized", true)
                val label = when {
                    !authOk -> "Connected, enter matching pairing token."
                    mode == "REAL" -> "SAFETY BLOCK: REAL account active on PC."
                    mode == "DEMO" && autoOn -> "Connected · DEMO · Auto Trading ON"
                    mode == "DEMO" -> "Connected · DEMO verified · Auto Trading OFF"
                    else -> "Connected · Sign in & verify DEMO on PC"
                }
                RunnerHealthStatus(
                    reachable = true,
                    authorized = authOk,
                    accountMode = mode,
                    autoTrading = autoOn,
                    browserOpen = browserOpen,
                    browserMinimized = minimized,
                    message = label
                )
            } catch (e: Exception) {
                RunnerHealthStatus(
                    reachable = false,
                    message = "Cannot reach $cleanUrl (${e.message ?: "network error"})."
                )
            } finally {
                conn?.disconnect()
            }
        }

    suspend fun sendSignal(
        baseUrl: String,
        pairingToken: String,
        signalId: String,
        strategyName: String,
        symbol: String,
        side: String,
        candleTimestampMs: Long,
        lotSize: Double,
        stopLossPoints: Double,
        takeProfitPoints: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = normalizeBaseUrl(baseUrl)
            require(isAllowedRunnerUrl(cleanUrl)) {
                "Invalid runner URL. Use your PC's local IP (e.g. http://192.168.1.x:8787) or HTTPS."
            }
            require(pairingToken.trim().isNotEmpty()) {
                "Enter the pairing token shown in the desktop UI."
            }
            val payload = JSONObject().apply {
                put("signalId", signalId)
                put("strategyName", strategyName.trim().take(80))
                put("symbol", symbol.trim().uppercase(Locale.US))
                put("side", side.trim().uppercase(Locale.US))
                put("candleTimestampMs", candleTimestampMs)
                put("lotSize", lotSize)
                put("stopLossPoints", stopLossPoints.coerceAtLeast(0.0))
                put("takeProfitPoints", takeProfitPoints.coerceAtLeast(0.0))
                if (stopLossPrice != null && stopLossPrice > 0.0) put("stopLossPrice", stopLossPrice)
                if (takeProfitPrice != null && takeProfitPrice > 0.0) put("takeProfitPrice", takeProfitPrice)
                put("source", "SIDE_CANDLE_ANDROID")
                put("createdAtEpochMs", System.currentTimeMillis())
            }

            var conn: HttpURLConnection? = null
            try {
                conn = (URL("$cleanUrl/api/signals").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("X-Pairing-Token", pairingToken.trim())
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }
                val code = conn.responseCode
                val body = readBody(conn)
                if (code == 401 || code == 403) {
                    error("Pairing token rejected by desktop runner.")
                }
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(body).optString("detail", "") }.getOrDefault("")
                    error(msg.ifBlank { "Desktop runner returned HTTP $code." })
                }
                val json = runCatching { JSONObject(body) }.getOrNull()
                json?.optString("message")?.ifBlank { "Queued on PC runner" } ?: "Queued on PC runner"
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = runCatching { conn.inputStream }.getOrNull() ?: conn.errorStream ?: return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }
}

/**
 * Unified non-blocking dispatcher for live bot signals & test signals.
 * Delivers primarily over direct local HTTP to the Playwright desktop companion,
 * and optionally mirrors non-secret records to Firestore when signed in.
 */
class LiveSignalDispatcher(
    private val prefsProvider: () -> ExnessDemoBridgePrefs,
    private val firestoreBridgeProvider: () -> BotSignalBridge? = { null },
    private val userIdProvider: () -> String? = { null }
) {
    private val _health = MutableStateFlow(RunnerHealthStatus())
    val health: StateFlow<RunnerHealthStatus> = _health.asStateFlow()

    private val _recentEvents = MutableStateFlow<List<BridgeSignalEvent>>(emptyList())
    val recentEvents: StateFlow<List<BridgeSignalEvent>> = _recentEvents.asStateFlow()

    private val sentIds = LinkedHashSet<String>()

    suspend fun refreshHealth(overrideUrl: String? = null, overrideToken: String? = null): RunnerHealthStatus {
        val prefs = prefsProvider()
        val status = LocalRunnerClient.checkHealth(
            baseUrl = overrideUrl ?: prefs.runnerBaseUrl,
            pairingToken = overrideToken ?: prefs.pairingToken
        )
        _health.value = status
        return status
    }

    suspend fun dispatchSignal(
        strategyName: String,
        symbol: String,
        side: String,
        candleTimestampMs: Long,
        lotSizeOverride: Double? = null,
        stopLossPointsOverride: Double? = null,
        takeProfitPointsOverride: Double? = null,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        isManualTest: Boolean = false
    ): Result<BridgeSignalEvent> {
        val prefs = prefsProvider()
        if (!isManualTest && !prefs.autoPublishEnabled) {
            return Result.failure(IllegalStateException("Auto-send to Exness Demo PC runner is turned OFF."))
        }
        val normSide = side.trim().uppercase(Locale.US)
        val normSymbol = symbol.trim().uppercase(Locale.US)
        val signalId = BotSignalIdGenerator.computeSignalId(strategyName, normSymbol, normSide, candleTimestampMs)

        // Prevent duplicate sends inside the same app session
        val isDuplicate = synchronized(sentIds) {
            if (signalId in sentIds) {
                true
            } else {
                sentIds.add(signalId)
                while (sentIds.size > 300) {
                    val first = sentIds.iterator().next()
                    sentIds.remove(first)
                }
                false
            }
        }
        if (isDuplicate && !isManualTest) {
            return Result.failure(IllegalStateException("Duplicate signal suppressed ($signalId)."))
        }

        val resolvedLot = (lotSizeOverride ?: prefs.defaultLotSize).coerceIn(0.01, 100.0)
        val resolvedSlPts = (stopLossPointsOverride ?: prefs.stopLossPoints).coerceAtLeast(0.0)
        val resolvedTpPts = (takeProfitPointsOverride ?: prefs.takeProfitPoints).coerceAtLeast(0.0)

        // Primary: Direct local HTTP POST to PC Playwright runner
        val pcResult = LocalRunnerClient.sendSignal(
            baseUrl = prefs.runnerBaseUrl,
            pairingToken = prefs.pairingToken,
            signalId = signalId,
            strategyName = strategyName,
            symbol = normSymbol,
            side = normSide,
            candleTimestampMs = candleTimestampMs,
            lotSize = resolvedLot,
            stopLossPoints = resolvedSlPts,
            takeProfitPoints = resolvedTpPts,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = takeProfitPrice
        )

        // Secondary best-effort non-secret Firestore mirror (never blocks or fails local delivery)
        val uid = userIdProvider()?.trim().orEmpty()
        val fsBridge = firestoreBridgeProvider()
        if (uid.isNotEmpty() && fsBridge != null) {
            runCatching {
                fsBridge.publishSignal(
                    uid = uid,
                    strategyName = strategyName,
                    symbol = normSymbol,
                    side = normSide,
                    candleTimestampMs = candleTimestampMs,
                    lotSize = resolvedLot,
                    stopLossPrice = stopLossPrice,
                    takeProfitPrice = takeProfitPrice
                )
            }
        }

        val now = System.currentTimeMillis()
        val event = if (pcResult.isSuccess) {
            BridgeSignalEvent(
                signalId = signalId,
                strategyName = strategyName,
                symbol = normSymbol,
                side = normSide,
                lotSize = resolvedLot,
                stopLossPoints = resolvedSlPts,
                takeProfitPoints = resolvedTpPts,
                status = "SENT",
                detail = pcResult.getOrDefault("Sent to PC runner"),
                createdAtEpochMs = now
            )
        } else {
            BridgeSignalEvent(
                signalId = signalId,
                strategyName = strategyName,
                symbol = normSymbol,
                side = normSide,
                lotSize = resolvedLot,
                stopLossPoints = resolvedSlPts,
                takeProfitPoints = resolvedTpPts,
                status = "ERROR",
                detail = pcResult.exceptionOrNull()?.message ?: "Could not reach PC runner.",
                createdAtEpochMs = now
            )
        }
        _recentEvents.update { list -> (listOf(event) + list).take(40) }
        return if (pcResult.isSuccess) {
            Result.success(event)
        } else {
            Result.failure(pcResult.exceptionOrNull() ?: IllegalStateException(event.detail))
        }
    }
}
