package com.sidecandle.app.exnessapi

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Embedded Ktor CIO HTTP + WebSocket server hosted directly inside the Side Candle Android app.
 *
 * Binds strictly to loopback (`127.0.0.1`) so external LAN devices cannot reach it, and
 * guards all `/api/v1/exness/` endpoints with a per-install token stored in Android Keystore
 * (`X-SideCandle-Local-Token` or `Authorization: Bearer <token>`).
 */
class EmbeddedExnessServer(
    private val host: String = DEFAULT_HOST,
    private val port: Int = DEFAULT_PORT,
    private val authTokenProvider: () -> String,
    private val directClient: ExnessDirectClient,
    private val uiStateProvider: () -> ExnessApiUiState,
    private val liveQuotesFlow: StateFlow<Map<String, ExnessQuote>>,
    private val onStateRefresh: suspend (ExnessConnectionResult) -> Unit = {},
    private val onOrderExecuted: suspend (ExnessOrderResult) -> Unit = {},
    private val onEventLog: (String, String, String) -> Unit = { _, _, _ -> }
) {
    private val lock = Any()
    private var engine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    @Volatile
    private var startedAtMs: Long = 0L

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    val baseUrl: String
        get() = "http://$host:$port"

    fun start(): Result<String> = synchronized(lock) {
        if (engine != null && _isRunning.value) {
            return Result.success(baseUrl)
        }
        return runCatching {
            val created = embeddedServer(CIO, port = port, host = host) {
                install(WebSockets)
                routing {
                    get("/health") {
                        val st = uiStateProvider()
                        val uptime = if (startedAtMs > 0L) System.currentTimeMillis() - startedAtMs else 0L
                        val body = JSONObject()
                            .put("ok", true)
                            .put("service", "sidecandle-embedded-exness")
                            .put("broker", "Exness")
                            .put("server_state", if (_isRunning.value) "RUNNING" else "STOPPED")
                            .put("broker_connected", st.isConnected && st.exnessAuthenticated)
                            .put("account_id", st.accountId)
                            .put("gateway_host", st.gatewayHost)
                            .put("access_point_host", st.accessPointHost)
                            .put("open_positions_count", ExnessOrderMapper.filterActiveOpenPositions(st.openPositions).size)
                            .put("pending_orders_count", ExnessOrderMapper.filterActivePendingOrders(st.activeOrders).size)
                            .put("last_order_sync_ms", st.lastOrderSyncMs)
                            .put("last_order_sync_error", st.lastOrderSyncError.orEmpty())
                            .put("uptime_ms", uptime)
                            .toString()
                        call.respondJson(HttpStatusCode.OK, body)
                    }

                    get("/api/v1/exness/status") {
                        if (!requireLocalAuth(call)) return@get
                        val st = uiStateProvider()
                        call.respondJson(HttpStatusCode.OK, serializeStatus(st).toString())
                    }

                    post("/api/v1/exness/connect") {
                        if (!requireLocalAuth(call)) return@post
                        val result = directClient.connect(forceRediscover = true)
                        onStateRefresh(result)
                        val status = if (result.connected) HttpStatusCode.OK else HttpStatusCode.BadGateway
                        call.respondJson(status, serializeConnectionResult(result).toString())
                    }

                    get("/api/v1/exness/diagnostics") {
                        if (!requireLocalAuth(call)) return@get
                        val diag = directClient.runDiagnostics()
                        val checksArr = JSONArray()
                        diag.checks.forEach { c ->
                            checksArr.put(
                                JSONObject()
                                    .put("name", c.name)
                                    .put("ok", c.ok)
                                    .put("detail", ExnessSecretScrubber.scrub(c.detail))
                            )
                        }
                        val body = JSONObject()
                            .put("ok", diag.ok)
                            .put("config_present", diag.configPresent)
                            .put("account_id_valid", diag.accountIdValid)
                            .put("key_pair_valid", diag.keyPairValid)
                            .put("host_discovery_ok", diag.hostDiscoveryOk)
                            .put("exness_auth_ok", diag.exnessAuthOk)
                            .put("can_trade", diag.canTrade)
                            .put("gateway_host", diag.gatewayHost)
                            .put("access_point_host", diag.accessPointHost)
                            .put("account_status", diag.accountStatus)
                            .put("trade_mode", diag.tradeMode)
                            .put("execution_mode", diag.executionMode)
                            .put("latency_ms", diag.latencyMs)
                            .put("error_code", diag.lastErrorCode)
                            .put("message", ExnessSecretScrubber.scrub(diag.message))
                            .put("checks", checksArr)
                        call.respondJson(HttpStatusCode.OK, body.toString())
                    }

                    get("/api/v1/exness/balance") {
                        if (!requireLocalAuth(call)) return@get
                        runCatching { directClient.getBalanceSnapshot() }
                            .onSuccess { snap ->
                                call.respondJson(HttpStatusCode.OK, serializeSnapshot(snap).toString())
                            }
                            .onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/instruments") {
                        if (!requireLocalAuth(call)) return@get
                        runCatching { directClient.getInstruments() }
                            .onSuccess { list ->
                                val arr = JSONArray()
                                list.forEach { arr.put(it) }
                                call.respondJson(HttpStatusCode.OK, JSONObject().put("instruments", arr).toString())
                            }
                            .onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/instruments/{instrument}/conditions") {
                        if (!requireLocalAuth(call)) return@get
                        val inst = call.parameters["instrument"].orEmpty()
                        runCatching { directClient.getInstrumentConditions(inst) }
                            .onSuccess { raw -> call.respondJson(HttpStatusCode.OK, raw) }
                            .onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/limits") {
                        if (!requireLocalAuth(call)) return@get
                        runCatching { directClient.getLimitsRaw() }
                            .onSuccess { raw -> call.respondJson(HttpStatusCode.OK, raw) }
                            .onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/candles") {
                        if (!requireLocalAuth(call)) return@get
                        val instrument = call.request.queryParameters["instrument"].orEmpty()
                        val timeframe = call.request.queryParameters["timeframe"].orEmpty().ifBlank { "M15" }
                        val priceType = call.request.queryParameters["price_type"].orEmpty().ifBlank { "bid" }
                        val count = call.request.queryParameters["count"]?.toIntOrNull() ?: 200
                        val toIso = call.request.queryParameters["to"]
                        val fromIso = call.request.queryParameters["from"]
                            ?: Instant.now().minus(7, ChronoUnit.DAYS).toString()
                        if (instrument.isBlank()) {
                            call.respondJson(HttpStatusCode.BadRequest, errorJson("instrument query param required"))
                            return@get
                        }
                        runCatching {
                            directClient.getCandles(instrument, timeframe, fromIso, toIso, if (toIso.isNullOrBlank()) count else null, priceType)
                        }.onSuccess { bars ->
                            val arr = JSONArray()
                            bars.forEach { b ->
                                arr.put(
                                    JSONObject()
                                        .put("time", b.time)
                                        .put("open", b.open)
                                        .put("high", b.high)
                                        .put("low", b.low)
                                        .put("close", b.close)
                                        .put("volume", b.volume)
                                )
                            }
                            call.respondJson(HttpStatusCode.OK, JSONObject().put("candles", arr).toString())
                        }.onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/quotes") {
                        if (!requireLocalAuth(call)) return@get
                        val requested = call.request.queryParameters["instruments"]
                            ?.split(",")
                            ?.map { it.trim().uppercase() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty()
                        val quotes = liveQuotesFlow.value
                        val arr = JSONArray()
                        val entries = if (requested.isEmpty()) quotes.values else requested.mapNotNull { sym ->
                            quotes.entries.firstOrNull { (k, _) ->
                                k.equals(sym, ignoreCase = true) ||
                                    ExnessApiCoordinator.normalizeBaseSymbol(k) == ExnessApiCoordinator.normalizeBaseSymbol(sym)
                            }?.value
                        }
                        entries.forEach { arr.put(serializeQuote(it)) }
                        call.respondJson(HttpStatusCode.OK, JSONObject().put("quotes", arr).toString())
                    }

                    get("/api/v1/exness/deals") {
                        if (!requireLocalAuth(call)) return@get
                        val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 100
                        runCatching { directClient.getDealsHistory(limit) }
                            .onSuccess { deals ->
                                val arr = JSONArray()
                                deals.forEach { d ->
                                    arr.put(
                                        JSONObject()
                                            .put("deal_id", d.dealId)
                                            .put("instrument", d.instrument)
                                            .put("side", d.side)
                                            .put("volume", d.volume)
                                            .put("price", d.price)
                                            .put("profit", d.profit)
                                            .put("time", d.time)
                                    )
                                }
                                call.respondJson(HttpStatusCode.OK, JSONObject().put("items", arr).toString())
                            }
                            .onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/orders/history") {
                        if (!requireLocalAuth(call)) return@get
                        val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 100
                        runCatching { directClient.getOrdersHistoryRaw(limit) }
                            .onSuccess { raw -> call.respondJson(HttpStatusCode.OK, raw) }
                            .onFailure { err -> call.respondError(err) }
                    }

                    post("/api/v1/exness/orders/buy") {
                        if (!requireLocalAuth(call)) return@post
                        handleOrderRoute(call, "buy")
                    }

                    post("/api/v1/exness/orders/sell") {
                        if (!requireLocalAuth(call)) return@post
                        handleOrderRoute(call, "sell")
                    }

                    post("/api/v1/exness/positions/{positionId}/close") {
                        if (!requireLocalAuth(call)) return@post
                        val posId = call.parameters["positionId"].orEmpty()
                        val body = runCatching { JSONObject(call.receiveText()) }.getOrDefault(JSONObject())
                        val vol = body.optDouble("volume", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                        val idem = body.optString("idempotency_key", "").takeIf { it.isNotBlank() }
                        runCatching {
                            directClient.closePosition(positionId = posId, volume = vol, idempotencyKey = idem)
                        }.onSuccess { result ->
                            onOrderExecuted(result)
                            val code = if (result.ok) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity
                            call.respondJson(code, serializeOrderResult(result).toString())
                        }.onFailure { err -> call.respondError(err) }
                    }

                    patch("/api/v1/exness/positions/{positionId}/sltp") {
                        if (!requireLocalAuth(call)) return@patch
                        val posId = call.parameters["positionId"].orEmpty()
                        val body = runCatching { JSONObject(call.receiveText()) }.getOrDefault(JSONObject())
                        val sl = if (body.has("stop_loss_price") && !body.isNull("stop_loss_price")) {
                            body.optDouble("stop_loss_price", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                        } else {
                            null
                        }
                        val tp = if (body.has("take_profit_price") && !body.isNull("take_profit_price")) {
                            body.optDouble("take_profit_price", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                        } else {
                            null
                        }
                        val existingOid = body.optString("sltp_order_id", "").takeIf { it.isNotBlank() }
                        val idem = body.optString("idempotency_key", "").takeIf { it.isNotBlank() }
                        runCatching {
                            directClient.setOrModifyPositionSlTp(
                                positionId = posId,
                                stopLossPrice = sl,
                                takeProfitPrice = tp,
                                existingSltpOrderId = existingOid,
                                idempotencyKey = idem
                            )
                        }.onSuccess { result ->
                            onOrderExecuted(result)
                            val code = if (result.ok) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity
                            call.respondJson(code, serializeOrderResult(result).toString())
                        }.onFailure { err -> call.respondError(err) }
                    }

                    patch("/api/v1/exness/orders/{orderId}") {
                        if (!requireLocalAuth(call)) return@patch
                        val orderId = call.parameters["orderId"].orEmpty()
                        val body = runCatching { JSONObject(call.receiveText()) }.getOrDefault(JSONObject())
                        val price = body.optDouble("price", 0.0).takeIf { !it.isNaN() && it > 0.0 }
                        val sl = if (body.has("stop_loss_price")) body.optDouble("stop_loss_price", 0.0) else null
                        val tp = if (body.has("take_profit_price")) body.optDouble("take_profit_price", 0.0) else null
                        val comment = body.optString("comment", "").takeIf { it.isNotBlank() }
                        val idem = body.optString("idempotency_key", "").takeIf { it.isNotBlank() }
                        runCatching {
                            directClient.modifyOrder(orderId, price, sl, tp, comment, idem)
                        }.onSuccess { result ->
                            onOrderExecuted(result)
                            call.respondJson(HttpStatusCode.OK, serializeOrderResult(result).toString())
                        }.onFailure { err -> call.respondError(err) }
                    }

                    delete("/api/v1/exness/orders/{orderId}") {
                        if (!requireLocalAuth(call)) return@delete
                        val orderId = call.parameters["orderId"].orEmpty()
                        val idem = call.request.queryParameters["idempotency_key"]?.takeIf { it.isNotBlank() }
                        runCatching { directClient.cancelOrder(orderId, idem) }
                            .onSuccess { result ->
                                onOrderExecuted(result)
                                call.respondJson(HttpStatusCode.OK, serializeOrderResult(result).toString())
                            }
                            .onFailure { err -> call.respondError(err) }
                    }

                    get("/api/v1/exness/operations/{operationId}") {
                        if (!requireLocalAuth(call)) return@get
                        val opId = call.parameters["operationId"].orEmpty()
                        runCatching { directClient.getOperationStatusRaw(opId) }
                            .onSuccess { raw -> call.respondJson(HttpStatusCode.OK, raw) }
                            .onFailure { err -> call.respondError(err) }
                    }

                    webSocket("/api/v1/exness/ws/quotes") {
                        var authenticated = isTokenValid(
                            call.request.headers["X-SideCandle-Local-Token"]
                                ?: call.request.headers["Authorization"]?.removePrefix("Bearer ")?.trim()
                        )
                        if (!authenticated) {
                            val first = incoming.receiveCatching().getOrNull() as? Frame.Text
                            val token = first?.readText()?.let { raw ->
                                runCatching { JSONObject(raw) }.getOrNull()?.takeIf { it.optString("type") == "auth" }
                                    ?.optString("token")
                            }
                            authenticated = isTokenValid(token)
                        }
                        if (!authenticated) {
                            send(Frame.Text(errorJson("Unauthorized local WebSocket client.")))
                            return@webSocket
                        }
                        send(Frame.Text(JSONObject().put("type", "ready").toString()))
                        liveQuotesFlow.collectLatest { quoteMap ->
                            val arr = JSONArray()
                            quoteMap.values.forEach { arr.put(serializeQuote(it)) }
                            send(Frame.Text(JSONObject().put("type", "quotes").put("quotes", arr).toString()))
                        }
                    }
                }
            }
            created.start(wait = false)
            engine = created
            startedAtMs = System.currentTimeMillis()
            _isRunning.value = true
            onEventLog("SERVER", "STARTED", "Embedded Exness API server listening on $baseUrl")
            baseUrl
        }.onFailure { err ->
            _isRunning.value = false
            onEventLog("SERVER", "ERROR", "Failed to start embedded server: ${ExnessSecretScrubber.scrub(err.message.orEmpty())}")
        }
    }

    fun stop() = synchronized(lock) {
        engine?.stop(gracePeriodMillis = 250, timeoutMillis = 1_000)
        engine = null
        startedAtMs = 0L
        _isRunning.value = false
        onEventLog("SERVER", "STOPPED", "Embedded Exness API server stopped.")
    }

    private suspend fun handleOrderRoute(call: ApplicationCall, side: String) {
        val body = runCatching { JSONObject(call.receiveText()) }.getOrElse {
            call.respondJson(HttpStatusCode.BadRequest, errorJson("Invalid JSON request body."))
            return
        }
        val instrument = body.optString("instrument", "").trim()
        val volume = body.optDouble("volume", 0.0)
        if (instrument.isEmpty() || volume.isNaN() || volume <= 0.0) {
            call.respondJson(HttpStatusCode.BadRequest, errorJson("instrument and positive volume are required."))
            return
        }
        val sl = body.optDouble("stop_loss_price", 0.0).takeIf { !it.isNaN() && it > 0.0 }
        val tp = body.optDouble("take_profit_price", 0.0).takeIf { !it.isNaN() && it > 0.0 }
        val comment = body.optString("comment", "SideCandle")
        val idem = body.optString("idempotency_key", "").takeIf { it.isNotBlank() }

        runCatching {
            directClient.placeMarketOrder(side, instrument, volume, sl, tp, comment, idem)
        }.onSuccess { result ->
            onOrderExecuted(result)
            val code = if (result.ok) HttpStatusCode.OK else HttpStatusCode.UnprocessableEntity
            call.respondJson(code, serializeOrderResult(result).toString())
        }.onFailure { err -> call.respondError(err) }
    }

    private fun isTokenValid(candidate: String?): Boolean {
        val expected = authTokenProvider().trim()
        val actual = candidate?.trim().orEmpty()
        if (expected.isEmpty() || actual.isEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
    }

    private suspend fun requireLocalAuth(call: ApplicationCall): Boolean {
        val headerToken = call.request.headers["X-SideCandle-Local-Token"]
            ?: call.request.headers["Authorization"]?.removePrefix("Bearer ")?.trim()
        if (isTokenValid(headerToken)) return true
        call.respondJson(HttpStatusCode.Unauthorized, errorJson("Missing or invalid local server token."))
        return false
    }

    private suspend fun ApplicationCall.respondJson(status: HttpStatusCode, json: String) {
        respondText(text = json, contentType = ContentType.Application.Json, status = status)
    }

    private suspend fun ApplicationCall.respondError(err: Throwable) {
        val status = when (err) {
            is ExnessUpstreamException -> HttpStatusCode.fromValue(err.httpStatus.coerceIn(400, 599))
            is IllegalArgumentException -> HttpStatusCode.BadRequest
            else -> HttpStatusCode.InternalServerError
        }
        val code = (err as? ExnessUpstreamException)?.errorCode.orEmpty()
        val msg = ExnessSecretScrubber.scrub(err.message ?: err::class.java.simpleName)
        respondJson(status, errorJson(msg, code))
    }

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 8765

        private fun errorJson(message: String, code: String = ""): String = JSONObject()
            .put("ok", false)
            .put("error_code", code)
            .put("message", ExnessSecretScrubber.scrub(message))
            .toString()

        private fun serializeQuote(q: ExnessQuote): JSONObject = JSONObject()
            .put("instrument", q.instrument)
            .put("bid", q.bid)
            .put("ask", q.ask)
            .put("spread_points", q.spreadPoints)
            .put("timestamp_ms", q.timestampMs)

        private fun serializeAccountState(s: ExnessAccountState): JSONObject = JSONObject()
            .put("balance", s.balance)
            .put("equity", s.equity)
            .put("used_margin", s.usedMargin)
            .put("free_margin", s.freeMargin)
            .put("unrealized_pnl", s.unrealizedPnl)

        private fun serializePositions(list: List<ExnessPosition>): JSONArray = JSONArray().apply {
            list.forEach { p ->
                put(
                    JSONObject()
                        .put("position_id", p.positionId)
                        .put("instrument", p.instrument)
                        .put("direction", p.direction)
                        .put("volume", p.volume)
                        .put("open_price", p.openPrice)
                        .put("current_price", p.currentPrice)
                        .put("stop_loss_price", p.stopLossPrice)
                        .put("take_profit_price", p.takeProfitPrice)
                        .put("profit", p.profit)
                        .put("swap", p.swap)
                        .put("commission", p.commission)
                        .put("state", p.state)
                        .put("create_time", p.createTime)
                        .put("comment", p.comment)
                )
            }
        }

        private fun serializeOrders(list: List<ExnessOrder>): JSONArray = JSONArray().apply {
            list.forEach { o ->
                put(
                    JSONObject()
                        .put("order_id", o.orderId)
                        .put("position_id", o.positionId)
                        .put("instrument", o.instrument)
                        .put("order_type", o.orderType)
                        .put("side", o.side)
                        .put("volume", o.volume)
                        .put("price", o.price)
                        .put("stop_loss_price", o.stopLossPrice)
                        .put("take_profit_price", o.takeProfitPrice)
                        .put("state", o.state)
                        .put("create_time", o.createTime)
                        .put("update_time", o.updateTime)
                        .put("reason", o.reason)
                        .put("comment", o.comment)
                )
            }
        }

        private fun serializeSnapshot(snap: ExnessSnapshotBundle): JSONObject = JSONObject()
            .put("connected", true)
            .put("balance", snap.accountState.balance)
            .put("equity", snap.accountState.equity)
            .put("used_margin", snap.accountState.usedMargin)
            .put("free_margin", snap.accountState.freeMargin)
            .put("unrealized_pnl", snap.accountState.unrealizedPnl)
            .put("open_positions", serializePositions(snap.openPositions))
            .put("active_orders", serializeOrders(snap.activeOrders))
            .put("synced_at_ms", snap.syncedAtMs)

        private fun serializeStatus(st: ExnessApiUiState): JSONObject = JSONObject()
            .put("connected", st.isConnected)
            .put("configured", st.credentialsConfigured)
            .put("exness_authenticated", st.exnessAuthenticated)
            .put("account_id", st.accountId)
            .put("gateway_host", st.gatewayHost)
            .put("access_point_host", st.accessPointHost)
            .put("masked_api_key", st.maskedApiKey)
            .put("balance", serializeAccountState(st.accountState))
            .put("open_positions", serializePositions(st.openPositions))
            .put("active_orders", serializeOrders(st.activeOrders))
            .put("pending_orders_count", ExnessOrderMapper.filterActivePendingOrders(st.activeOrders).size)
            .put("last_order_sync_ms", st.lastOrderSyncMs)
            .put("last_order_sync_error", st.lastOrderSyncError.orEmpty())
            .put("latency_ms", st.latencyMs)
            .put("server_url", st.embeddedServerUrl)
            .put("server_running", st.embeddedServerRunning)

        private fun serializeConnectionResult(r: ExnessConnectionResult): JSONObject = JSONObject()
            .put("connected", r.connected)
            .put("configured", r.configured)
            .put("exness_authenticated", r.exnessAuthenticated)
            .put("account_id", r.accountId)
            .put("gateway_host", r.gatewayHost)
            .put("access_point_host", r.accessPointHost)
            .put("account_state", serializeAccountState(r.accountState))
            .put("open_positions", serializePositions(r.openPositions))
            .put("active_orders", serializeOrders(r.activeOrders))
            .put("latency_ms", r.latencyMs)
            .put("error_code", r.errorCode)
            .put("message", ExnessSecretScrubber.scrub(r.message))

        private fun serializeOrderResult(r: ExnessOrderResult): JSONObject = JSONObject()
            .put("ok", r.ok)
            .put("status", r.status)
            .put("operation_id", r.operationId)
            .put("position_id", r.positionId)
            .put("idempotency_key", r.idempotencyKey)
            .put("instrument", r.instrument)
            .put("side", r.side)
            .put("volume", r.volume)
            .put("error_code", r.errorCode)
            .put("message", ExnessSecretScrubber.scrub(r.message))
    }
}
