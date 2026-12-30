package com.sidecandle.app.exnessapi

import java.security.SecureRandom
import java.util.Locale

/**
 * Non-secret Android client models for Side Candle's FastAPI Exness Gateway.
 * Zero Exness API keys, secret keys, or Ed25519 signing material ever exist on Android.
 */
data class ExnessApiSettings(
    val backendBaseUrl: String = "",
    val defaultLotSize: Double = 0.01,
    val stopLossPoints: Double = 0.0,
    val takeProfitPoints: Double = 0.0,
    val maxTradesPerDay: Int = 10,
    val maxLossPerDayUsd: Double = 100.0,
    val oneOpenPerSymbol: Boolean = true,
    val allowedSymbolsCsv: String = ""
) {
    fun allowedSymbolsSet(): Set<String> =
        allowedSymbolsCsv
            .split(",", ";", " ")
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()
}

data class ExnessAccountInfo(
    val accountId: String,
    val accountName: String = "",
    val currency: String = "",
    val leverage: String = "",
    val tradeMode: String = "unknown",
    val accountStatus: String = "unknown",
    val executionMode: String = "unknown",
    val canTrade: Boolean = false
)

enum class ExnessAccountMode(val badgeLabel: String) {
    DISCONNECTED("DISCONNECTED"),
    DEMO("EXNESS DEMO"),
    LIVE("EXNESS LIVE");

    val isConnected: Boolean get() = this != DISCONNECTED

    companion object {
        fun resolve(connected: Boolean, info: ExnessAccountInfo?): ExnessAccountMode {
            if (!connected) return DISCONNECTED
            val name = info?.accountName.orEmpty().lowercase(Locale.US)
            val tradeMode = info?.tradeMode.orEmpty().lowercase(Locale.US)
            return if (name.contains("demo") || name.contains("trial") || tradeMode.contains("demo")) {
                DEMO
            } else {
                LIVE
            }
        }
    }
}

data class ExnessQuote(
    val instrument: String,
    val bid: String,
    val ask: String,
    val spreadPoints: String = "0",
    val timestampMs: Long = 0L
) {
    val bidDouble: Double get() = bid.toDoubleOrNull() ?: 0.0
    val askDouble: Double get() = ask.toDoubleOrNull() ?: 0.0
    val midDouble: Double get() = if (bidDouble > 0 && askDouble > 0) (bidDouble + askDouble) / 2.0 else maxOf(bidDouble, askDouble)
    val spreadDouble: Double get() = spreadPoints.toDoubleOrNull() ?: 0.0
}

data class ExnessAccountState(
    val balance: String = "0.00",
    val equity: String = "0.00",
    val usedMargin: String = "0.00",
    val freeMargin: String = "0.00",
    val unrealizedPnl: String = "0.00"
) {
    val balanceDouble: Double get() = balance.toDoubleOrNull() ?: 0.0
    val equityDouble: Double get() = equity.toDoubleOrNull() ?: 0.0
    val usedMarginDouble: Double get() = usedMargin.toDoubleOrNull() ?: 0.0
    val freeMarginDouble: Double get() = freeMargin.toDoubleOrNull() ?: (equityDouble - usedMarginDouble).coerceAtLeast(0.0)
    val unrealizedPnlDouble: Double get() = unrealizedPnl.toDoubleOrNull() ?: 0.0
}

data class ExnessPosition(
    val positionId: String,
    val instrument: String,
    val direction: String,
    val volume: String,
    val openPrice: String = "",
    val currentPrice: String = "",
    val stopLossPrice: String = "",
    val takeProfitPrice: String = "",
    val profit: String = "0.00",
    val state: String = "open",
    val createTime: String = "",
    val comment: String = "",
    val swap: String = "0.00",
    val commission: String = "0.00"
)

