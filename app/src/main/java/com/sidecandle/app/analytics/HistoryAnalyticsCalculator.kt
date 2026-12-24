package com.sidecandle.app.analytics

import com.sidecandle.app.cloud.TradeHistoryBackup
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.TradeHistoryEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max

enum class EquityTimeframe(val label: String) {
    D1("1D"),
    W1("1W"),
    M1("1M"),
    ALL("ALL")
}

data class NormalizedClosedTrade(
    val key: String,
    val symbol: String,
    val strategyName: String,
    val direction: String,
    val realizedPnlUsd: Double,
    val riskUsd: Double?,
    val closedAtEpochMs: Long
)

data class EquityCurvePoint(
    val timestampEpochMs: Long,
    val equityUsd: Double,
    val cumulativePnlUsd: Double,
    val drawdownPercent: Double,
    val tradeSymbol: String? = null
)

data class StrategyBreakdownStat(
    val strategyName: String,
    val totalTrades: Int,
    val wins: Int,
    val losses: Int,
    val winRatePercent: Double,
    val netPnlUsd: Double,
    val profitFactor: Double,
    val isUnderperforming: Boolean
)

data class SymbolBreakdownStat(
    val symbol: String,
    val totalTrades: Int,
    val wins: Int,
    val winRatePercent: Double,
    val netPnlUsd: Double,
    val profitFactor: Double
)

data class PortfolioAnalyticsSummary(
    val points: List<EquityCurvePoint>,
    val totalTrades: Int,
    val netPnlUsd: Double,
    val profitFactor: Double,
    val maxDrawdownPercent: Double,
    val avgRiskReward: Double?,
    val strategyStats: List<StrategyBreakdownStat>,
    val symbolStats: List<SymbolBreakdownStat>,
    val startEquityUsd: Double,
    val endEquityUsd: Double
)

object HistoryAnalyticsCalculator {

    fun normalizeTrades(
        closedPositions: List<BrokerPositionEntity>,
        cloudBackups: List<TradeHistoryBackup>,
        legacyTrades: List<TradeHistoryEntity>,
        keyProvider: (BrokerPositionEntity) -> String,
        backupKeyProvider: (TradeHistoryBackup) -> String
    ): List<NormalizedClosedTrade> {
        val localKeys = HashSet<String>(closedPositions.size * 2)
        val result = ArrayList<NormalizedClosedTrade>(
            closedPositions.size + cloudBackups.size + legacyTrades.size
        )

        for (pos in closedPositions) {
            val k = keyProvider(pos)
            localKeys.add(k)
            val pnl = pos.realizedPnlUsd ?: continue
            val estimatedRisk = estimateRiskUsd(
                symbol = pos.symbol,
                entryPrice = pos.entryPrice,
                stopLoss = pos.stopLoss,
                lotSize = pos.lotSize
            )
            result.add(
                NormalizedClosedTrade(
                    key = k,
                    symbol = pos.symbol.ifBlank { "UNKNOWN" }.uppercase(),
                    strategyName = normalizeStrategyName(pos.strategyName),
                    direction = pos.direction.uppercase(),
                    realizedPnlUsd = pnl,
                    riskUsd = estimatedRisk,
                    closedAtEpochMs = pos.closedAtEpochMs ?: pos.updatedAtEpochMs
                )
            )
        }

        for (backup in cloudBackups) {
            val k = backupKeyProvider(backup)
            if (k in localKeys) continue
            result.add(
                NormalizedClosedTrade(
                    key = k,
                    symbol = backup.symbol.ifBlank { "UNKNOWN" }.uppercase(),
                    strategyName = normalizeStrategyName(backup.strategyName),
                    direction = backup.direction.uppercase(),
                    realizedPnlUsd = backup.realizedPnlUsd,
                    riskUsd = null,
                    closedAtEpochMs = if (backup.closedAtEpochMs > 0L) backup.closedAtEpochMs else System.currentTimeMillis()
                )
            )
        }

        if (result.isEmpty() && legacyTrades.isNotEmpty()) {
            for (tr in legacyTrades) {
                val pnl = tr.profitLossUsd ?: continue
                result.add(
                    NormalizedClosedTrade(
                        key = "legacy_${tr.id}",
                        symbol = tr.symbol.ifBlank { "UNKNOWN" }.uppercase(),
                        strategyName = normalizeStrategyName(tr.strategyName),
                        direction = tr.direction.uppercase(),
                        realizedPnlUsd = pnl,
                        riskUsd = null,
                        closedAtEpochMs = tr.executedAtEpochMs
                    )
                )
            }
        }

        result.sortBy { it.closedAtEpochMs }
        return result
    }

