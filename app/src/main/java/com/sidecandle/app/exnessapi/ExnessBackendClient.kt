package com.sidecandle.app.exnessapi

import com.sidecandle.app.auth.AuthApiClient
import com.sidecandle.app.auth.AuthSessionManager
import com.sidecandle.app.auth.BackendHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Strict HTTPS OkHttp client for Side Candle's Python FastAPI Exness Gateway.
 * Authenticates every call with the signed-in user's native FastAPI JWT access token
 * and automatically rotates/retries once if the access token expires.
 * Zero Exness credentials or signing code ever exist inside this client.
 */
class ExnessBackendClient(
    private val httpClient: OkHttpClient = defaultOkHttpClient(),
    private val authSessionManager: AuthSessionManager? = null,
    private val idTokenProvider: (suspend () -> String)? = null,
    private val forceRefreshProvider: (suspend (String?) -> String)? = null
) {
    private val healthClient = AuthApiClient(httpClient)

    suspend fun checkHealth(baseUrl: String): Result<BackendHealth> =
        healthClient.checkHealth(baseUrl)

    suspend fun connectAccount(baseUrl: String): Result<ExnessConnectionResult> =
        withContext(Dispatchers.IO) {
            executeAuthenticated(baseUrl, "POST", "/api/v1/exness/connect", JSONObject())
                .mapCatching { parseConnectionResult(JSONObject(it)) }
        }

    suspend fun getStatus(baseUrl: String): Result<ExnessConnectionResult> =
        withContext(Dispatchers.IO) {
            executeAuthenticated(baseUrl, "GET", "/api/v1/exness/status", null)
                .mapCatching { parseConnectionResult(JSONObject(it)) }
        }

    suspend fun getBalance(baseUrl: String): Result<Triple<ExnessAccountState, List<ExnessPosition>, List<ExnessOrder>>> =
        withContext(Dispatchers.IO) {
            executeAuthenticated(baseUrl, "GET", "/api/v1/exness/balance", null)
                .mapCatching { body ->
                    val j = JSONObject(body)
                    Triple(
                        parseAccountState(j),
                        parsePositions(j.optJSONArray("open_positions")),
                        parseOrders(j.optJSONArray("active_orders"))
                    )
                }
        }

    suspend fun placeOrder(
        baseUrl: String,
        side: String,
        instrument: String,
        volume: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String = "SideCandle",
        idempotencyKey: String
    ): Result<ExnessOrderResult> = withContext(Dispatchers.IO) {
        val route = if (side.equals("sell", ignoreCase = true)) {
            "/api/v1/exness/orders/sell"
        } else {
            "/api/v1/exness/orders/buy"
        }
        val payload = JSONObject()
            .put("instrument", instrument.trim())
            .put("volume", volume)
            .put("comment", comment.take(31))
            .put("idempotency_key", idempotencyKey)
        if (stopLossPrice != null && stopLossPrice > 0.0) payload.put("stop_loss_price", stopLossPrice)
        if (takeProfitPrice != null && takeProfitPrice > 0.0) payload.put("take_profit_price", takeProfitPrice)

        executeAuthenticated(baseUrl, "POST", route, payload)
            .mapCatching { parseOrderResult(JSONObject(it)) }
    }

    suspend fun closePosition(
        baseUrl: String,
        positionId: String,
        volume: Double? = null,
        idempotencyKey: String
    ): Result<ExnessOrderResult> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("idempotency_key", idempotencyKey)
        if (volume != null && volume > 0.0) payload.put("volume", volume)
        executeAuthenticated(baseUrl, "POST", "/api/v1/exness/positions/${positionId.trim()}/close", payload)
            .mapCatching { parseOrderResult(JSONObject(it)) }
    }

    suspend fun modifyPositionSlTp(
        baseUrl: String,
        positionId: String,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        idempotencyKey: String
    ): Result<ExnessOrderResult> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("idempotency_key", idempotencyKey)
        if (stopLossPrice != null) payload.put("stop_loss_price", stopLossPrice.coerceAtLeast(0.0))
        if (takeProfitPrice != null) payload.put("take_profit_price", takeProfitPrice.coerceAtLeast(0.0))
        executeAuthenticated(baseUrl, "PATCH", "/api/v1/exness/positions/${positionId.trim()}", payload)
            .mapCatching { parseOrderResult(JSONObject(it)) }
    }

    suspend fun getQuotes(baseUrl: String, instruments: List<String>): Result<List<ExnessQuote>> =
        withContext(Dispatchers.IO) {
            val cleaned = instruments.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(25)
            if (cleaned.isEmpty()) return@withContext Result.success(emptyList())
            val joined = cleaned.joinToString(",")
            executeAuthenticated(baseUrl, "GET", "/api/v1/exness/quotes?instruments=$joined", null)
                .mapCatching { body ->
                    val arr = JSONObject(body).optJSONArray("items") ?: JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val inst = o.optString("instrument").trim()
                            val bid = o.optString("bid").trim()
                            val ask = o.optString("ask").trim()
                            if (inst.isEmpty() || bid.isEmpty() || ask.isEmpty()) continue
                            add(
                                ExnessQuote(
                                    instrument = inst,
                                    bid = bid,
                                    ask = ask,
                                    spreadPoints = o.optString("spread_points", "0"),
                                    timestampMs = o.optLong("timestamp_ms", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                }
        }

    suspend fun getDeals(baseUrl: String, limit: Int = 50): Result<List<ExnessDealItem>> =
        withContext(Dispatchers.IO) {
            val clamped = limit.coerceIn(1, 200)
            executeAuthenticated(baseUrl, "GET", "/api/v1/exness/deals?limit=$clamped", null)
                .mapCatching { body ->
                    val arr = JSONObject(body).optJSONArray("items") ?: JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add(
                                ExnessDealItem(
                                    dealId = o.optString("deal_id"),
                                    instrument = o.optString("instrument"),
                                    side = o.optString("side"),
                                    volume = o.optString("volume"),
                                    price = o.optString("price"),
                                    profit = o.optString("profit", "0.00"),
                                    time = o.optString("time")
                                )
                            )
                        }
                    }
                }
        }

    suspend fun runDiagnostics(baseUrl: String): Result<ExnessDiagnostics> =
        withContext(Dispatchers.IO) {
            executeAuthenticated(baseUrl, "GET", "/api/v1/exness/diagnostics", null)
                .mapCatching { body ->
                    val j = JSONObject(body)
                    val checksArr = j.optJSONArray("checks") ?: JSONArray()
                    val checks = buildList {
                        for (i in 0 until checksArr.length()) {
                            val c = checksArr.optJSONObject(i) ?: continue
                            add(
                                ExnessDiagnosticCheck(
                                    name = c.optString("name"),
                                    ok = c.optBoolean("ok", false),
                                    detail = ExnessSecretScrubber.scrub(c.optString("detail"))
                                )
                            )
                        }
                    }
                    ExnessDiagnostics(
                        ok = j.optBoolean("ok", false),
                        configPresent = j.optBoolean("config_present", false),
                        accountIdValid = j.optBoolean("account_id_valid", false),
                        keyPairValid = j.optBoolean("key_pair_valid", false),
                        hostDiscoveryOk = j.optBoolean("host_discovery_ok", false),
                        exnessAuthOk = j.optBoolean("exness_auth_ok", false),
                        canTrade = j.optBoolean("can_trade", false),
                        gatewayHost = j.optString("gateway_host"),
                        accessPointHost = j.optString("access_point_host"),
                        accountStatus = j.optString("account_status"),
                        tradeMode = j.optString("trade_mode"),
                        executionMode = j.optString("execution_mode"),
                        latencyMs = j.optInt("latency_ms", 0),
                        lastErrorCode = j.optString("last_error_code"),
                        message = ExnessSecretScrubber.scrub(j.optString("message")),
                        checks = checks
                    )
                }
        }

    private fun executeAuthenticatedSync(
        baseUrl: String,
        method: String,
        pathAndQuery: String,
        jsonBody: JSONObject?,
        token: String
    ): String {
        val safeBase = validateBackendHttpsUrl(baseUrl)
        val reqBuilder = Request.Builder()
            .url("$safeBase$pathAndQuery")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")

        when (method.uppercase(Locale.US)) {
            "POST" -> {
                val bytes = (jsonBody?.toString() ?: "{}").toByteArray(StandardCharsets.UTF_8)
                reqBuilder.post(bytes.toRequestBody(JSON_MEDIA_TYPE))
            }
            "PATCH" -> {
                val bytes = (jsonBody?.toString() ?: "{}").toByteArray(StandardCharsets.UTF_8)
                reqBuilder.patch(bytes.toRequestBody(JSON_MEDIA_TYPE))
            }
            else -> reqBuilder.get()
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val parsed = runCatching { JSONObject(raw) }.getOrNull()
                val errCode = parsed?.optString("error_code").orEmpty()
                val detail = parsed?.optString("detail")
                    ?.ifBlank { parsed.optString("message") }
                    ?.ifBlank { "Backend returned HTTP ${response.code}" }
                    ?: "Backend returned HTTP ${response.code}"
                throw ExnessBackendException(
                    httpStatus = response.code,
                    errorCode = errCode,
                    message = ExnessSecretScrubber.scrub(detail)
                )
            }
            return raw
        }
    }

    private suspend fun executeAuthenticated(
        baseUrl: String,
        method: String,
        pathAndQuery: String,
        jsonBody: JSONObject?
    ): Result<String> = runCatching {
        val getToken: suspend () -> String = idTokenProvider
            ?: authSessionManager?.let { mgr -> { mgr.getValidAccessToken() } }
            ?: { throw ExnessBackendException(401, "AUTH_REQUIRED", "Sign in to your Side Candle account first.") }
        val refreshToken: (suspend (String?) -> String)? = forceRefreshProvider
            ?: authSessionManager?.let { mgr -> { prev -> mgr.forceRefreshToken(prev) } }

        val firstToken = getToken()
        try {
            executeAuthenticatedSync(baseUrl, method, pathAndQuery, jsonBody, firstToken)
        } catch (err: ExnessBackendException) {
            if (err.httpStatus == 401 && refreshToken != null) {
                val freshToken = refreshToken(firstToken)
                executeAuthenticatedSync(baseUrl, method, pathAndQuery, jsonBody, freshToken)
            } else {
                throw err
            }
        }
    }

    private fun parseConnectionResult(j: JSONObject): ExnessConnectionResult {
        val infoObj = j.optJSONObject("account_info")
        val info = infoObj?.let {
            ExnessAccountInfo(
                accountId = it.optString("account_id"),
                accountName = it.optString("account_name"),
                currency = it.optString("currency"),
                leverage = it.optString("leverage"),
                tradeMode = it.optString("trade_mode", "unknown"),
                accountStatus = it.optString("account_status", "unknown"),
                executionMode = it.optString("execution_mode", "unknown"),
                canTrade = it.optBoolean("can_trade", false)
            )
        }
        val balObj = j.optJSONObject("balance")
        val instArr = j.optJSONArray("available_instruments") ?: JSONArray()
        val instruments = buildList {
            for (i in 0 until instArr.length()) {
                val sym = instArr.optString(i).trim()
                if (sym.isNotEmpty()) add(sym)
            }
        }
        return ExnessConnectionResult(
            connected = j.optBoolean("connected", false),
            configured = j.optBoolean("configured", false),
            exnessAuthenticated = j.optBoolean("exness_authenticated", false),
            accountId = j.optString("account_id"),
            gatewayHost = j.optString("gateway_host"),
            accessPointHost = j.optString("access_point_host"),
            accountInfo = info,
            accountState = balObj?.let { parseAccountState(it) } ?: ExnessAccountState(),
            openPositions = parsePositions(balObj?.optJSONArray("open_positions")),
            activeOrders = parseOrders(balObj?.optJSONArray("active_orders")),
            availableInstruments = instruments,
            latencyMs = j.optInt("latency_ms", 0),
            lastVerifiedAtMs = j.optLong("last_verified_at_ms", 0L),
            errorCode = j.optString("error_code"),
            message = ExnessSecretScrubber.scrub(j.optString("message"))
        )
    }

    private fun parseOrderResult(j: JSONObject): ExnessOrderResult {
        val balObj = j.optJSONObject("balance")
        return ExnessOrderResult(
            ok = j.optBoolean("ok", false),
            status = j.optString("status", "failed"),
            operationId = j.optString("operation_id"),
            positionId = j.optString("position_id"),
            idempotencyKey = j.optString("idempotency_key"),
            instrument = j.optString("instrument"),
            side = j.optString("side"),
            volume = j.optString("volume"),
            errorCode = j.optString("error_code"),
            message = ExnessSecretScrubber.scrub(j.optString("message")),
            accountState = balObj?.let { parseAccountState(it) },
            openPositions = balObj?.let { parsePositions(it.optJSONArray("open_positions")) },
            activeOrders = balObj?.let { parseOrders(it.optJSONArray("active_orders")) }
        )
    }

    private fun parseAccountState(j: JSONObject): ExnessAccountState {
        val bal = j.optString("balance", "0.00")
        val eq = j.optString("equity", "0.00")
        val used = j.optString("used_margin", "0.00")
        val rawFree = j.optString("free_margin", "")
        val free = rawFree.ifBlank {
            val computed = ((eq.toDoubleOrNull() ?: 0.0) - (used.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
            String.format(Locale.US, "%.2f", computed)
        }
        return ExnessAccountState(
            balance = bal,
            equity = eq,
            usedMargin = used,
            freeMargin = free,
            unrealizedPnl = j.optString("unrealized_pnl", "0.00")
        )
    }

    private fun parsePositions(arr: JSONArray?): List<ExnessPosition> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ExnessPosition(
                        positionId = o.optString("position_id"),
                        instrument = o.optString("instrument"),
                        direction = o.optString("direction"),
                        volume = o.optString("volume"),
                        openPrice = o.optString("open_price"),
                        currentPrice = o.optString("current_price"),
                        stopLossPrice = o.optString("stop_loss_price"),
                        takeProfitPrice = o.optString("take_profit_price"),
                        profit = o.optString("profit", "0.00"),
                        state = o.optString("state", "open"),
                        createTime = o.optString("create_time"),
                        comment = o.optString("comment")
                    )
                )
            }
        }
    }

    private fun parseOrders(arr: JSONArray?): List<ExnessOrder> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ExnessOrder(
                        orderId = o.optString("order_id"),
                        instrument = o.optString("instrument"),
                        orderType = o.optString("order_type"),
                        side = o.optString("side"),
                        volume = o.optString("volume"),
                        price = o.optString("price"),
                        state = o.optString("state")
                    )
                )
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** Returns a user-friendly error message for inline validation, or null when blank/valid. */
        fun validateBackendUrlInputOrNull(rawUrl: String): String? {
            if (rawUrl.isBlank()) return null
            return runCatching { validateBackendHttpsUrl(rawUrl) }
                .exceptionOrNull()
                ?.message
        }

        /** Validates the backend URL is strictly HTTPS and not a secret, localhost, or private IP. */
        fun validateBackendHttpsUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) {
                throw IllegalArgumentException("Enter your deployed Supabase Edge Function URL first.")
            }
            if (ExnessSecretScrubber.looksLikeExnessCredential(trimmed)) {
                throw IllegalArgumentException(
                    "That looks like an Exness API key or secret, not a server URL. " +
                        "Keep keys strictly in Supabase Edge Function Secrets and paste its https://... URL here."
                )
            }
            if (trimmed.contains("YOUR_CLOUD_RUN_BACKEND", ignoreCase = true) ||
                trimmed.contains("YOUR_SUPABASE_PROJECT", ignoreCase = true) ||
                trimmed.contains("your-project-ref.supabase.co", ignoreCase = true)
            ) {
                throw IllegalArgumentException("Replace the placeholder URL with your real Supabase HTTPS URL.")
            }
            if (!trimmed.contains("://") && trimmed.contains('.') && !trimmed.contains(' ')) {
                throw IllegalArgumentException("Include https:// at the start (example: https://<project-ref>.supabase.co/functions/v1/api).")
            }
            val parsed = trimmed.toHttpUrlOrNull()
                ?: throw IllegalArgumentException(
                    "Invalid backend URL. Paste your deployed Supabase URL starting with https:// (not an Exness API key)."
                )
            if (!parsed.isHttps) {
                throw IllegalArgumentException("Backend URL must use HTTPS (https://...).")
            }
            val host = parsed.host.lowercase(Locale.US)
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".localhost")) {
                throw IllegalArgumentException("Use a deployed HTTPS backend URL (localhost is blocked).")
            }
            if (isPrivateOrLoopbackIp(host)) {
                throw IllegalArgumentException("Private or loopback IPs are blocked. Use your public Supabase HTTPS URL.")
            }
            val portPart = if (parsed.port != 443) ":${parsed.port}" else ""
            val cleanPath = parsed.encodedPath.removeSuffix("/health").trimEnd('/')
            val preservedPath = if (cleanPath.startsWith("/functions/v1/", ignoreCase = true)) cleanPath else ""
            return "https://${parsed.host}$portPart$preservedPath"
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
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
