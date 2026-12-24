package com.sidecandle.app.cloud

import androidx.annotation.Keep

@Keep
data class TradeJournalEntry(
    val id: String = "",
    val userId: String = "",
    val tradeKey: String = "",
    val symbol: String = "",
    val direction: String = "BUY",
    val setupTags: List<String> = emptyList(),
    val disciplineTags: List<String> = emptyList(),
    val rating: Long = 0L,
    val notes: String = "",
    val createdAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null
) {
    val ratingInt: Int get() = rating.toInt().coerceIn(0, 5)
}

@Keep
data class TradeHistoryBackup(
    val id: String = "",
    val userId: String = "",
    val brokerOrderId: String = "",
    val symbol: String = "",
    val direction: String = "BUY",
    val lotSize: Double = 0.01,
    val entryPrice: Double = 0.0,
    val exitPrice: Double = 0.0,
    val realizedPnlUsd: Double = 0.0,
    val strategyName: String = "Manual Order",
    val openedAtEpochMs: Long = 0L,
    val closedAtEpochMs: Long = 0L,
    val createdAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null
)

@Keep
data class WatchlistPreference(
    val id: String = "",
    val userId: String = "",
    val favoriteSymbols: List<String> = emptyList(),
    val createdAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null
)

@Keep
data class TradingBotCloud(
    val id: String = "",
    val userId: String = "",
    val botId: String = "",
    val name: String = "",
    val description: String = "",
    val language: String = "PYTHON_MT5_BOT",
    val instrumentsCsv: String = "XAUUSD",
    val timeframe: String = "5m",
    val code: String = "",
    val executionMode: String = "PAPER_TRADING",
    val lotSize: Double = 0.05,
    val stopLossPoints: Double = 250.0,
    val takeProfitPoints: Double = 500.0,
    val requireStopLoss: Boolean = false,
    val maxOpenTrades: Long = 3L,
    val maxDailyLossUsd: Double = 250.0,
    val versionNumber: Long = 1L,
    val createdAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null
)

@Keep
data class BotVersionSnapshot(
    val id: String = "",
    val userId: String = "",
    val versionId: String = "",
    val botId: String = "",
    val versionNumber: Long = 1L,
    val botName: String = "",
    val language: String = "PYTHON_MT5_BOT",
    val code: String = "",
    val changeNote: String = "",
    val createdAtEpochMs: Long? = null
)

@Keep
data class BotRunSummary(
    val id: String = "",
    val userId: String = "",
    val runId: String = "",
    val botId: String = "",
    val botName: String = "",
    val mode: String = "BACKTEST",
    val symbol: String = "XAUUSD",
    val timeframe: String = "5m",
    val status: String = "COMPLETED",
    val totalTrades: Long = 0L,
    val netPnlUsd: Double = 0.0,
    val winRatePercent: Double = 0.0,
    val maxDrawdownPercent: Double = 0.0,
    val summaryNote: String = "",
    val createdAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long? = null
)

object JournalTagCatalog {
    val SETUP_TAGS = listOf(
        "Good Setup",
        "Side Candle",
        "Breakout",
        "Pullback",
        "Trend Continuation",
        "Reversal",
        "Support / Resistance",
        "Scalp",
        "News Volatility"
    )

    val DISCIPLINE_TAGS = listOf(
        "Good Setup",
        "Followed Plan",
        "FOMO",
        "Early Exit",
        "Moved SL",
        "Revenge Trade",
        "News Spike",
        "Good R:R",
        "Partial Profit"
    )

    val EMOTION_MISTAKE_TAGS = listOf(
        "Good Setup",
        "Followed Plan",
        "FOMO",
        "Early Exit",
        "Moved SL",
        "Revenge Trade",
        "News Spike"
    )
}

fun sanitizeDocumentKey(raw: String, fallbackPrefix: String = "doc"): String {
    val cleaned = raw.trim()
        .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        .take(120)
    return if (cleaned.isNotEmpty()) cleaned else "${fallbackPrefix}_${System.currentTimeMillis()}"
}