    fun normalizeStrategyName(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.isEmpty() -> "Manual Trades"
            trimmed.equals("MANUAL", ignoreCase = true) -> "Manual Trades"
            trimmed.equals("Manual Order", ignoreCase = true) -> "Manual Trades"
            trimmed.contains("Manual", ignoreCase = true) -> "Manual Trades"
            else -> trimmed
        }
    }

    fun compute(
        allTrades: List<NormalizedClosedTrade>,
        timeframe: EquityTimeframe,
        currentEquityUsd: Double,
        zone: ZoneId = ZoneId.systemDefault()
    ): PortfolioAnalyticsSummary {
        val cutoffEpochMs = when (timeframe) {
            EquityTimeframe.D1 -> LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            EquityTimeframe.W1 -> LocalDate.now(zone).minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
            EquityTimeframe.M1 -> LocalDate.now(zone).minusDays(30).atStartOfDay(zone).toInstant().toEpochMilli()
            EquityTimeframe.ALL -> Long.MIN_VALUE
        }

        val filtered = allTrades.filter { it.closedAtEpochMs >= cutoffEpochMs }
        val totalPeriodPnl = filtered.sumOf { it.realizedPnlUsd }
        val startEquity = (currentEquityUsd - totalPeriodPnl).coerceAtLeast(100.0)

        var runningEquity = startEquity
        var peakEquity = startEquity
        var maxDrawdownPct = 0.0
        var grossProfit = 0.0
        var grossLoss = 0.0
        val rrSamples = ArrayList<Double>()
        val points = ArrayList<EquityCurvePoint>(filtered.size + 1)

        val anchorTime = filtered.firstOrNull()?.closedAtEpochMs?.minus(60_000L)
            ?: Instant.now().toEpochMilli()
        points.add(
            EquityCurvePoint(
                timestampEpochMs = anchorTime,
                equityUsd = startEquity,
                cumulativePnlUsd = 0.0,
                drawdownPercent = 0.0,
                tradeSymbol = null
            )
        )

        var cumulativePnl = 0.0
        for (trade in filtered) {
            cumulativePnl += trade.realizedPnlUsd
            runningEquity = startEquity + cumulativePnl
            if (runningEquity > peakEquity) peakEquity = runningEquity
            val ddPct = if (peakEquity > 0.0) {
                ((peakEquity - runningEquity) / peakEquity * 100.0).coerceAtLeast(0.0)
            } else 0.0
            maxDrawdownPct = max(maxDrawdownPct, ddPct)

            if (trade.realizedPnlUsd > 0.0) {
                grossProfit += trade.realizedPnlUsd
            } else if (trade.realizedPnlUsd < 0.0) {
                grossLoss += abs(trade.realizedPnlUsd)
            }

            if (trade.riskUsd != null && trade.riskUsd > 0.01 && trade.realizedPnlUsd > 0.0) {
                rrSamples.add((trade.realizedPnlUsd / trade.riskUsd).coerceIn(0.1, 20.0))
            }

            points.add(
                EquityCurvePoint(
                    timestampEpochMs = trade.closedAtEpochMs,
                    equityUsd = runningEquity,
                    cumulativePnlUsd = cumulativePnl,
                    drawdownPercent = ddPct,
                    tradeSymbol = trade.symbol
                )
            )
        }

        val profitFactor = when {
            grossLoss > 0.0001 -> (grossProfit / grossLoss).coerceAtMost(99.9)
            grossProfit > 0.0 -> 99.9
            else -> 0.0
        }

        val avgWin = filtered.filter { it.realizedPnlUsd > 0.0 }.map { it.realizedPnlUsd }.average().takeIf { !it.isNaN() }
        val avgLoss = filtered.filter { it.realizedPnlUsd < 0.0 }.map { abs(it.realizedPnlUsd) }.average().takeIf { !it.isNaN() }
        val avgRr = when {
            rrSamples.isNotEmpty() -> rrSamples.average()
            avgWin != null && avgLoss != null && avgLoss > 0.001 -> (avgWin / avgLoss).coerceIn(0.05, 25.0)
            else -> null
        }

        val strategyStats = filtered
            .groupBy { it.strategyName }
            .map { (name, items) ->
                val wins = items.count { it.realizedPnlUsd > 0.0 }
                val losses = items.count { it.realizedPnlUsd < 0.0 }
                val gp = items.filter { it.realizedPnlUsd > 0.0 }.sumOf { it.realizedPnlUsd }
                val gl = items.filter { it.realizedPnlUsd < 0.0 }.sumOf { abs(it.realizedPnlUsd) }
                val net = items.sumOf { it.realizedPnlUsd }
                val wr = if (items.isNotEmpty()) wins * 100.0 / items.size else 0.0
                val pf = when {
                    gl > 0.0001 -> (gp / gl).coerceAtMost(99.9)
                    gp > 0.0 -> 99.9
                    else -> 0.0
                }
                val underperforming = items.size >= 2 && (net < 0.0 || wr < 45.0)
                StrategyBreakdownStat(
                    strategyName = name,
                    totalTrades = items.size,
                    wins = wins,
                    losses = losses,
                    winRatePercent = wr,
                    netPnlUsd = net,
                    profitFactor = pf,
                    isUnderperforming = underperforming
                )
            }
            .sortedByDescending { it.netPnlUsd }

        val symbolStats = filtered
            .groupBy { it.symbol }
            .map { (sym, items) ->
                val wins = items.count { it.realizedPnlUsd > 0.0 }
                val gp = items.filter { it.realizedPnlUsd > 0.0 }.sumOf { it.realizedPnlUsd }
                val gl = items.filter { it.realizedPnlUsd < 0.0 }.sumOf { abs(it.realizedPnlUsd) }
                val pf = when {
                    gl > 0.0001 -> (gp / gl).coerceAtMost(99.9)
                    gp > 0.0 -> 99.9
                    else -> 0.0
                }
                SymbolBreakdownStat(
                    symbol = sym,
                    totalTrades = items.size,
                    wins = wins,
                    winRatePercent = if (items.isNotEmpty()) wins * 100.0 / items.size else 0.0,
                    netPnlUsd = items.sumOf { it.realizedPnlUsd },
                    profitFactor = pf
                )
            }
            .sortedByDescending { it.totalTrades }

        return PortfolioAnalyticsSummary(
            points = points,
            totalTrades = filtered.size,
            netPnlUsd = cumulativePnl,
            profitFactor = profitFactor,
            maxDrawdownPercent = maxDrawdownPct,
            avgRiskReward = avgRr,
            strategyStats = strategyStats,
            symbolStats = symbolStats,
            startEquityUsd = startEquity,
            endEquityUsd = runningEquity
        )
    }

    private fun estimateRiskUsd(
        symbol: String,
        entryPrice: Double,
        stopLoss: Double?,
        lotSize: Double
    ): Double? {
        if (stopLoss == null || stopLoss <= 0.0 || entryPrice <= 0.0 || lotSize <= 0.0) return null
        val diff = abs(entryPrice - stopLoss)
        if (diff <= 0.0) return null
        val contractSize = when {
            symbol.contains("XAU", ignoreCase = true) -> 100.0
            symbol.contains("XAG", ignoreCase = true) -> 5000.0
            symbol.contains("BTC", ignoreCase = true) -> 1.0
            symbol.contains("ETH", ignoreCase = true) -> 1.0
            symbol.contains("SOL", ignoreCase = true) -> 1.0
            else -> 100_000.0
        }
        return diff * lotSize * contractSize
    }
}
