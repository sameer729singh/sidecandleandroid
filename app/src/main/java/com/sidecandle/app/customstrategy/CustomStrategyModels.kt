package com.sidecandle.app.customstrategy

import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.RecordedCandleEntity
import java.util.Locale

enum class StrategyLanguage(val displayName: String, val shortBadge: String, val fileExtension: String) {
    PYTHON_MT5_BOT("Python MT5 Bot Class", "MT5 BOT", "py"),
    PYTHON_API("Python-Style Strategy API", "PYTHON API", "py"),
    PINE_COMPAT("Pine Script v5 Compat", "PINE v5", "pine");

    companion object {
        fun fromRaw(raw: String): StrategyLanguage =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(PYTHON_MT5_BOT)
    }
}

enum class StrategyExecutionMode(val label: String, val badge: String, val description: String) {
    ALERT_ONLY(
        label = "Alert Only",
        badge = "ALERT ONLY",
        description = "Evaluates market conditions and fires full-screen/voice alerts without placing orders."
    ),
    PAPER_TRADING(
        label = "Paper Trading",
        badge = "PAPER",
        description = "Simulates virtual fills with configured SL/TP and tracks paper P/L without touching any real broker."
    ),
    LIVE_TRADING(
        label = "Live Trading",
        badge = "LIVE",
        description = "Requires explicit user confirmation, broker authorization, and Risk Manager approval before any order."
    );

    companion object {
        fun fromRaw(raw: String): StrategyExecutionMode =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(PAPER_TRADING)
    }
}

enum class CustomStrategyRuntimeStatus(val label: String) {
    IDLE("Idle"),
    RUNNING("Running"),
    PAUSED("Paused"),
    STOPPED("Stopped"),
    AUTO_STOPPED("Auto-Stopped"),
    ERROR("Error");

    companion object {
        fun fromRaw(raw: String): CustomStrategyRuntimeStatus =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(IDLE)
    }
}

enum class DiagnosticSeverity {
    ERROR,
    WARNING
}

data class CodeDiagnostic(
    val line: Int,
    val column: Int = 1,
    val severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
    val code: String = "SYNTAX",
    val message: String
)

data class StrategyValidationResult(
    val isValid: Boolean,
    val language: StrategyLanguage,
    val diagnostics: List<CodeDiagnostic> = emptyList(),
    val summary: String,
    val effectivePythonCode: String? = null
) {
    val errorCount: Int get() = diagnostics.count { it.severity == DiagnosticSeverity.ERROR }
    val warningCount: Int get() = diagnostics.count { it.severity == DiagnosticSeverity.WARNING }
}

data class OhlcvCandle(
    val timestampMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0
)

fun RecordedCandleEntity.toOhlcv(): OhlcvCandle = OhlcvCandle(
    timestampMs = openTimeEpochMs,
    open = open,
    high = high,
    low = low,
    close = close,
    volume = volume
)

data class SandboxExecutionLimits(
    val maxInstructions: Int = 50_000,
    val maxRecursionDepth: Int = 16,
    val maxCollectionSize: Int = 2_048,
    val maxMemoryUnits: Int = 100_000,
    val timeoutMs: Long = 1_500L
)

data class StrategySignalOutput(
    val signal: String, // "BUY", "SELL", "WAIT"
    val reason: String,
    val marketCondition: String = "Neutral",
    val checking: String = "Evaluating configured indicator conditions",
    val nextStep: String = "Wait for next confirmed candle",
    val suggestedStopLoss: Double? = null,
    val suggestedTakeProfit: Double? = null,
    val instructionsExecuted: Int = 0,
    val durationMs: Long = 0L
)

data class SandboxExecutionResult(
    val success: Boolean,
    val output: StrategySignalOutput? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val diagnostics: List<CodeDiagnostic> = emptyList(),
    val instructionsExecuted: Int = 0,
    val durationMs: Long = 0L,
    val autoStopRecommended: Boolean = false
)

data class BacktestTradeRecord(
    val barIndex: Int,
    val entryTimeMs: Long,
    val exitTimeMs: Long,
    val direction: String, // "BUY" or "SELL"
    val entryPrice: Double,
    val exitPrice: Double,
    val profitLoss: Double,
    val reason: String,
    val exitReason: String
)

data class BacktestResult(
    val strategyName: String,
    val symbol: String,
    val timeframe: String,
    val datasetLabel: String,
    val barsEvaluated: Int,
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val winRatePercent: Double,
    val netProfitLoss: Double,
    val maxDrawdownPercent: Double,
    val profitFactor: Double,
    val trades: List<BacktestTradeRecord>,
    val equityCurve: List<Double>,
    val warnings: List<String> = emptyList(),
    val errorMessage: String? = null
)

data class CustomStrategyTemplate(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val language: StrategyLanguage,
    val recommendedInstruments: List<String>,
    val recommendedTimeframe: String,
    val indicatorsUsed: List<String>,
    val code: String
)

