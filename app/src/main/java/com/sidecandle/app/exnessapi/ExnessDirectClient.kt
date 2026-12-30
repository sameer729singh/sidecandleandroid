package com.sidecandle.app.exnessapi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ExnessCandleBar(
    val time: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double
)

data class ExnessSnapshotBundle(
    val accountState: ExnessAccountState,
    val openPositions: List<ExnessPosition>,
    val activeOrders: List<ExnessOrder>,
    val syncedAtMs: Long
)

data class ExnessUpstreamException(
    val httpStatus: Int,
    val errorCode: String = "",
    val retryAfterSeconds: Int = 0,
    override val message: String
) : Exception(message)

/**
 * Direct OkHttp client for Exness Host Discovery & Trader API v1.
 *
 * Uses Ed25519 request signing on-device via [ExnessEd25519Signer] and fails over cleanly
 * between Main (`https://api.exness.com`) and Alternative (`https://api.exness-api.com`)
 * DNS hostnames during Access Point discovery.
 */
class ExnessDirectClient(
    private val credentialsProvider: () -> ExnessCredentials,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val accessPointTtlMs: Long = DEFAULT_AP_TTL_MS,
    private val operationPollAttempts: Int = 10,
    private val operationPollDelayMs: Long = 350L
) {
    private val lock = Mutex()

    @Volatile
    private var cachedAccessPointUrl: String = ""

    @Volatile
    private var cachedGatewayHost: String = ""

    @Volatile
    private var cachedApForAccountId: String = ""

    @Volatile
    private var cachedApForHost: String = ""

    @Volatile
    private var cachedApAtMs: Long = 0L

    @Volatile
    private var cachedInstruments: List<String> = emptyList()

    @Volatile
    private var lastAccountInfo: ExnessAccountInfo? = null

    @Volatile
    private var lastSnapshot: ExnessSnapshotBundle? = null

    @Volatile
    private var lastLimitsJson: String = ""

    @Volatile
    private var lastLatencyMs: Int = 0

    @Volatile
    private var lastVerifiedAtMs: Long = 0L

    @Volatile
    private var verifiedConnected: Boolean = false

    private val idempotencyResults = LinkedHashMap<String, ExnessOrderResult>()

    fun clearCache() {
        cachedAccessPointUrl = ""
        cachedGatewayHost = ""
        cachedApForAccountId = ""
        cachedApForHost = ""
        cachedApAtMs = 0L
        cachedInstruments = emptyList()
        lastAccountInfo = null
        lastSnapshot = null
        lastLimitsJson = ""
        verifiedConnected = false
    }

    fun currentAccessPointUrl(): String = cachedAccessPointUrl
    fun currentGatewayHost(): String = cachedGatewayHost
    fun currentAccessPointHost(): String = extractHost(cachedAccessPointUrl)
    fun currentInstruments(): List<String> = cachedInstruments
    fun currentLimitsJson(): String = lastLimitsJson
    fun isVerifiedConnected(): Boolean = verifiedConnected

    private fun isCacheValid(creds: ExnessCredentials): Boolean {
        if (cachedAccessPointUrl.isBlank()) return false
        if (cachedApForAccountId != creds.accountId.trim()) return false
        if (cachedApForHost != creds.primaryGatewayHost.trim()) return false
        val age = System.currentTimeMillis() - cachedApAtMs
        return age in 0 until accessPointTtlMs
    }

    private fun validateConfig(creds: ExnessCredentials): Triple<Boolean, Boolean, String> {
        if (!creds.isConfigured) {
            return Triple(
                false,
                false,
                "Exness API Key, Secret Key, and Account ID are required."
            )
        }
        val acctValid = ExnessEd25519Signer.isValidAccountId(creds.accountId)
        if (!acctValid) {
            return Triple(false, false, "Account ID must be 1–20 decimal digits.")
        }
        val keyCheck = ExnessEd25519Signer.validateSecretKeyHex128(creds.secretHex)
        if (!keyCheck.valid) {
            return Triple(true, false, keyCheck.message)
        }
        return Triple(true, true, "Configuration and Ed25519 key pair validated.")
    }

    suspend fun discoverAccessPoint(force: Boolean = false): Pair<String, String> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (acctOk, keyOk, msg) = validateConfig(creds)
        if (!acctOk || !keyOk) {
            throw ExnessUpstreamException(400, "NOT_CONFIGURED", message = msg)
        }
        if (!force && isCacheValid(creds)) {
            return@withContext cachedAccessPointUrl to cachedGatewayHost
        }

        val candidates = buildList {
            for (raw in listOf(creds.primaryGatewayHost, creds.fallbackGatewayHost)) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                val normalized = ExnessEd25519Signer.validateRemoteHttpsUrl(trimmed)
                if (normalized !in this) add(normalized)
            }
        }
        if (candidates.isEmpty()) {
            throw ExnessUpstreamException(400, "INVALID_HOST", message = "No valid Exness DNS hostnames configured.")
        }

        val acctId = creds.accountId.trim()
        val pathAndQuery = "/v1/trading/access-point?account_id=$acctId"
        var lastError: Exception? = null

        for (baseUrl in candidates) {
            val hostName = extractHost(baseUrl)
            try {
                val body = signedRequest(creds, baseUrl, "GET", pathAndQuery)
                val obj = JSONObject(body)
                val rawAp = obj.optString("access_point", "").trim()
                if (rawAp.isEmpty()) {
                    throw ExnessUpstreamException(
                        502,
                        "INVALID_DISCOVERY_RESPONSE",
                        message = "Host discovery response from $hostName omitted access_point."
                    )
                }
                val safeAp = ExnessEd25519Signer.validateRemoteHttpsUrl(rawAp)
                cachedAccessPointUrl = safeAp
                cachedGatewayHost = hostName
                cachedApForAccountId = acctId
                cachedApForHost = creds.primaryGatewayHost.trim()
                cachedApAtMs = System.currentTimeMillis()
                return@withContext safeAp to hostName
            } catch (e: ExnessUpstreamException) {
                lastError = e
                // Fail over only on rate-limit / upstream server errors; stop on auth/param rejections.
                if (e.httpStatus !in setOf(429, 500, 502, 503, 504)) throw e
            } catch (e: Exception) {
                lastError = e
            }
        }

        throw lastError ?: ExnessUpstreamException(502, "HOST_DISCOVERY_FAILED", message = "Host discovery failed.")
    }

    suspend fun connect(forceRediscover: Boolean = true): ExnessConnectionResult = lock.withLock {
        withContext(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val creds = credentialsProvider()
            val (acctOk, keyOk, cfgMsg) = validateConfig(creds)
            if (!acctOk || !keyOk) {
                verifiedConnected = false
                return@withContext ExnessConnectionResult(
                    connected = false,
                    configured = creds.isConfigured,
                    exnessAuthenticated = false,
                    accountId = creds.accountId.trim(),
                    gatewayHost = extractHost(creds.primaryGatewayHost),
                    accessPointHost = "",
                    accountInfo = null,
                    accountState = ExnessAccountState(),
                    openPositions = emptyList(),
                    activeOrders = emptyList(),
                    availableInstruments = emptyList(),
                    latencyMs = 0,
                    lastVerifiedAtMs = System.currentTimeMillis(),
                    errorCode = "NOT_CONFIGURED",
                    message = cfgMsg
                )
            }

            try {
                val (apUrl, gwHost) = discoverAccessPoint(force = forceRediscover)
                val info = fetchAccountInfo(creds, apUrl)
                val snap = fetchSnapshot(creds, apUrl)
                val instruments = runCatching { fetchInstruments(creds, apUrl) }.getOrDefault(emptyList())
                if (instruments.isNotEmpty()) cachedInstruments = instruments
                runCatching { fetchLimits(creds, apUrl) }.onSuccess { lastLimitsJson = it }

                val latency = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                lastAccountInfo = info
                lastSnapshot = snap
                lastLatencyMs = latency
                lastVerifiedAtMs = System.currentTimeMillis()
                verifiedConnected = true

                ExnessConnectionResult(
                    connected = true,
                    configured = true,
                    exnessAuthenticated = true,
                    accountId = info.accountId,
                    gatewayHost = gwHost,
                    accessPointHost = extractHost(apUrl),
                    accountInfo = info,
                    accountState = snap.accountState,
                    openPositions = snap.openPositions,
                    activeOrders = snap.activeOrders,
                    availableInstruments = cachedInstruments,
                    latencyMs = latency,
                    lastVerifiedAtMs = lastVerifiedAtMs,
                    errorCode = "",
                    message = "Connected to Exness #${info.accountId} via $gwHost (${latency}ms)."
                )
            } catch (e: ExnessUpstreamException) {
                verifiedConnected = false
                val latency = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(0)
                ExnessConnectionResult(
                    connected = false,
                    configured = true,
                    exnessAuthenticated = false,
                    accountId = creds.accountId.trim(),
                    gatewayHost = cachedGatewayHost.ifBlank { extractHost(creds.primaryGatewayHost) },
                    accessPointHost = extractHost(cachedAccessPointUrl),
                    accountInfo = null,
                    accountState = ExnessAccountState(),
                    openPositions = emptyList(),
                    activeOrders = emptyList(),
                    availableInstruments = cachedInstruments,
                    latencyMs = latency,
                    lastVerifiedAtMs = System.currentTimeMillis(),
                    errorCode = e.errorCode.ifBlank { "HTTP_${e.httpStatus}" },
                    message = ExnessSecretScrubber.scrub(e.message)
                )
            } catch (e: Exception) {
                verifiedConnected = false
                val latency = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(0)
                ExnessConnectionResult(
                    connected = false,
                    configured = true,
                    exnessAuthenticated = false,
                    accountId = creds.accountId.trim(),
                    gatewayHost = cachedGatewayHost.ifBlank { extractHost(creds.primaryGatewayHost) },
                    accessPointHost = extractHost(cachedAccessPointUrl),
                    accountInfo = null,
                    accountState = ExnessAccountState(),
                    openPositions = emptyList(),
                    activeOrders = emptyList(),
                    availableInstruments = cachedInstruments,
                    latencyMs = latency,
                    lastVerifiedAtMs = System.currentTimeMillis(),
                    errorCode = "CONNECTION_ERROR",
                    message = ExnessSecretScrubber.scrub("Connection failed: ${e.message ?: e::class.java.simpleName}")
                )
            }
        }
    }

    suspend fun getBalanceSnapshot(): ExnessSnapshotBundle = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val snap = fetchSnapshot(creds, apUrl)
        lastSnapshot = snap
        verifiedConnected = true
        lastVerifiedAtMs = snap.syncedAtMs
        snap
    }

    suspend fun getInstruments(): List<String> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val list = fetchInstruments(creds, apUrl)
        if (list.isNotEmpty()) cachedInstruments = list
        list
    }

    suspend fun getInstrumentConditions(instrument: String): String = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val resolved = ExnessSymbolMapper.toExnessInstrument(instrument, cachedInstruments)
        val enc = urlEncode(resolved)
        signedRequest(
            creds,
            apUrl,
            "GET",
            "/v1/configuration/accounts/${creds.accountId.trim()}/instruments/$enc/conditions"
        )
    }

    suspend fun getLimitsRaw(): String = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        fetchLimits(creds, apUrl).also { lastLimitsJson = it }
    }

    suspend fun getCandles(
        instrument: String,
        timeframe: String,
        fromIso: String,
        toIso: String? = null,
        count: Int? = null,
        priceType: String = "bid"
    ): List<ExnessCandleBar> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val resolved = ExnessSymbolMapper.toExnessInstrument(instrument, cachedInstruments)
        val query = buildString {
            append("instrument=").append(urlEncode(resolved))
            append("&timeframe=").append(urlEncode(timeframe.uppercase(Locale.US)))
            append("&from=").append(urlEncode(fromIso))
            if (!toIso.isNullOrBlank()) {
                append("&to=").append(urlEncode(toIso))
            } else if (count != null && count != 0) {
                append("&count=").append(count.coerceIn(-1000, 1000))
            }
            append("&price_type=").append(urlEncode(priceType.lowercase(Locale.US)))
        }
        val body = signedRequest(
            creds,
            apUrl,
            "GET",
            "/v1/market-data/accounts/${creds.accountId.trim()}/candles?$query"
        )
        parseCandles(body)
    }

    suspend fun getDealsHistory(limit: Int = 100): List<ExnessDealItem> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val clamped = limit.coerceIn(1, 200)
        val body = signedRequest(
            creds,
            apUrl,
            "GET",
            "/v1/history/accounts/${creds.accountId.trim()}/deals?limit=$clamped"
        )
        parseDealsHistory(body)
    }

    suspend fun getOrdersHistoryRaw(limit: Int = 100): String = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val clamped = limit.coerceIn(1, 200)
        signedRequest(
            creds,
            apUrl,
            "GET",
            "/v1/history/accounts/${creds.accountId.trim()}/orders?limit=$clamped"
        )
    }

    suspend fun getOperationStatusRaw(operationId: String): String = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (apUrl, _) = discoverAccessPoint(force = false)
        val cleanOp = operationId.trim()
        signedRequest(
            creds,
            apUrl,
            "GET",
            "/v1/trading/accounts/${creds.accountId.trim()}/operations/$cleanOp"
        )
    }

    suspend fun placeMarketOrder(
        side: String,
        instrument: String,
        volume: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String = "SideCandle",
        idempotencyKey: String? = null
    ): ExnessOrderResult = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (acctOk, keyOk, cfgMsg) = validateConfig(creds)
        if (!acctOk || !keyOk) {
            throw ExnessUpstreamException(400, "NOT_CONFIGURED", message = cfgMsg)
        }
        val cleanSide = side.trim().lowercase(Locale.US)
        require(cleanSide == "buy" || cleanSide == "sell") { "side must be 'buy' or 'sell'." }

        val key = idempotencyKey?.trim().orEmpty().ifBlank { ExnessIdempotencyKey.generate("ord") }
        require(ExnessIdempotencyKey.isValid(key)) {
            "idempotency_key must match [A-Za-z0-9._~-]{5,128}."
        }
        synchronized(idempotencyResults) {
            idempotencyResults[key]?.let { return@withContext it }
        }

        val (apUrl, _) = discoverAccessPoint(force = false)
        val resolvedInst = ExnessSymbolMapper.toExnessInstrument(instrument, cachedInstruments)
        val volStr = formatDecimal(volume)

        val payload = JSONObject()
            .put("instrument", resolvedInst)
            .put("side", cleanSide)
            .put("volume", volStr)
        if (stopLossPrice != null && stopLossPrice > 0.0) {
            payload.put("stop_loss_price", formatDecimal(stopLossPrice))
        }
        if (takeProfitPrice != null && takeProfitPrice > 0.0) {
            payload.put("take_profit_price", formatDecimal(takeProfitPrice))
        }
        if (comment.isNotBlank()) {
            payload.put("comment", comment.take(31))
        }

        val bodyBytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val ackBody = signedRequest(
            creds = creds,
            baseUrl = apUrl,
            method = "POST",
            pathAndQuery = "/v1/trading/accounts/${creds.accountId.trim()}/positions",
            bodyBytes = bodyBytes,
            idempotencyKey = key
        )
        val ack = if (ackBody.isNotBlank()) JSONObject(ackBody) else JSONObject()
        val opId = ack.optString("operation_id", "")

        val (finalStatus, errCode, errMsg) = if (opId.isNotBlank()) {
            pollOperation(creds, apUrl, opId)
        } else {
            Triple("pending", "", "")
        }

        val updatedSnap = runCatching { fetchSnapshot(creds, apUrl) }.getOrNull()?.also { lastSnapshot = it }
        val posId = ack.optString("position_id", ack.optString("order_id", "")).ifBlank {
            updatedSnap?.openPositions
                ?.filter {
                    it.instrument.equals(resolvedInst, ignoreCase = true) &&
                        it.direction.equals(cleanSide, ignoreCase = true)
                }
                ?.singleOrNull()
                ?.positionId
                .orEmpty()
        }

        val result = when (finalStatus) {
            "confirmed" -> ExnessOrderResult(
                ok = true,
                status = "confirmed",
                operationId = opId,
                positionId = posId,
                idempotencyKey = key,
                instrument = resolvedInst,
                side = cleanSide.uppercase(Locale.US),
                volume = volStr,
                errorCode = "",
                message = "${cleanSide.uppercase(Locale.US)} $volStr $resolvedInst confirmed by Exness.",
                accountState = updatedSnap?.accountState,
                openPositions = updatedSnap?.openPositions,
                activeOrders = updatedSnap?.activeOrders
            )
            "rejected", "failed" -> ExnessOrderResult(
                ok = false,
                status = finalStatus,
                operationId = opId,
                positionId = posId,
                idempotencyKey = key,
                instrument = resolvedInst,
                side = cleanSide.uppercase(Locale.US),
                volume = volStr,
                errorCode = errCode.ifBlank { finalStatus.uppercase(Locale.US) },
                message = ExnessSecretScrubber.scrub(errMsg.ifBlank { "Order $finalStatus by Exness." }),
                accountState = updatedSnap?.accountState,
                openPositions = updatedSnap?.openPositions,
                activeOrders = updatedSnap?.activeOrders
            )
            else -> ExnessOrderResult(
                ok = true,
                status = "pending",
                operationId = opId,
                positionId = posId,
                idempotencyKey = key,
                instrument = resolvedInst,
                side = cleanSide.uppercase(Locale.US),
                volume = volStr,
                errorCode = "",
                message = "${cleanSide.uppercase(Locale.US)} $volStr $resolvedInst accepted (HTTP 202, op $opId).",
                accountState = updatedSnap?.accountState,
                openPositions = updatedSnap?.openPositions,
                activeOrders = updatedSnap?.activeOrders
            )
        }
        rememberIdempotency(key, result)
        result
    }

    /**
     * Closes a position using official Exness Trader API v1:
     * `DELETE /v1/trading/accounts/{account_id}/positions/{position_id}` with optional `volume` query param.
     */
    suspend fun closePosition(
        positionId: String,
        volume: Double? = null,
        instrumentLabel: String = "",
        idempotencyKey: String? = null
    ): ExnessOrderResult = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (acctOk, keyOk, cfgMsg) = validateConfig(creds)
        if (!acctOk || !keyOk) throw ExnessUpstreamException(400, "NOT_CONFIGURED", message = cfgMsg)

        val cleanPid = positionId.trim()
        require(ExnessEd25519Signer.isValidAccountId(cleanPid)) {
            "position_id must be a valid numeric identifier."
        }
        val key = idempotencyKey?.trim().orEmpty().ifBlank { ExnessIdempotencyKey.generate("cls") }
        require(ExnessIdempotencyKey.isValid(key)) { "Invalid idempotency_key format." }
        synchronized(idempotencyResults) {
            idempotencyResults[key]?.let { return@withContext it }
        }

        val (apUrl, _) = discoverAccessPoint(force = false)
        val volQuery = if (volume != null && volume > 0.0) "?volume=${urlEncode(formatDecimal(volume))}" else ""
        val ackBody = signedRequest(
            creds = creds,
            baseUrl = apUrl,
            method = "DELETE",
            pathAndQuery = "/v1/trading/accounts/${creds.accountId.trim()}/positions/$cleanPid$volQuery",
            bodyBytes = ByteArray(0),
            idempotencyKey = key
        )
        val ack = if (ackBody.isNotBlank()) JSONObject(ackBody) else JSONObject()
        val opId = ack.optString("operation_id", "")
        val (finalStatus, errCode, errMsg) = if (opId.isNotBlank()) {
            pollOperation(creds, apUrl, opId)
        } else {
            Triple("pending", "", "")
        }
        val updatedSnap = runCatching { fetchSnapshot(creds, apUrl) }.getOrNull()?.also { lastSnapshot = it }
        val volStr = if (volume != null && volume > 0.0) formatDecimal(volume) else ""

        val result = when (finalStatus) {
            "confirmed" -> ExnessOrderResult(
                ok = true,
                status = "confirmed",
                operationId = opId,
                positionId = cleanPid,
                idempotencyKey = key,
                instrument = instrumentLabel,
                side = "CLOSE",
                volume = volStr,
                errorCode = "",
                message = "Position #$cleanPid closed and confirmed by Exness.",
                accountState = updatedSnap?.accountState,
                openPositions = updatedSnap?.openPositions,
                activeOrders = updatedSnap?.activeOrders
            )
            "rejected", "failed" -> ExnessOrderResult(
                ok = false,
                status = finalStatus,
                operationId = opId,
                positionId = cleanPid,
                idempotencyKey = key,
                instrument = instrumentLabel,
                side = "CLOSE",
                volume = volStr,
                errorCode = errCode.ifBlank { finalStatus.uppercase(Locale.US) },
                message = ExnessSecretScrubber.scrub(errMsg.ifBlank { "Close $finalStatus by Exness." }),
                accountState = updatedSnap?.accountState,
                openPositions = updatedSnap?.openPositions,
                activeOrders = updatedSnap?.activeOrders
            )
            else -> ExnessOrderResult(
                ok = true,
                status = "pending",
                operationId = opId,
                positionId = cleanPid,
                idempotencyKey = key,
                instrument = instrumentLabel,
                side = "CLOSE",
                volume = volStr,
                errorCode = "",
                message = "Close request for #$cleanPid accepted (HTTP 202, op $opId).",
                accountState = updatedSnap?.accountState,
                openPositions = updatedSnap?.openPositions,
                activeOrders = updatedSnap?.activeOrders
            )
        }
        rememberIdempotency(key, result)
        result
    }

    /**
     * Updates or attaches SL/TP for an open position per Exness Trader API v1:
     * - If an active `sltp` order exists for `positionId`, sends `PATCH /orders/{order_id}`.
     * - If both SL and TP are null/<=0 and an active `sltp` order exists, sends `DELETE /orders/{order_id}`.
     * - Otherwise sends `POST /orders` with `type: "sltp"`.
     */
    suspend fun setOrModifyPositionSlTp(
        positionId: String,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        instrumentLabel: String = "",
        existingSltpOrderId: String? = null,
        idempotencyKey: String? = null
    ): ExnessOrderResult = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val (acctOk, keyOk, cfgMsg) = validateConfig(creds)
        if (!acctOk || !keyOk) throw ExnessUpstreamException(400, "NOT_CONFIGURED", message = cfgMsg)

        val cleanPid = positionId.trim()
        require(ExnessEd25519Signer.isValidAccountId(cleanPid)) {
            "position_id must be a valid numeric identifier."
        }
        val key = idempotencyKey?.trim().orEmpty().ifBlank { ExnessIdempotencyKey.generate("sltp") }
        val (apUrl, _) = discoverAccessPoint(force = false)
        val slValue = stopLossPrice?.takeIf { it > 0.0 }
        val tpValue = takeProfitPrice?.takeIf { it > 0.0 }
        val hasSl = slValue != null
        val hasTp = tpValue != null

        val ackBody = if (!existingSltpOrderId.isNullOrBlank()) {
            val cleanOid = existingSltpOrderId.trim()
            if (!hasSl && !hasTp) {
                signedRequest(
                    creds,
                    apUrl,
                    "DELETE",
                    "/v1/trading/accounts/${creds.accountId.trim()}/orders/$cleanOid",
                    ByteArray(0),
                    key
                )
            } else {
                val payload = JSONObject()
                payload.put("stop_loss_price", if (slValue != null) formatDecimal(slValue) else JSONObject.NULL)
                payload.put("take_profit_price", if (tpValue != null) formatDecimal(tpValue) else JSONObject.NULL)
                signedRequest(
                    creds,
                    apUrl,
                    "PATCH",
                    "/v1/trading/accounts/${creds.accountId.trim()}/orders/$cleanOid",
                    payload.toString().toByteArray(StandardCharsets.UTF_8),
                    key
                )
            }
        } else {
            require(hasSl || hasTp) { "Provide stop_loss_price and/or take_profit_price." }
            val payload = JSONObject()
                .put("position_id", cleanPid)
                .put("type", "sltp")
            if (slValue != null) payload.put("stop_loss_price", formatDecimal(slValue))
            if (tpValue != null) payload.put("take_profit_price", formatDecimal(tpValue))
            signedRequest(
                creds,
                apUrl,
                "POST",
                "/v1/trading/accounts/${creds.accountId.trim()}/orders",
                payload.toString().toByteArray(StandardCharsets.UTF_8),
                key
            )
        }

        val ack = if (ackBody.isNotBlank()) JSONObject(ackBody) else JSONObject()
        val opId = ack.optString("operation_id", "")
        val (finalStatus, errCode, errMsg) = if (opId.isNotBlank()) {
            pollOperation(creds, apUrl, opId)
        } else {
            Triple("pending", "", "")
        }
        val updatedSnap = runCatching { fetchSnapshot(creds, apUrl) }.getOrNull()?.also { lastSnapshot = it }
        val result = ExnessOrderResult(
            ok = finalStatus != "rejected" && finalStatus != "failed",
            status = finalStatus,
            operationId = opId,
            positionId = cleanPid,
            idempotencyKey = key,
            instrument = instrumentLabel,
            side = "MODIFY",
            volume = "",
            errorCode = errCode,
            message = when (finalStatus) {
                "confirmed" -> "SL/TP updated for position #$cleanPid."
                "rejected", "failed" -> ExnessSecretScrubber.scrub(errMsg.ifBlank { "SL/TP update $finalStatus." })
                else -> "SL/TP request accepted (HTTP 202, op $opId)."
            },
            accountState = updatedSnap?.accountState,
            openPositions = updatedSnap?.openPositions,
            activeOrders = updatedSnap?.activeOrders
        )
        rememberIdempotency(key, result)
        result
    }

    suspend fun modifyOrder(
        orderId: String,
        price: Double? = null,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String? = null,
        idempotencyKey: String? = null
    ): ExnessOrderResult = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val cleanOid = orderId.trim()
        val key = idempotencyKey?.trim().orEmpty().ifBlank { ExnessIdempotencyKey.generate("mod") }
        val (apUrl, _) = discoverAccessPoint(force = false)
        val payload = JSONObject()
        if (price != null && price > 0.0) payload.put("price", formatDecimal(price))
        if (stopLossPrice != null) {
            payload.put("stop_loss_price", if (stopLossPrice > 0.0) formatDecimal(stopLossPrice) else JSONObject.NULL)
        }
        if (takeProfitPrice != null) {
            payload.put("take_profit_price", if (takeProfitPrice > 0.0) formatDecimal(takeProfitPrice) else JSONObject.NULL)
        }
        if (!comment.isNullOrBlank()) payload.put("comment", comment.take(31))

        val ackBody = signedRequest(
            creds,
            apUrl,
            "PATCH",
            "/v1/trading/accounts/${creds.accountId.trim()}/orders/$cleanOid",
            payload.toString().toByteArray(StandardCharsets.UTF_8),
            key
        )
        val ack = if (ackBody.isNotBlank()) JSONObject(ackBody) else JSONObject()
        val opId = ack.optString("operation_id", "")
        val (finalStatus, errCode, errMsg) = if (opId.isNotBlank()) pollOperation(creds, apUrl, opId) else Triple("pending", "", "")
        val updatedSnap = runCatching { fetchSnapshot(creds, apUrl) }.getOrNull()?.also { lastSnapshot = it }
        ExnessOrderResult(
            ok = finalStatus != "rejected" && finalStatus != "failed",
            status = finalStatus,
            operationId = opId,
            positionId = cleanOid,
            idempotencyKey = key,
            instrument = "",
            side = "MODIFY_ORDER",
            volume = "",
            errorCode = errCode,
            message = errMsg.ifBlank { "Order #$cleanOid $finalStatus." },
            accountState = updatedSnap?.accountState,
            openPositions = updatedSnap?.openPositions,
            activeOrders = updatedSnap?.activeOrders
        )
    }

    suspend fun cancelOrder(orderId: String, idempotencyKey: String? = null): ExnessOrderResult = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        val cleanOid = orderId.trim()
        val key = idempotencyKey?.trim().orEmpty().ifBlank { ExnessIdempotencyKey.generate("cxl") }
        val (apUrl, _) = discoverAccessPoint(force = false)
        val ackBody = signedRequest(
            creds,
            apUrl,
            "DELETE",
            "/v1/trading/accounts/${creds.accountId.trim()}/orders/$cleanOid",
            ByteArray(0),
            key
        )
        val ack = if (ackBody.isNotBlank()) JSONObject(ackBody) else JSONObject()
        val opId = ack.optString("operation_id", "")
        val (finalStatus, errCode, errMsg) = if (opId.isNotBlank()) pollOperation(creds, apUrl, opId) else Triple("pending", "", "")
        val updatedSnap = runCatching { fetchSnapshot(creds, apUrl) }.getOrNull()?.also { lastSnapshot = it }
        ExnessOrderResult(
            ok = finalStatus != "rejected" && finalStatus != "failed",
            status = finalStatus,
            operationId = opId,
            positionId = cleanOid,
            idempotencyKey = key,
            instrument = "",
            side = "CANCEL_ORDER",
            volume = "",
            errorCode = errCode,
            message = errMsg.ifBlank { "Order #$cleanOid cancel $finalStatus." },
            accountState = updatedSnap?.accountState,
            openPositions = updatedSnap?.openPositions,
            activeOrders = updatedSnap?.activeOrders
        )
    }

    suspend fun runDiagnostics(): ExnessDiagnostics = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val creds = credentialsProvider()
        val checks = mutableListOf<ExnessDiagnosticCheck>()

        val cfgPresent = creds.isConfigured
        val acctValid = ExnessEd25519Signer.isValidAccountId(creds.accountId)
        val keyValidation = if (creds.secretHex.isNotBlank()) {
            ExnessEd25519Signer.validateSecretKeyHex128(creds.secretHex)
        } else {
            KeyValidationResult(false, "Secret key not set.")
        }

        checks += ExnessDiagnosticCheck(
            name = "vault_config",
            ok = cfgPresent,
            detail = if (cfgPresent) "Credentials loaded from encrypted vault (${creds.maskedApiKey()})" else "API key, secret, or account ID missing"
        )
        checks += ExnessDiagnosticCheck(
            name = "account_id",
            ok = acctValid,
            detail = if (acctValid) "Account #${creds.accountId.trim()} format valid" else "Account ID must be 1–20 decimal digits"
        )
        checks += ExnessDiagnosticCheck(
            name = "ed25519_keypair",
            ok = keyValidation.valid,
            detail = keyValidation.message
        )

        if (!cfgPresent || !acctValid || !keyValidation.valid) {
            return@withContext ExnessDiagnostics(
                ok = false,
                configPresent = cfgPresent,
                accountIdValid = acctValid,
                keyPairValid = keyValidation.valid,
                lastErrorCode = "NOT_CONFIGURED",
                message = checks.firstOrNull { !it.ok }?.detail.orEmpty(),
                checks = checks
            )
        }

        var hostOk = false
        var authOk = false
        var gwHost = ""
        var apUrl = ""
        var info: ExnessAccountInfo? = null
        var errCode = ""
        var msg = ""

        try {
            val pair = discoverAccessPoint(force = true)
            apUrl = pair.first
            gwHost = pair.second
            hostOk = true
            checks += ExnessDiagnosticCheck(
                name = "host_discovery",
                ok = true,
                detail = "$gwHost → ${extractHost(apUrl)}"
            )
        } catch (e: Exception) {
            errCode = (e as? ExnessUpstreamException)?.errorCode?.ifBlank { "HTTP_${e.httpStatus}" } ?: "HOST_DISCOVERY_ERROR"
            msg = ExnessSecretScrubber.scrub(e.message ?: "Host discovery failed.")
            checks += ExnessDiagnosticCheck("host_discovery", false, msg)
        }

        if (hostOk) {
            try {
                info = fetchAccountInfo(creds, apUrl)
                authOk = true
                lastAccountInfo = info
                checks += ExnessDiagnosticCheck(
                    name = "exness_auth",
                    ok = true,
                    detail = "Account #${info.accountId} · ${info.accountStatus} / ${info.tradeMode} (${info.currency}, 1:${info.leverage})"
                )
                val instruments = runCatching { fetchInstruments(creds, apUrl) }.getOrDefault(emptyList())
                if (instruments.isNotEmpty()) cachedInstruments = instruments
                checks += ExnessDiagnosticCheck(
                    name = "instruments",
                    ok = instruments.isNotEmpty(),
                    detail = if (instruments.isNotEmpty()) "${instruments.size} instruments available" else "No instruments returned"
                )
                msg = "All checks passed via $gwHost."
            } catch (e: Exception) {
                errCode = (e as? ExnessUpstreamException)?.errorCode?.ifBlank { "HTTP_${e.httpStatus}" } ?: "AUTH_ERROR"
                msg = ExnessSecretScrubber.scrub(e.message ?: "Account read failed.")
                checks += ExnessDiagnosticCheck("exness_auth", false, msg)
            }
        }

        val latency = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        lastLatencyMs = latency
        ExnessDiagnostics(
            ok = hostOk && authOk,
            configPresent = cfgPresent,
            accountIdValid = acctValid,
            keyPairValid = keyValidation.valid,
            hostDiscoveryOk = hostOk,
            exnessAuthOk = authOk,
            canTrade = info?.canTrade == true,
            gatewayHost = gwHost,
            accessPointHost = extractHost(apUrl),
            accountStatus = info?.accountStatus.orEmpty(),
            tradeMode = info?.tradeMode.orEmpty(),
            executionMode = info?.executionMode.orEmpty(),
            latencyMs = latency,
            lastErrorCode = errCode,
            message = msg,
            checks = checks
        )
    }

    private suspend fun pollOperation(
        creds: ExnessCredentials,
        apUrl: String,
        operationId: String
    ): Triple<String, String, String> {
        repeat(operationPollAttempts) { attempt ->
            if (attempt > 0) delay(operationPollDelayMs)
            val data = runCatching {
                val body = signedRequest(
                    creds,
                    apUrl,
                    "GET",
                    "/v1/trading/accounts/${creds.accountId.trim()}/operations/$operationId"
                )
                JSONObject(body)
            }.getOrNull() ?: return@repeat
            val status = data.optString("status", "pending").lowercase(Locale.US)
            if (status == "confirmed" || status == "rejected" || status == "failed") {
                return Triple(
                    status,
                    data.optString("error_code", ""),
                    data.optString("error_message", "")
                )
            }
        }
        return Triple("pending", "", "")
    }

    private fun fetchAccountInfo(creds: ExnessCredentials, apUrl: String): ExnessAccountInfo {
        val acctId = creds.accountId.trim()
        val body = signedRequest(creds, apUrl, "GET", "/v1/configuration/accounts/$acctId/account")
        val obj = JSONObject(body)
        val settings = obj.optJSONObject("settings") ?: JSONObject()
        val tradeMode = settings.optString("trade_mode", "unknown")
        val accountStatus = settings.optString("account_status", "unknown")
        val canTrade = tradeMode.equals("enabled", ignoreCase = true) &&
            !accountStatus.equals("close_only", ignoreCase = true) &&
            !accountStatus.equals("disabled", ignoreCase = true)
        return ExnessAccountInfo(
            accountId = obj.optString("account_id", acctId),
            accountName = obj.optString("account_name", ""),
            currency = settings.optString("currency", ""),
            leverage = settings.optString("leverage", ""),
            tradeMode = tradeMode,
            accountStatus = accountStatus,
            executionMode = settings.optString("execution_mode", "unknown"),
            canTrade = canTrade
        )
    }

    private fun fetchSnapshot(creds: ExnessCredentials, apUrl: String): ExnessSnapshotBundle {
        val acctId = creds.accountId.trim()
        val path = "/v1/trading/accounts/$acctId/snapshot"
        val host = extractHost(apUrl)
        val ts = System.currentTimeMillis()
        runCatching {
            android.util.Log.i("ExnessOrderSync", "REQ GET $host$path acct=$acctId ts=$ts")
        }
        val body = try {
            signedRequest(creds, apUrl, "GET", path)
        } catch (e: Exception) {
            runCatching {
                android.util.Log.e(
                    "ExnessOrderSync",
                    "ERR GET $host$path acct=$acctId ts=$ts err=${ExnessSecretScrubber.scrub(e.message ?: e::class.java.simpleName)}"
                )
            }
            throw e
        }
        val snap = try {
            parseSnapshot(body)
        } catch (e: Exception) {
            runCatching {
                android.util.Log.e(
                    "ExnessOrderSync",
                    "PARSE_ERR GET $host$path acct=$acctId bytes=${body.length} err=${ExnessSecretScrubber.scrub(e.message ?: e::class.java.simpleName)}"
                )
            }
            throw ExnessUpstreamException(502, "SNAPSHOT_PARSE_ERROR", message = "Failed to parse Exness snapshot: ${e.message}")
        }
        val activeOpen = ExnessOrderMapper.filterActiveOpenPositions(snap.openPositions).size
        val pendingCount = ExnessOrderMapper.filterActivePendingOrders(snap.activeOrders).size
        val sltpCount = ExnessOrderMapper.filterActiveSltpOrders(snap.activeOrders).size
        runCatching {
            android.util.Log.i(
                "ExnessOrderSync",
                "RES 200 $host$path acct=$acctId bytes=${body.length} openPos=$activeOpen (raw=${snap.openPositions.size}) ordersRaw=${snap.activeOrders.size} pending=$pendingCount sltp=$sltpCount ts=${snap.syncedAtMs}"
            )
        }
        return snap
    }

    private fun fetchInstruments(creds: ExnessCredentials, apUrl: String): List<String> {
        val acctId = creds.accountId.trim()
        val body = signedRequest(creds, apUrl, "GET", "/v1/configuration/accounts/$acctId/instruments")
        val trimmed = body.trim()
        val arr = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("instruments") ?: obj.optJSONArray("items") ?: JSONArray()
            }
        }
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is String -> if (item.isNotBlank()) add(item.trim())
                    is JSONObject -> {
                        val name = item.optString("instrument", item.optString("name", "")).trim()
                        if (name.isNotEmpty()) add(name)
                    }
                }
            }
        }
    }

    private fun fetchLimits(creds: ExnessCredentials, apUrl: String): String {
        val acctId = creds.accountId.trim()
        return signedRequest(creds, apUrl, "GET", "/v1/configuration/accounts/$acctId/limits")
    }

    private fun signedRequest(
        creds: ExnessCredentials,
        baseUrl: String,
        method: String,
        pathAndQuery: String,
        bodyBytes: ByteArray = ByteArray(0),
        idempotencyKey: String = ""
    ): String {
        val safeBase = ExnessEd25519Signer.validateRemoteHttpsUrl(baseUrl)
        val signed = ExnessEd25519Signer.signRequest(
            apiKey = creds.apiKey,
            secretHex = creds.secretHex,
            method = method,
            pathAndQuery = pathAndQuery,
            bodyBytes = bodyBytes,
            idempotencyKey = idempotencyKey
        )
        val reqBuilder = Request.Builder()
            .url("$safeBase$pathAndQuery")
            .header("Accept", "application/json")
        signed.headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        val upper = method.uppercase(Locale.US)
        when (upper) {
            "GET" -> reqBuilder.get()
            "HEAD" -> reqBuilder.head()
            "DELETE" -> reqBuilder.delete(
                if (bodyBytes.isNotEmpty()) bodyBytes.toRequestBody(JSON_MEDIA_TYPE) else null
            )
            "POST" -> reqBuilder.post(bodyBytes.toRequestBody(JSON_MEDIA_TYPE))
            "PATCH" -> reqBuilder.patch(bodyBytes.toRequestBody(JSON_MEDIA_TYPE))
            "PUT" -> reqBuilder.put(bodyBytes.toRequestBody(JSON_MEDIA_TYPE))
            else -> throw IllegalArgumentException("Unsupported HTTP method: $upper")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw parseUpstreamError(response.code, response.header("Retry-After"), responseText)
            }
            return responseText
        }
    }

    private fun parseUpstreamError(httpStatus: Int, retryAfterHeader: String?, body: String): ExnessUpstreamException {
        val retryAfter = retryAfterHeader?.trim()?.toIntOrNull() ?: 0
        val parsed = runCatching { JSONObject(body) }.getOrNull()
        val code = parsed?.let {
            val raw = it.opt("code")
            when {
                raw is Number -> raw.toString()
                raw is String && raw.isNotBlank() -> raw
                else -> it.optString("error_code", "")
            }
        }.orEmpty()
        val name = parsed?.optString("error_message", parsed.optString("error", "")).orEmpty()
        val desc = parsed?.optString("description", parsed.optString("message", "")).orEmpty()
            .ifBlank { ExnessSecretScrubber.scrub(body.take(240)) }
        val finalMsg = buildString {
            if (name.isNotBlank()) append(name)
            if (desc.isNotBlank() && desc != name) {
                if (isNotEmpty()) append(": ")
                append(desc)
            }
            if (isEmpty()) append("Exness API returned HTTP $httpStatus")
        }
        return ExnessUpstreamException(
            httpStatus = httpStatus,
            errorCode = code.ifBlank { name.ifBlank { "HTTP_$httpStatus" } },
            retryAfterSeconds = retryAfter,
            message = ExnessSecretScrubber.scrub(finalMsg)
        )
    }

    private fun rememberIdempotency(key: String, result: ExnessOrderResult) {
        synchronized(idempotencyResults) {
            if (idempotencyResults.size > 500) {
                val eldest = idempotencyResults.keys.firstOrNull()
                if (eldest != null) idempotencyResults.remove(eldest)
            }
            idempotencyResults[key] = result
        }
    }

    companion object {
        private const val DEFAULT_AP_TTL_MS = 15 * 60 * 1000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()

        fun extractHost(url: String): String = runCatching {
            URI(url.trim()).host ?: url.trim()
        }.getOrDefault(url.trim())

        fun formatDecimal(value: Double): String =
            BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

        private fun urlEncode(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())

        private fun optCleanString(obj: JSONObject, vararg keys: String): String {
            for (k in keys) {
                if (!obj.has(k) || obj.isNull(k)) continue
                val value = obj.opt(k) ?: continue
                if (value is JSONObject) {
                    val nested = value.opt("amount")?.takeIf { it != JSONObject.NULL }?.toString()?.trim().orEmpty()
                    if (nested.isNotEmpty() && !nested.equals("null", ignoreCase = true)) return nested
                    continue
                }
                val s = value.toString().trim()
                if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
            }
            return ""
        }

        fun parseSnapshot(jsonBody: String): ExnessSnapshotBundle {
            val data = JSONObject(jsonBody)
            val payload = data.optJSONObject("payload") ?: data
            val stateObj = payload.optJSONObject("account_state") ?: JSONObject()
            val balStr = optCleanString(stateObj, "balance").ifBlank { "0.00" }
            val eqStr = optCleanString(stateObj, "equity").ifBlank { "0.00" }
            val usedStr = optCleanString(stateObj, "used_margin").ifBlank { "0.00" }
            val balBd = balStr.toBigDecimalOrNull() ?: BigDecimal.ZERO
            val eqBd = eqStr.toBigDecimalOrNull() ?: BigDecimal.ZERO
            val usedBd = usedStr.toBigDecimalOrNull() ?: BigDecimal.ZERO
            val freeMarginStr = optCleanString(stateObj, "free_margin").ifBlank {
                eqBd.subtract(usedBd).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).toPlainString()
            }
            val pnlStr = eqBd.subtract(balBd).setScale(2, RoundingMode.HALF_UP).toPlainString()

            val rawOrders = payload.optJSONArray("orders")
                ?: data.optJSONArray("orders")
                ?: JSONArray()
            val orders = buildList {
                val seenIds = HashSet<String>()
                for (i in 0 until rawOrders.length()) {
                    val o = rawOrders.optJSONObject(i) ?: continue
                    val orderId = optCleanString(o, "order_id", "id", "ticket")
                    if (orderId.isNotEmpty() && !seenIds.add(orderId)) continue
                    add(
                        ExnessOrder(
                            orderId = orderId,
                            instrument = optCleanString(o, "instrument", "symbol"),
                            orderType = optCleanString(o, "order_type", "type"),
                            side = optCleanString(o, "direction", "side"),
                            volume = optCleanString(o, "volume", "lot", "lots"),
                            price = optCleanString(o, "price", "open_price", "trigger_price"),
                            state = optCleanString(o, "state", "status"),
                            positionId = optCleanString(o, "position_id"),
                            stopLossPrice = optCleanString(o, "stop_loss_price", "stop_loss", "sl"),
                            takeProfitPrice = optCleanString(o, "take_profit_price", "take_profit", "tp"),
                            createTime = optCleanString(o, "create_time", "created_at", "open_time"),
                            updateTime = optCleanString(o, "update_time", "updated_at"),
                            reason = optCleanString(o, "reason"),
                            comment = optCleanString(o, "comment")
                        )
                    )
                }
            }

            // Exness Trader API v1 stores active position SL/TP on separate `sltp` orders linked by `position_id`.
            val sltpByPositionId = ExnessOrderMapper.filterActiveSltpOrders(orders)
                .associateBy { it.positionId.trim() }

            val rawPositions = payload.optJSONArray("positions")
                ?: data.optJSONArray("positions")
                ?: JSONArray()
            val positions = buildList {
                val seenIds = HashSet<String>()
                for (i in 0 until rawPositions.length()) {
                    val p = rawPositions.optJSONObject(i) ?: continue
                    val posId = optCleanString(p, "position_id", "id", "ticket")
                    if (posId.isNotEmpty() && !seenIds.add(posId)) continue
                    val linkedSltp = sltpByPositionId[posId]
                    val slStr = optCleanString(p, "stop_loss_price", "stop_loss", "sl")
                        .ifBlank { linkedSltp?.stopLossPrice.orEmpty() }
                    val tpStr = optCleanString(p, "take_profit_price", "take_profit", "tp")
                        .ifBlank { linkedSltp?.takeProfitPrice.orEmpty() }
                    add(
                        ExnessPosition(
                            positionId = posId,
                            instrument = optCleanString(p, "instrument", "symbol"),
                            direction = optCleanString(p, "direction", "side"),
                            volume = optCleanString(p, "volume", "lot", "lots"),
                            openPrice = optCleanString(p, "open_price", "price"),
                            currentPrice = optCleanString(p, "current_price"),
                            stopLossPrice = slStr,
                            takeProfitPrice = tpStr,
                            profit = optCleanString(p, "profit", "unrealized_pnl").ifBlank { "0.00" },
                            state = optCleanString(p, "state", "status").ifBlank { "open" },
                            createTime = optCleanString(p, "create_time", "created_at", "open_time"),
                            comment = optCleanString(p, "comment"),
                            swap = optCleanString(p, "swap").ifBlank { "0.00" },
                            commission = optCleanString(p, "commission").ifBlank { "0.00" }
                        )
                    )
                }
            }

            return ExnessSnapshotBundle(
                accountState = ExnessAccountState(
                    balance = balStr,
                    equity = eqStr,
                    usedMargin = usedStr,
                    freeMargin = freeMarginStr,
                    unrealizedPnl = pnlStr
                ),
                openPositions = positions,
                activeOrders = orders,
                syncedAtMs = System.currentTimeMillis()
            )
        }

        fun parseCandles(jsonBody: String): List<ExnessCandleBar> {
            val obj = JSONObject(jsonBody)
            val arr = obj.optJSONArray("candles") ?: JSONArray()
            return buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val target = item.optJSONObject("bid") ?: item
                    add(
                        ExnessCandleBar(
                            time = item.optString("time", target.optString("time", "")),
                            open = target.optDouble("open", 0.0),
                            high = target.optDouble("high", 0.0),
                            low = target.optDouble("low", 0.0),
                            close = target.optDouble("close", 0.0),
                            volume = target.optDouble("volume", 0.0)
                        )
                    )
                }
            }
        }

        fun parseDealsHistory(jsonBody: String): List<ExnessDealItem> {
            val obj = JSONObject(jsonBody)
            val arr = obj.optJSONArray("items") ?: obj.optJSONArray("deals") ?: JSONArray()
            return buildList {
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    // Official Exness DealHistoryItem wraps `deal` inside `{ event_time, deal: { ... } }`
                    val deal = entry.optJSONObject("deal") ?: entry
                    val profitVal = deal.optJSONObject("profit")?.optString("amount", "0.00")
                        ?: deal.optString("profit", "0.00")
                    val swapVal = deal.optJSONObject("swap")?.optString("amount", "0.00")
                        ?: deal.optString("swap", "0.00")
                    val commVal = deal.optJSONObject("commission")?.optString("amount", "0.00")
                        ?: deal.optString("commission", "0.00")
                    add(
                        ExnessDealItem(
                            dealId = deal.optString("deal_id", deal.optString("id", "")),
                            instrument = deal.optString("instrument", ""),
                            side = deal.optString("direction", deal.optString("side", deal.optString("type", ""))),
                            volume = deal.optString("volume", ""),
                            price = deal.optString("price", ""),
                            profit = profitVal,
                            time = entry.optString("event_time", deal.optString("create_time", deal.optString("time", ""))),
                            positionId = deal.optString("position_id", ""),
                            swap = swapVal,
                            commission = commVal
                        )
                    )
                }
            }
        }
    }
}
