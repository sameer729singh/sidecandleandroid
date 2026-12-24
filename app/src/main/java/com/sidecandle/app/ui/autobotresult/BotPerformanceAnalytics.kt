package com.sidecandle.app.ui.autobotresult

import java.util.Locale
import kotlin.math.abs

/**
 * Single point along an equity curve built from bot trades.
 */
data class EquityCurvePoint(
    val tradeIndex: Int,
    val label: String,
    val symbol: String,
    val tradePnlUsd: Double,
    val cumulativeEquityUsd: Double,
    val drawdownPct: Double
)

/**
 * Institutional-grade performance analytics computed purely from executed bot trades.
 */
data class BotPerformanceMetrics(
    val startingEquityUsd: Double,
    val endingEquityUsd: Double,
    val netProfitLossUsd: Double,
    val totalTrades: Int,
    val wins: Int,
    val losses: Int,
    val winRatePercent: Double,
    val profitFactor: Double,
    val maxDrawdownUsd: Double,
    val maxDrawdownPercent: Double,
    val expectancyUsd: Double,
    val avgWinUsd: Double,
    val avgLossUsd: Double,
    val bestTradeUsd: Double,
    val worstTradeUsd: Double,
    val currentStreakLabel: String,
    val points: List<EquityCurvePoint>
) {
    val profitFactorDisplay: String
        get() = when {
            totalTrades == 0 -> "—"
            profitFactor.isInfinite() -> "∞"
            else -> String.format(Locale.US, "%.2f", profitFactor)
        }
}

/**
 * Pure-JVM analytics calculator for equity curves, drawdown, profit factor, expectancy, and streaks.
 */
object BotPerformanceAnalytics {

    fun compute(
        trades: List<Trade>,
        startingBalanceUsd: Double = 10_000.0,
        newestFirst: Boolean = true
    ): BotPerformanceMetrics {
        val baseEquity = startingBalanceUsd.coerceAtLeast(1.0)
        if (trades.isEmpty()) {
            return BotPerformanceMetrics(
                startingEquityUsd = baseEquity,
                endingEquityUsd = baseEquity,
                netProfitLossUsd = 0.0,
                totalTrades = 0,
                wins = 0,
                losses = 0,
                winRatePercent = 0.0,
                profitFactor = 0.0,
                maxDrawdownUsd = 0.0,
                maxDrawdownPercent = 0.0,
                expectancyUsd = 0.0,
                avgWinUsd = 0.0,
                avgLossUsd = 0.0,
                bestTradeUsd = 0.0,
                worstTradeUsd = 0.0,
                currentStreakLabel = "—",
                points = listOf(
                    EquityCurvePoint(
                        tradeIndex = 0,
                        label = "Start",
                        symbol = "",
                        tradePnlUsd = 0.0,
                        cumulativeEquityUsd = baseEquity,
                        drawdownPct = 0.0
                    )
                )
            )
        }

        val ordered = if (newestFirst) trades.asReversed() else trades
        val points = ArrayList<EquityCurvePoint>(ordered.size + 1)
        points += EquityCurvePoint(
            tradeIndex = 0,
            label = "Start",
            symbol = "",
            tradePnlUsd = 0.0,
            cumulativeEquityUsd = baseEquity,
            drawdownPct = 0.0
        )

        var equity = baseEquity
        var peakEquity = baseEquity
        var maxDdUsd = 0.0
        var maxDdPct = 0.0
        var grossProfit = 0.0
        var grossLoss = 0.0
        var wins = 0
        var losses = 0
        var bestTrade = Double.NEGATIVE_INFINITY
        var worstTrade = Double.POSITIVE_INFINITY

        ordered.forEachIndexed { idx, trade ->
            val pnl = trade.profitLossUsd
            equity += pnl
            if (equity > peakEquity) {
                peakEquity = equity
            }
            val ddUsd = (peakEquity - equity).coerceAtLeast(0.0)
            val ddPct = if (peakEquity > 0.0) (ddUsd / peakEquity) * 100.0 else 0.0
            if (ddUsd > maxDdUsd) maxDdUsd = ddUsd
            if (ddPct > maxDdPct) maxDdPct = ddPct

            if (pnl > 0.0) {
                wins++
                grossProfit += pnl
            } else if (pnl < 0.0) {
                losses++
                grossLoss += abs(pnl)
            }
            if (pnl > bestTrade) bestTrade = pnl
            if (pnl < worstTrade) worstTrade = pnl

            points += EquityCurvePoint(
                tradeIndex = idx + 1,
                label = trade.timestampLabel,
                symbol = trade.symbol,
                tradePnlUsd = pnl,
                cumulativeEquityUsd = equity,
                drawdownPct = ddPct
            )
        }

        val totalTrades = ordered.size
        val netPnl = equity - baseEquity
        val winRatePct = (wins.toDouble() / totalTrades) * 100.0
        val profitFactor = when {
            grossLoss > 0.0 -> grossProfit / grossLoss
            grossProfit > 0.0 -> Double.POSITIVE_INFINITY
            else -> 0.0
        }
        val avgWin = if (wins > 0) grossProfit / wins else 0.0
        val avgLoss = if (losses > 0) grossLoss / losses else 0.0
        val expectancy = netPnl / totalTrades

        val streakLabel = computeCurrentStreakLabel(ordered)

        return BotPerformanceMetrics(
            startingEquityUsd = baseEquity,
            endingEquityUsd = equity,
            netProfitLossUsd = netPnl,
            totalTrades = totalTrades,
            wins = wins,
            losses = losses,
            winRatePercent = winRatePct,
            profitFactor = profitFactor,
            maxDrawdownUsd = maxDdUsd,
            maxDrawdownPercent = maxDdPct,
            expectancyUsd = expectancy,
            avgWinUsd = avgWin,
            avgLossUsd = avgLoss,
            bestTradeUsd = if (bestTrade.isFinite()) bestTrade else 0.0,
            worstTradeUsd = if (worstTrade.isFinite()) worstTrade else 0.0,
            currentStreakLabel = streakLabel,
            points = points
        )
    }

    fun computePortfolio(
        bots: List<Bot>,
        startingBalanceUsd: Double = 10_000.0
    ): BotPerformanceMetrics {
        if (bots.isEmpty()) return compute(emptyList(), startingBalanceUsd)
        // Interleave trades chronologically across bots (each bot stores newest-first)
        val reversedLists = bots.map { it.trades.asReversed() }.filter { it.isNotEmpty() }
        if (reversedLists.isEmpty()) return compute(emptyList(), startingBalanceUsd)
        val maxLen = reversedLists.maxOf { it.size }
        val combined = ArrayList<Trade>(reversedLists.sumOf { it.size })
        for (i in 0 until maxLen) {
            for (list in reversedLists) {
                if (i < list.size) combined += list[i]
            }
        }
        return compute(combined, startingBalanceUsd = startingBalanceUsd, newestFirst = false)
    }

    private fun computeCurrentStreakLabel(chronologicalTrades: List<Trade>): String {
        val lastNonFlat = chronologicalTrades.lastOrNull { it.profitLossUsd != 0.0 } ?: return "—"
        val isWinStreak = lastNonFlat.profitLossUsd > 0.0
        var count = 0
        for (i in chronologicalTrades.lastIndex downTo 0) {
            val pnl = chronologicalTrades[i].profitLossUsd
            if (pnl == 0.0) continue
            if ((pnl > 0.0) == isWinStreak) {
                count++
            } else {
                break
            }
        }
        return if (count <= 0) "—" else "${count}${if (isWinStreak) "W" else "L"}"
    }
}