data class ExnessOrder(
    val orderId: String,
    val instrument: String = "",
    val orderType: String = "",
    val side: String = "",
    val volume: String = "",
    val price: String = "",
    val state: String = "",
    val positionId: String = "",
    val stopLossPrice: String = "",
    val takeProfitPrice: String = "",
    val createTime: String = "",
    val updateTime: String = "",
    val reason: String = "",
    val comment: String = ""
)

data class ExnessDealItem(
    val dealId: String,
    val instrument: String = "",
    val side: String = "",
    val volume: String = "",
    val price: String = "",
    val profit: String = "0.00",
    val time: String = "",
    val positionId: String = "",
    val swap: String = "0.00",
    val commission: String = "0.00"
)

data class ExnessDiagnosticCheck(
    val name: String,
    val ok: Boolean,
    val detail: String
)

data class ExnessDiagnostics(
    val ok: Boolean = false,
    val configPresent: Boolean = false,
    val accountIdValid: Boolean = false,
    val keyPairValid: Boolean = false,
    val hostDiscoveryOk: Boolean = false,
    val exnessAuthOk: Boolean = false,
    val canTrade: Boolean = false,
    val gatewayHost: String = "",
    val accessPointHost: String = "",
    val accountStatus: String = "",
    val tradeMode: String = "",
    val executionMode: String = "",
    val latencyMs: Int = 0,
    val lastErrorCode: String = "",
    val message: String = "",
    val checks: List<ExnessDiagnosticCheck> = emptyList()
)

data class ExnessConnectionResult(
    val connected: Boolean,
    val configured: Boolean,
    val exnessAuthenticated: Boolean,
    val accountId: String,
    val gatewayHost: String,
    val accessPointHost: String,
    val accountInfo: ExnessAccountInfo?,
    val accountState: ExnessAccountState,
    val openPositions: List<ExnessPosition>,
    val activeOrders: List<ExnessOrder>,
    val availableInstruments: List<String>,
    val latencyMs: Int,
    val lastVerifiedAtMs: Long,
    val errorCode: String,
    val message: String
)

data class ExnessOrderResult(
    val ok: Boolean,
    val status: String, // confirmed, pending, rejected, failed
    val operationId: String,
    val positionId: String = "",
    val idempotencyKey: String,
    val instrument: String,
    val side: String,
    val volume: String,
    val errorCode: String,
    val message: String,
    val accountState: ExnessAccountState?,
    val openPositions: List<ExnessPosition>?,
    val activeOrders: List<ExnessOrder>?
)

data class ExnessApiSignal(
    val signalId: String,
    val strategyName: String,
    val symbol: String,
    val side: String,
    val candleTimestampMs: Long,
    val lotSize: Double = 0.01,
    val stopLossPrice: Double? = null,
    val takeProfitPrice: Double? = null
)

data class ExnessApiHistoryEntry(
    val id: String,
    val timestampEpochMs: Long,
    val signalId: String,
    val operationId: String = "",
    val strategyName: String,
    val symbol: String,
    val side: String,
    val lotSize: Double,
    val status: String, // CONFIRMED, PENDING, REJECTED, ERROR, INFO
    val errorCode: String = "",
    val reason: String
)

