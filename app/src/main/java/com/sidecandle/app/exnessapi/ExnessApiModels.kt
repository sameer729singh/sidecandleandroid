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

data class ExnessAccountState(
    val balance: String = "0.00",
    val equity: String = "0.00",
    val usedMargin: String = "0.00",
    val unrealizedPnl: String = "0.00"
) {
    val balanceDouble: Double get() = balance.toDoubleOrNull() ?: 0.0
    val equityDouble: Double get() = equity.toDoubleOrNull() ?: 0.0
    val usedMarginDouble: Double get() = usedMargin.toDoubleOrNull() ?: 0.0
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
    val comment: String = ""
)

data class ExnessOrder(
    val orderId: String,
    val instrument: String = "",
    val orderType: String = "",
    val side: String = "",
    val volume: String = "",
    val price: String = "",
    val state: String = ""
)

data class ExnessDealItem(
    val dealId: String,
    val instrument: String = "",
    val side: String = "",
    val volume: String = "",
    val price: String = "",
    val profit: String = "0.00",
    val time: String = ""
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
    val diagnostics: ExnessDiagnostics? = null,
    val dailyTrades: Int = 0,
    val dailyLossUsd: Double = 0.0,
    val latencyMs: Int = 0,
    val lastSyncMs: Long = 0L,
    val statusBanner: String = "Enter your deployed FastAPI HTTPS URL and tap Connect Account.",
    val statusIsError: Boolean = false,
    val history: List<ExnessApiHistoryEntry> = emptyList()
)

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
