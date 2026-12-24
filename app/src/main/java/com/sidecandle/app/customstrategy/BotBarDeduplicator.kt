package com.sidecandle.app.customstrategy

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe per-bot closed-candle deduplicator.
 * Guarantees each (botId, symbol, timeframe) evaluates any closed candle openTimeMs at most once
 * even when dispatched from both the always-on candle-close bus and chart monitoring engine.
 */
class BotBarDeduplicator {
    private val lastEvaluatedBarMsByBotKey = ConcurrentHashMap<String, Long>()

    fun claim(
        strategyId: Long,
        symbol: String,
        timeframe: String,
        barOpenTimeMs: Long
    ): Boolean {
        val key = "$strategyId|${symbol.trim().uppercase(Locale.US)}|${StrategyDefaults.normalizeTimeframe(timeframe)}"
        var claimed = false
        lastEvaluatedBarMsByBotKey.compute(key) { _, prev ->
            if (prev != null && prev >= barOpenTimeMs) {
                prev
            } else {
                claimed = true
                barOpenTimeMs
            }
        }
        return claimed
    }

    fun clearForBot(strategyId: Long) {
        val prefix = "$strategyId|"
        lastEvaluatedBarMsByBotKey.keys.removeIf { it.startsWith(prefix) }
    }
}