data class ExnessApiUiState(
    val settings: ExnessApiSettings = ExnessApiSettings(),
    val signedInEmail: String = "",
    val isBackendSignedIn: Boolean = false,
    val isBackendHealthy: Boolean? = null,
    val backendHealthMessage: String = "",
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val exnessAuthenticated: Boolean = false,
    val isSubmittingOrder: Boolean = false,
    val isLoadingHistory: Boolean = false,
    val isRunningDiagnostics: Boolean = false,
    val autoTradingRunning: Boolean = false,
    val accountId: String = "",
    val gatewayHost: String = "",
    val accessPointHost: String = "",
    val accountInfo: ExnessAccountInfo? = null,
    val accountState: ExnessAccountState = ExnessAccountState(),
    val openPositions: List<ExnessPosition> = emptyList(),
    val activeOrders: List<ExnessOrder> = emptyList(),
    val dealsHistory: List<ExnessDealItem> = emptyList(),
    val availableInstruments: List<String> = emptyList(),
    val quotesBySymbol: Map<String, ExnessQuote> = emptyMap(),
    val diagnostics: ExnessDiagnostics? = null,
    val dailyTrades: Int = 0,
    val dailyLossUsd: Double = 0.0,
    val latencyMs: Int = 0,
    val lastSyncMs: Long = 0L,
    val lastOrderSyncMs: Long = 0L,
    val lastOrderSyncError: String? = null,
    val statusBanner: String = "Open Settings → Hosted Exness Server to connect your API key.",
    val statusIsError: Boolean = false,
    val history: List<ExnessApiHistoryEntry> = emptyList(),
    val embeddedServerRunning: Boolean = false,
    val embeddedServerUrl: String = "http://127.0.0.1:8765",
    val credentialsConfigured: Boolean = false,
    val maskedApiKey: String = "",
    val primaryGatewayHost: String = ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY,
    val fallbackGatewayHost: String = ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY
) {
    val accountMode: ExnessAccountMode
        get() = ExnessAccountMode.resolve(isConnected && exnessAuthenticated, accountInfo)
}

data class ExnessBackendException(
    val httpStatus: Int,
    val errorCode: String = "",
    override val message: String
) : Exception(message)

object ExnessIdempotencyKey {
    private const val ALLOWED_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-~"
    private val secureRandom = SecureRandom()
    private val validRegex = Regex("^[A-Za-z0-9._~-]{5,128}$")

    fun generate(prefix: String = "sc"): String {
        val cleanPrefix = prefix.replace(Regex("[^A-Za-z0-9._~-]"), "").take(16).ifBlank { "sc" }
        val ts = System.currentTimeMillis()
        val sb = StringBuilder(cleanPrefix).append('-').append(ts).append('-')
        repeat(16) {
            sb.append(ALLOWED_CHARS[secureRandom.nextInt(ALLOWED_CHARS.length)])
        }
        return sb.toString().take(128)
    }

    fun isValid(value: String): Boolean = validRegex.matches(value)
}

object ExnessSecretScrubber {
    private val apiKeyPattern = Regex("exnsk-[A-Za-z0-9_-]{6,}", RegexOption.IGNORE_CASE)
    private val apiKeyPrefixPattern = Regex("^exnsk-", RegexOption.IGNORE_CASE)
    private val hexSecretPattern = Regex("\\b[0-9a-fA-F]{64,128}\\b")
    private val hexSecretOnlyPattern = Regex("^[0-9a-fA-F]{64,128}$")
    private val bearerPattern = Regex("(?i)(Authorization)\\s*[:=]\\s*Bearer\\s+[^\\s,;]+")

    fun looksLikeExnessCredential(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return apiKeyPrefixPattern.containsMatchIn(trimmed) ||
            apiKeyPattern.containsMatchIn(trimmed) ||
            hexSecretOnlyPattern.matches(trimmed) ||
            hexSecretPattern.containsMatchIn(trimmed)
    }

    fun scrub(raw: String): String {
        if (raw.isBlank()) return raw
        return raw
            .replace(apiKeyPattern, "exnsk-[REDACTED]")
            .replace(hexSecretPattern, "[SECRET_REDACTED]")
            .replace(bearerPattern, "Authorization=[REDACTED]")
    }
}