data class DatasetSummary(
    val datasetLabel: String,
    val symbol: String,
    val timeframe: String,
    val source: String,
    val candleCount: Int,
    val firstTimestampMs: Long,
    val lastTimestampMs: Long
)

// ==================== MT5 Bot Code Runner Runtime Models ====================

enum class BotLifecycleEvent {
    ON_INIT,
    ON_TICK,
    ON_BAR,
    ON_STOP;

    companion object {
        fun fromRaw(raw: String): BotLifecycleEvent =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(ON_BAR)
    }
}

data class BotTickSnapshot(
    val symbol: String,
    val bid: Double,
    val ask: Double,
    val last: Double,
    val spreadPoints: Double,
    val timestampMs: Long
)

data class BotAccountSnapshot(
    val balance: Double = 10_000.0,
    val equity: Double = 10_000.0,
    val margin: Double = 0.0,
    val freeMargin: Double = 10_000.0,
    val floatingPnl: Double = 0.0
)

data class BotPositionSnapshot(
    val id: String,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val lotSize: Double,
    val entryPrice: Double,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val floatingPnl: Double = 0.0
)

data class BotOrderSnapshot(
    val id: String,
    val symbol: String,
    val orderType: String,
    val lotSize: Double,
    val entryPrice: Double,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null
)

enum class BotOrderActionType {
    BUY,
    SELL,
    CLOSE,
    CLOSE_ALL;

    companion object {
        fun fromRaw(raw: String): BotOrderActionType =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(BUY)
    }
}

data class BotOrderAction(
    val type: BotOrderActionType,
    val symbol: String,
    val lot: Double = 0.01,
    val sl: Double? = null,
    val tp: Double? = null,
    val positionId: String? = null,
    val comment: String = ""
)

data class BotLogLine(
    val level: String = "INFO", // "INFO", "WARN", "ERROR", "TRADE", "RISK"
    val message: String,
    val line: Int? = null
)

data class BotExecutionContext(
    val symbol: String,
    val timeframe: String,
    val candles: List<OhlcvCandle>,
    val tick: BotTickSnapshot? = null,
    val account: BotAccountSnapshot = BotAccountSnapshot(),
    val positions: List<BotPositionSnapshot> = emptyList(),
    val orders: List<BotOrderSnapshot> = emptyList(),
    val stateMap: Map<String, String> = emptyMap(),
    val paramsMap: Map<String, String> = emptyMap()
)

data class BotExecutionResult(
    val success: Boolean,
    val actions: List<BotOrderAction> = emptyList(),
    val logs: List<BotLogLine> = emptyList(),
    val updatedStateMap: Map<String, String> = emptyMap(),
    val updatedParamsMap: Map<String, String> = emptyMap(),
    val errorCode: String? = null,
    val errorLine: Int? = null,
    val errorMessage: String? = null,
    val diagnostics: List<CodeDiagnostic> = emptyList(),
    val instructionsExecuted: Int = 0,
    val durationMs: Long = 0L,
    val autoStopRecommended: Boolean = false
)

object StrategyDefaults {
    val AVAILABLE_INSTRUMENTS = listOf(
        "XAUUSD", "EURUSD", "GBPUSD", "USDJPY", "BTCUSD", "ETHUSD", "US30", "NAS100", "SPX500", "USOIL", "NIFTY", "RELIANCE"
    )
    val AVAILABLE_TIMEFRAMES = listOf("1m", "5m", "15m", "30m", "1h", "4h")

    fun parseInstruments(csv: String): List<String> =
        csv.split(",")
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .distinct()

    fun timeframeDurationMs(timeframe: String): Long = when (timeframe.trim().lowercase(Locale.US)) {
        "1m", "m1" -> 60_000L
        "5m", "m5" -> 300_000L
        "15m", "m15" -> 900_000L
        "30m", "m30" -> 1_800_000L
        "1h", "h1", "60m" -> 3_600_000L
        "4h", "h4", "240m" -> 14_400_000L
        else -> 300_000L
    }

    fun normalizeTimeframe(raw: String?): String = when (raw?.trim()?.lowercase(Locale.US)) {
        "1", "1m", "m1" -> "1m"
        "5", "5m", "m5" -> "5m"
        "15", "15m", "m15" -> "15m"
        "30", "30m", "m30" -> "30m"
        "60", "1h", "h1" -> "1h"
        "240", "4h", "h4" -> "4h"
        else -> raw?.trim()?.lowercase(Locale.US) ?: "5m"
    }

    fun matchesChart(strategy: CustomStrategyEntity, symbol: String, timeframe: String): Boolean {
        val normSym = symbol.uppercase(Locale.US).replace("/", "").replace("-", "").trim()
        val instruments = parseInstruments(strategy.instrumentsCsv).map {
            it.replace("/", "").replace("-", "")
        }
        val symMatch = instruments.any { it == normSym }
        val tfMatch = normalizeTimeframe(strategy.timeframe) == normalizeTimeframe(timeframe)
        return symMatch && tfMatch
    }
}
