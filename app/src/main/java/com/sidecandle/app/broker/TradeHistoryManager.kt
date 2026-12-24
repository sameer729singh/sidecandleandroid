package com.sidecandle.app.broker

import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.TradeHistoryEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.TradingTerminal
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * TradeHistoryManager — persists closed trades to Room trade_history and computes
 * daily trade count and daily realized loss for risk guards.
 */
class TradeHistoryManager(
    private val repository: SideCandleRepository
) {
    suspend fun recordClosedTrade(
        position: BrokerPositionEntity,
        closedLotSize: Double,
        exitPrice: Double,
        realizedPnlUsd: Double
    ) {
        repository.insertTrade(
            TradeHistoryEntity(
                symbol = position.symbol,
                direction = position.direction,
                entryPrice = position.entryPrice,
                exitPrice = exitPrice,
                lotSize = closedLotSize,
                stopLoss = position.stopLoss,
                takeProfit = position.takeProfit,
                strategyName = position.strategyName,
                terminal = TradingTerminal.SIDE_CANDLE.name,
                accountMode = AccountMode.DEMO.name,
                executedAtEpochMs = System.currentTimeMillis(),
                profitLossUsd = realizedPnlUsd,
                status = "CLOSED"
            )
        )
    }

    suspend fun todayTradeStats(): Pair<Int, Double> {
        val startOfUtcDayMs = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val closed = repository.getClosedBrokerPositionsSnapshot()
            .filter { (it.closedAtEpochMs ?: it.updatedAtEpochMs) >= startOfUtcDayMs }
        val openToday = repository.getOpenBrokerPositionsSnapshot()
            .filter { it.openedAtEpochMs >= startOfUtcDayMs }
        val loss = closed.sumOf { pos ->
            val pnl = pos.realizedPnlUsd ?: 0.0
            if (pnl < 0.0) -pnl else 0.0
        }
        return (closed.size + openToday.size) to loss
    }
}