object ExnessSymbolMapper {
    /**
     * Maps Side Candle symbols (e.g., XAUUSD, BTCUSDT, ETHUSDT, EURUSD) to the
     * actual Exness instrument code available on the connected account.
     */
    fun toExnessInstrument(rawSymbol: String, availableInstruments: List<String>): String {
        val cleaned = rawSymbol.trim().uppercase(Locale.US).replace("/", "").replace("-", "")
        if (cleaned.isEmpty()) return ""
        val normalized = when {
            cleaned.endsWith("USDT") -> cleaned.dropLast(1) // BTCUSDT -> BTCUSD
            else -> cleaned
        }
        if (availableInstruments.isEmpty()) return normalized

        availableInstruments.firstOrNull { it.equals(cleaned, ignoreCase = true) }?.let { return it }
        availableInstruments.firstOrNull { it.equals(normalized, ignoreCase = true) }?.let { return it }

        val base = normalized.replace(Regex("[MCZ]$"), "")
        val suffixPrefs = listOf("m", "c", "z", "")
        for (suf in suffixPrefs) {
            availableInstruments.firstOrNull { it.equals(base + suf, ignoreCase = true) }?.let { return it }
        }
        return availableInstruments.firstOrNull { it.uppercase(Locale.US).startsWith(base) } ?: normalized
    }

    fun normalizeUiBase(rawSymbol: String): String {
        val upper = rawSymbol.trim().uppercase(Locale.US).replace("/", "").replace("-", "")
        val noSuffix = if (upper.length > 6 && (upper.endsWith("M") || upper.endsWith("C") || upper.endsWith("Z"))) {
            upper.dropLast(1)
        } else {
            upper
        }
        return if (noSuffix.endsWith("USDT")) noSuffix.dropLast(1) else noSuffix
    }
}

object ExnessMarginCalculator {
    fun contractSizeFor(symbol: String): Double {
        val upper = symbol.trim().uppercase(Locale.US)
        return when {
            upper.startsWith("XAU") -> 100.0
            upper.startsWith("XAG") -> 5_000.0
            upper.startsWith("BTC") || upper.startsWith("ETH") || upper.startsWith("SOL") || upper.startsWith("XRP") -> 1.0
            upper.startsWith("US30") || upper.startsWith("USTEC") || upper.startsWith("US500") -> 1.0
            else -> 100_000.0
        }
    }

    /** Returns estimated margin in account currency, or null when real leverage/price is missing. */
    fun estimateMarginUsd(
        symbol: String,
        lotSize: Double,
        price: Double,
        leverageRaw: String
    ): Double? {
        val lev = leverageRaw.substringAfter(':').filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return null
        if (lev <= 0.0 || lotSize <= 0.0 || price <= 0.0) return null
        val contract = contractSizeFor(symbol)
        return (lotSize * contract * price) / lev
    }
}

/**
 * Pure mapper separating official Exness Trader API v1 snapshot entries into:
 * - Active open positions (`positions[]` with state != "closed")
 * - Active pending orders (`orders[]` with limit/stop types and non-terminal state)
 * - Active SL/TP protective orders (`orders[]` with `order_type == "sltp"` linked by `position_id`)
 */
object ExnessOrderMapper {
    private val TERMINAL_ORDER_STATES = setOf("filled", "cancelled", "canceled", "rejected", "expired", "closed")
    private val PENDING_ORDER_TYPES = setOf("limit", "stop", "stoplimit", "buy_limit", "sell_limit", "buy_stop", "sell_stop")

    fun isActiveOpenPosition(pos: ExnessPosition): Boolean {
        if (pos.positionId.isBlank()) return false
        return !pos.state.trim().equals("closed", ignoreCase = true)
    }

    fun filterActiveOpenPositions(positions: List<ExnessPosition>): List<ExnessPosition> =
        positions
            .filter(::isActiveOpenPosition)
            .distinctBy { it.positionId.trim() }

    fun isActiveSltpOrder(order: ExnessOrder): Boolean {
        if (order.positionId.isBlank()) return false
        val type = order.orderType.trim().lowercase(Locale.US)
        val state = order.state.trim().lowercase(Locale.US)
        return type == "sltp" && state !in TERMINAL_ORDER_STATES
    }

