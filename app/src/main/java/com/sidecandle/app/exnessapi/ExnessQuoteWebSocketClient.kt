package com.sidecandle.app.exnessapi

import com.sidecandle.app.auth.AuthSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Persistent OkHttp WebSocket client for FastAPI's `/api/v1/exness/ws/quotes` stream.
 *
 * Security:
 * - Authenticates via an initial JSON `{"type":"auth","token":"<JWT>"}` frame (never URL query params).
 * - Automatically refreshes the JWT once on close code `4401` and reconnects with exponential backoff.
 * - Dynamically diffs symbol subscriptions without tearing down the open socket.
 */
class ExnessQuoteWebSocketClient(
    private val authSessionManager: AuthSessionManager? = null,
    private val httpClient: OkHttpClient = defaultWsClient(),
    private val onQuotesReceived: (List<ExnessQuote>) -> Unit,
    private val onConnectionStateChanged: (Boolean) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    @Volatile
    private var activeBaseUrl: String = ""

    @Volatile
    private var subscribedSymbols: Set<String> = emptySet()

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var isAuthenticatedReady: Boolean = false

    @Volatile
    private var intentionalDisconnect: Boolean = false

    @Volatile
    private var reconnectAttempt: Int = 0

    @Volatile
    private var authRetried: Boolean = false

    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    fun updateSubscription(baseUrl: String, symbols: Set<String>) {
        val cleanedUrl = baseUrl.trim().trimEnd('/')
        val cleanedSyms = symbols.map { it.trim().uppercase(Locale.US) }.filter { it.isNotBlank() }.take(25).toSet()

        if (cleanedUrl.isBlank() || cleanedSyms.isEmpty()) {
            disconnect()
            return
        }

        val needsNewSocket: Boolean
        val needsResubscribe: Boolean
        synchronized(lock) {
            val urlChanged = !cleanedUrl.equals(activeBaseUrl, ignoreCase = true)
            val symsChanged = cleanedSyms != subscribedSymbols
            activeBaseUrl = cleanedUrl
            subscribedSymbols = cleanedSyms
            intentionalDisconnect = false
            needsNewSocket = activeSocket == null || urlChanged
            needsResubscribe = !needsNewSocket && symsChanged && isAuthenticatedReady
        }

        if (needsNewSocket) {
            reconnectAttempt = 0
            authRetried = false
            openSocket()
        } else if (needsResubscribe) {
            sendSubscribeFrame(cleanedSyms)
        }
    }

    fun disconnect() {
        synchronized(lock) {
            intentionalDisconnect = true
            isAuthenticatedReady = false
            reconnectJob?.cancel()
            reconnectJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            val ws = activeSocket
            activeSocket = null
            ws?.close(1000, "client_idle")
        }
        setStreaming(false)
    }

    private fun openSocket() {
        val baseUrl: String
        synchronized(lock) {
            if (intentionalDisconnect) return
            baseUrl = activeBaseUrl
            if (baseUrl.isBlank() || subscribedSymbols.isEmpty()) return
            activeSocket?.cancel()
            activeSocket = null
            isAuthenticatedReady = false
        }

        val wsUrl = toWebSocketUrl(baseUrl) ?: run {
            setStreaming(false)
            return
        }

        scope.launch {
            val token = runCatching {
                if (authRetried) authSessionManager?.forceRefreshToken() else authSessionManager?.getValidAccessToken()
            }.getOrNull()
            if (token.isNullOrBlank()) {
                setStreaming(false)
                scheduleReconnect()
                return@launch
            }

            val req = Request.Builder().url(wsUrl).build()
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val authFrame = JSONObject()
                        .put("type", "auth")
                        .put("token", token)
                        .toString()
                    webSocket.send(authFrame)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleIncomingMessage(text)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    handleSocketClosed(webSocket, code)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    handleSocketClosed(webSocket, response?.code ?: 1006)
                }
            }

            synchronized(lock) {
                if (intentionalDisconnect) return@launch
                activeSocket = httpClient.newWebSocket(req, listener)
            }
        }
    }

    @Volatile
    private var lastWsLatencyLogMs: Long = 0L

    private fun handleIncomingMessage(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (json.optString("type")) {
            "ready" -> {
                val syms: Set<String>
                synchronized(lock) {
                    isAuthenticatedReady = true
                    reconnectAttempt = 0
                    authRetried = false
                    syms = subscribedSymbols
                }
                setStreaming(true)
                sendSubscribeFrame(syms)
                startHeartbeat()
            }
            "quotes" -> {
                val recvMs = System.currentTimeMillis()
                val serverTsMs = json.optLong("server_ts_ms", 0L)
                val arr = json.optJSONArray("quotes") ?: return
                val parsed = ArrayList<ExnessQuote>(arr.length())
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val inst = item.optString("instrument").trim()
                    val bid = item.optString("bid").trim()
                    val ask = item.optString("ask").trim()
                    if (inst.isNotEmpty() && bid.isNotEmpty() && ask.isNotEmpty()) {
                        parsed.add(
                            ExnessQuote(
                                instrument = inst,
                                bid = bid,
                                ask = ask,
                                spreadPoints = item.optString("spread_points", "0"),
                                timestampMs = item.optLong("timestamp_ms", recvMs)
                            )
                        )
                    }
                }
                if (parsed.isNotEmpty()) {
                    onQuotesReceived(parsed)
                    if (recvMs - lastWsLatencyLogMs >= 2_000L) {
                        lastWsLatencyLogMs = recvMs
                        val netMs = if (serverTsMs > 0L) (recvMs - serverTsMs) else -1L
                        runCatching {
                            android.util.Log.d(
                                "TickLatency",
                                "src=exness_ws count=${parsed.size} serverToClientMs=$netMs first=${parsed[0].instrument}:${parsed[0].bid}/${parsed[0].ask}"
                            )
                        }
                    }
                }
            }
            "pong" -> Unit
        }
    }

    private fun handleSocketClosed(webSocket: WebSocket, code: Int) {
        val shouldReconnect: Boolean
        synchronized(lock) {
            if (activeSocket !== webSocket && activeSocket != null) return
            activeSocket = null
            isAuthenticatedReady = false
            heartbeatJob?.cancel()
            heartbeatJob = null
            shouldReconnect = !intentionalDisconnect && subscribedSymbols.isNotEmpty()
        }
        setStreaming(false)
        if (!shouldReconnect) return
        if (code == 4401 || code == 401) {
            if (!authRetried) {
                authRetried = true
                scope.launch {
                    delay(400L)
                    openSocket()
                }
                return
            }
        }
        scheduleReconnect()
    }

    private fun sendSubscribeFrame(symbols: Set<String>) {
        val ws = activeSocket ?: return
        if (symbols.isEmpty()) return
        val arr = JSONArray()
        symbols.forEach { arr.put(it) }
        val payload = JSONObject()
            .put("type", "subscribe")
            .put("instruments", arr)
            .toString()
        ws.send(payload)
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isAuthenticatedReady && !intentionalDisconnect) {
                delay(HEARTBEAT_INTERVAL_MS)
                activeSocket?.send("""{"type":"ping"}""")
            }
        }
    }

    private fun scheduleReconnect() {
        synchronized(lock) {
            if (intentionalDisconnect || subscribedSymbols.isEmpty()) return
            reconnectJob?.cancel()
            val delayMs = computeBackoffMs(reconnectAttempt)
            reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(6)
            reconnectJob = scope.launch {
                delay(delayMs)
                openSocket()
            }
        }
    }

    private fun setStreaming(streaming: Boolean) {
        if (_isStreaming.value != streaming) {
            _isStreaming.value = streaming
            onConnectionStateChanged(streaming)
        }
    }

    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 20_000L

        internal fun computeBackoffMs(attempt: Int): Long {
            val exp = 1L shl attempt.coerceIn(0, 5)
            return min(1_000L * exp, 15_000L)
        }

        internal fun toWebSocketUrl(httpsBaseUrl: String): String? {
            val trimmed = httpsBaseUrl.trim().trimEnd('/')
            return when {
                trimmed.startsWith("https://", ignoreCase = true) ->
                    "wss://${trimmed.removePrefix("https://").removePrefix("HTTPS://")}/api/v1/exness/ws/quotes"
                trimmed.startsWith("http://", ignoreCase = true) ->
                    "ws://${trimmed.removePrefix("http://").removePrefix("HTTP://")}/api/v1/exness/ws/quotes"
                else -> null
            }
        }

        private fun defaultWsClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // Required for persistent WebSocket
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
