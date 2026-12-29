package com.sidecandle.app.marketdata

import com.sidecandle.app.customstrategy.StrategyDefaults
import com.sidecandle.app.db.CustomStrategyEntity
import java.util.Locale

data class BackgroundBotStreamTarget(
    val symbol: String,
    val timeframe: ChartTimeframe
) {
    val key: String get() = "${symbol.uppercase(Locale.US)}|${timeframe.code}"
}

/**
 * Pure resolver that computes which extra (symbol, timeframe) feeds must run concurrently in the
 * background for manually started bots whose series differs from the currently displayed chart.
 */
object BotMultiStreamResolver {

    fun resolveExtraTargets(
        strategies: List<CustomStrategyEntity>,
        primaryChartSymbol: String,
        primaryChartTimeframe: ChartTimeframe
    ): List<BackgroundBotStreamTarget> {
        val primarySym = primaryChartSymbol.trim().uppercase(Locale.US)
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<BackgroundBotStreamTarget>()

        strategies
            .filter { it.isEnabled && !it.isPaused }
            .forEach { bot ->
                val tf = ChartTimeframe.fromCode(bot.timeframe)
                val symbols = StrategyDefaults.parseInstruments(bot.instrumentsCsv)
                    .ifEmpty { listOf("XAUUSD") }
                for (rawSym in symbols) {
                    val sym = rawSym.trim().uppercase(Locale.US)
                    if (sym.isBlank()) continue
                    if (com.sidecandle.app.broker.InstrumentSymbolResolver.isSameInstrument(sym, primarySym) &&
                        tf == primaryChartTimeframe
                    ) {
                        continue
                    }
                    val target = BackgroundBotStreamTarget(sym, tf)
                    if (seen.add(target.key)) {
                        result += target
                    }
                }
            }
        return result
    }
}