    fun filterActiveSltpOrders(orders: List<ExnessOrder>): List<ExnessOrder> =
        orders.filter(::isActiveSltpOrder)

    fun isActivePendingOrder(order: ExnessOrder): Boolean {
        if (order.orderId.isBlank()) return false
        val type = order.orderType.trim().lowercase(Locale.US)
        val state = order.state.trim().lowercase(Locale.US)
        return type in PENDING_ORDER_TYPES && state !in TERMINAL_ORDER_STATES
    }

    fun filterActivePendingOrders(orders: List<ExnessOrder>): List<ExnessOrder> =
        orders
            .filter(::isActivePendingOrder)
            .distinctBy { it.orderId.trim() }

    fun resolvePendingOrderTypeAndDirection(
        order: ExnessOrder
    ): Pair<com.sidecandle.app.broker.OrderExecutionType, String>? {
        val rawType = order.orderType.trim().lowercase(Locale.US)
        val rawSide = order.side.trim().uppercase(Locale.US)
        return when (rawType) {
            "buy_limit" -> com.sidecandle.app.broker.OrderExecutionType.BUY_LIMIT to "BUY"
            "sell_limit" -> com.sidecandle.app.broker.OrderExecutionType.SELL_LIMIT to "SELL"
            "buy_stop" -> com.sidecandle.app.broker.OrderExecutionType.BUY_STOP to "BUY"
            "sell_stop" -> com.sidecandle.app.broker.OrderExecutionType.SELL_STOP to "SELL"
            "limit" -> if (rawSide == "SELL") {
                com.sidecandle.app.broker.OrderExecutionType.SELL_LIMIT to "SELL"
            } else if (rawSide == "BUY") {
                com.sidecandle.app.broker.OrderExecutionType.BUY_LIMIT to "BUY"
            } else null
            "stop", "stoplimit" -> if (rawSide == "SELL") {
                com.sidecandle.app.broker.OrderExecutionType.SELL_STOP to "SELL"
            } else if (rawSide == "BUY") {
                com.sidecandle.app.broker.OrderExecutionType.BUY_STOP to "BUY"
            } else null
            else -> null
        }
    }

    fun toBrokerPendingOrders(
        orders: List<ExnessOrder>,
        fallbackTimestampMs: Long = System.currentTimeMillis()
    ): List<com.sidecandle.app.broker.BrokerPendingOrder> =
        filterActivePendingOrders(orders).mapNotNull { order ->
            val (execType, direction) = resolvePendingOrderTypeAndDirection(order) ?: return@mapNotNull null
            val symbol = com.sidecandle.app.broker.InstrumentSymbolResolver.stripBrokerSuffix(order.instrument)
                .ifBlank { order.instrument.trim().uppercase(Locale.US) }
            val volume = order.volume.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val price = order.price.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val sl = order.stopLossPrice.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            val tp = order.takeProfitPrice.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            val createdMs = parseIsoEpochMs(order.createTime) ?: fallbackTimestampMs
            com.sidecandle.app.broker.BrokerPendingOrder(
                orderId = order.orderId.trim(),
                idempotencyKey = "exness-ord-${order.orderId.trim()}",
                symbol = symbol,
                direction = direction,
                orderType = execType,
                lotSize = volume,
                entryPrice = price,
                stopLoss = sl,
                takeProfit = tp,
                origin = com.sidecandle.app.broker.TradeOrigin.MANUAL,
                strategyName = order.comment.ifBlank { "Exness Terminal" },
                status = order.state.ifBlank { "placed" }.uppercase(Locale.US),
                createdAtEpochMs = createdMs
            )
        }

    fun parseIsoEpochMs(raw: String?): Long? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned.equals("null", ignoreCase = true)) return null
        return runCatching { java.time.Instant.parse(cleaned).toEpochMilli() }
            .recoverCatching { java.time.OffsetDateTime.parse(cleaned).toInstant().toEpochMilli() }
            .getOrNull()
    }
}

