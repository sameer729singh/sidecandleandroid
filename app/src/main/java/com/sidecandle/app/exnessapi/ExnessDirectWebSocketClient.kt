package com.sidecandle.app.exnessapi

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
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min

/**
 * Direct signed WebSocket client for Exness Access Point streams:
 * - `/v1/server-events/accounts/{account_id}/ws/ticks`
 * - `/v1/server-events/accounts/{account_id}/ws/events`
 *
 * Signs every GET handshake fresh with Ed25519 via [ExnessEd25519Signer] and reconnects
 * with exponential backoff.
 */
class ExnessDirectWebSocketClient(
    private val credentialsProvider: () -> ExnessCredentials,
    private val httpClient: OkHttpClient = defaultWsClient(),
    private val onTick: (ExnessQuote) -> Unit,
    private val onSnapshot: (ExnessSnapshotBundle) -> Unit = {},
    private val onAccountState: (ExnessAccountState) -> Unit = {},
    private val onTransactionEvent: (JSONObject) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val msgCounter = AtomicInteger(1)

    @Volatile
    private var activeAccessPointUrl: String = ""

    @Volatile
    private var subscribedInstruments: Set<String> = emptySet()

    @Volatile
    private var intentionalStop: Boolean = true

    @Volatile
    private var ticksSocket: WebSocket? = null

    @Volatile
    private var eventsSocket: WebSocket? = null

    private var ticksReconnectJob: Job? = null
    private var eventsReconnectJob: Job? = null
    private var ticksAttempt = 0
    private var eventsAttempt = 0

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    fun start(accessPointUrl: String, instruments: Collection<String>) {
        val safeAp = runCatching { ExnessEd25519Signer.validateRemoteHttpsUrl(accessPointUrl) }.getOrNull() ?: return
        val cleanInsts = instruments.map { it.trim() }.filter { it.isNotEmpty() }.take(25).toSet()
        val apChanged = !safeAp.equals(activeAccessPointUrl, ignoreCase = true)
        activeAccessPointUrl = safeAp
        intentionalStop = false

        val instChanged = cleanInsts != subscribedInstruments
        subscribedInstruments = cleanInsts

        if (ticksSocket == null || apChanged) {
            ticksAttempt = 0
            connectTicks()
        } else if (instChanged && cleanInsts.isNotEmpty()) {
            sendTicksSubscribe(ticksSocket, cleanInsts)
        }

        if (eventsSocket == null || apChanged) {
            eventsAttempt = 0
            connectEvents()
        }
    }

    fun updateInstruments(instruments: Collection<String>) {
        val cleanInsts = instruments.map { it.trim() }.filter { it.isNotEmpty() }.take(25).toSet()
        if (cleanInsts == subscribedInstruments) return
        subscribedInstruments = cleanInsts
        if (!intentionalStop && activeAccessPointUrl.isNotBlank() && cleanInsts.isNotEmpty()) {
            val socket = ticksSocket
            if (socket != null) {
                sendTicksSubscribe(socket, cleanInsts)
            } else {
                connectTicks()
            }
        }
    }

    fun stop() {
        intentionalStop = true
        ticksReconnectJob?.cancel()
        eventsReconnectJob?.cancel()
        ticksSocket?.close(1000, "client stop")
        eventsSocket?.close(1000, "client stop")
        ticksSocket = null
        eventsSocket = null
        _isStreaming.value = false
    }

    private fun connectTicks() {
        val creds = credentialsProvider()
        if (!creds.isConfigured || activeAccessPointUrl.isBlank() || subscribedInstruments.isEmpty()) return
        val acctId = creds.accountId.trim()
        val path = "/v1/server-events/accounts/$acctId/ws/ticks"
        val wsUrl = activeAccessPointUrl.replaceFirst("https://", "wss://") + path
        val signed = runCatching {
            ExnessEd25519Signer.signRequest(
                apiKey = creds.apiKey,
                secretHex = creds.secretHex,
                method = "GET",
                pathAndQuery = path,
                bodyBytes = ByteArray(0),
                idempotencyKey = ""
            )
        }.getOrNull() ?: return

        ticksSocket?.cancel()
        val reqBuilder = Request.Builder().url(wsUrl)
        signed.headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        ticksSocket = httpClient.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                ticksAttempt = 0
                _isStreaming.value = true
                sendTicksSubscribe(webSocket, subscribedInstruments)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parseTickMessage(text)?.let(onTick)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === ticksSocket) {
                    ticksSocket = null
                    _isStreaming.value = false
                    scheduleTicksReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === ticksSocket) {
                    ticksSocket = null
                    _isStreaming.value = false
                    scheduleTicksReconnect()
                }
            }
        })
    }

    private fun connectEvents() {
        val creds = credentialsProvider()
        if (!creds.isConfigured || activeAccessPointUrl.isBlank()) return
        val acctId = creds.accountId.trim()
        val path = "/v1/server-events/accounts/$acctId/ws/events"
        val wsUrl = activeAccessPointUrl.replaceFirst("https://", "wss://") + path
        val signed = runCatching {
            ExnessEd25519Signer.signRequest(
                apiKey = creds.apiKey,
                secretHex = creds.secretHex,
                method = "GET",
                pathAndQuery = path,
                bodyBytes = ByteArray(0),
                idempotencyKey = ""
            )
        }.getOrNull() ?: return

        eventsSocket?.cancel()
        val reqBuilder = Request.Builder().url(wsUrl)
        signed.headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        eventsSocket = httpClient.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                eventsAttempt = 0
                sendEventSubscribe(webSocket, "transactions")
                sendEventSubscribe(webSocket, "account_state")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerEventMessage(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === eventsSocket) {
                    eventsSocket = null
                    scheduleEventsReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === eventsSocket) {
                    eventsSocket = null
                    scheduleEventsReconnect()
                }
            }
        })
    }

    private fun sendTicksSubscribe(webSocket: WebSocket?, instruments: Set<String>) {
        if (webSocket == null || instruments.isEmpty()) return
        val arr = JSONArray()
        instruments.forEach { arr.put(it) }
        val frame = JSONObject()
            .put("id", "ticks-${msgCounter.getAndIncrement()}")
            .put(
                "subscribe",
                JSONObject()
                    .put("event", "ticks")
                    .put("instruments", arr)
            )
        webSocket.send(frame.toString())
    }

    private fun sendEventSubscribe(webSocket: WebSocket?, eventName: String) {
        if (webSocket == null) return
        val frame = JSONObject()
            .put("id", "$eventName-${msgCounter.getAndIncrement()}")
            .put("subscribe", JSONObject().put("event", eventName))
        webSocket.send(frame.toString())
    }

    private fun handleServerEventMessage(text: String) {
        runCatching {
            val obj = JSONObject(text)
            when (obj.optString("event_type", "")) {
                "trading_state_snapshot" -> {
                    val snap = ExnessDirectClient.parseSnapshot(text)
                    onSnapshot(snap)
                }
                "account_state" -> {
                    val p = obj.optJSONObject("payload") ?: return
                    val bal = p.optString("balance", "0.00")
                    val eq = p.optString("equity", "0.00")
                    val used = p.optString("used_margin", "0.00")
                    val balBd = bal.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val eqBd = eq.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val usedBd = used.toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val free = eqBd.subtract(usedBd).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString()
                    val pnl = eqBd.subtract(balBd).setScale(2, RoundingMode.HALF_UP).toPlainString()
                    onAccountState(
                        ExnessAccountState(
                            balance = bal,
                            equity = eq,
                            usedMargin = used,
                            freeMargin = free,
                            unrealizedPnl = pnl
                        )
                    )
                }
                "transaction_event" -> {
                    onTransactionEvent(obj)
                }
            }
        }
    }

    private fun scheduleTicksReconnect() {
        if (intentionalStop) return
        ticksReconnectJob?.cancel()
        val delayMs = min(30_000L, 1_500L * (1L shl ticksAttempt.coerceAtMost(4)))
        ticksAttempt++
        ticksReconnectJob = scope.launch {
            delay(delayMs)
            if (!intentionalStop) connectTicks()
        }
    }

    private fun scheduleEventsReconnect() {
        if (intentionalStop) return
        eventsReconnectJob?.cancel()
        val delayMs = min(30_000L, 1_500L * (1L shl eventsAttempt.coerceAtMost(4)))
        eventsAttempt++
        eventsReconnectJob = scope.launch {
            delay(delayMs)
            if (!intentionalStop) connectEvents()
        }
    }

    companion object {
        fun defaultWsClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS) // Required for persistent WebSockets
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun parseTickMessage(text: String): ExnessQuote? = runCatching {
            val obj = JSONObject(text)
            val inst = obj.optString("instrument", "").trim()
            if (inst.isEmpty() || !obj.has("bid") || !obj.has("ask")) return null
            val bid = obj.optDouble("bid", 0.0)
            val ask = obj.optDouble("ask", 0.0)
            if (bid <= 0.0 || ask <= 0.0) return null
            val upper = inst.uppercase(Locale.US)
            val point = when {
                upper.contains("XAU") || upper.contains("JPY") -> BigDecimal("0.01")
                upper.contains("BTC") || upper.contains("ETH") -> BigDecimal("0.1")
                else -> BigDecimal("0.00001")
            }
            val spreadPts = BigDecimal.valueOf(ask - bid)
                .divide(point, 1, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO)
                .toPlainString()
            ExnessQuote(
                instrument = inst,
                bid = BigDecimal.valueOf(bid).stripTrailingZeros().toPlainString(),
                ask = BigDecimal.valueOf(ask).stripTrailingZeros().toPlainString(),
                spreadPoints = spreadPts,
                timestampMs = System.currentTimeMillis()
            )
        }.getOrNull()
    }
}
