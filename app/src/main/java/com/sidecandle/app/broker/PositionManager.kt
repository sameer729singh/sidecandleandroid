package com.sidecandle.app.broker

import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode

/**
 * PositionManager — manages open positions in Room persistence, marks them to market
 * from the existing chart price feed, and handles SL/TP modification and closing.
 */
class PositionManager(
    private val repository: SideCandleRepository
) {
    suspend fun getOpenPositions(): List<BrokerPositionEntity> =
        repository.getOpenBrokerPositionsSnapshot()

    suspend fun getClosedPositions(): List<BrokerPositionEntity> =
        repository.getClosedBrokerPositionsSnapshot()

    suspend fun getPositionById(positionId: Long): BrokerPositionEntity? =
        repository.getBrokerPositionById(positionId)

    suspend fun openPosition(
        orderId: String,
        idempotencyKey: String,
        symbol: String,
        direction: String,
        lotSize: Double,
        entryPrice: Double,
        currentPrice: Double,
        stopLoss: Double?,
        takeProfit: Double?,
        strategyName: String,
        brokerResponse: String,
        basketId: String? = null,
        origin: String = "MANUAL",
        magicNumber: Int = 0
    ): Long {
        val floating = ProfitLossCalculator.calculatePnlUsd(
            symbol = symbol,
            direction = direction,
            entryPrice = entryPrice,
            currentPrice = currentPrice,
            lotSize = lotSize
        )
        return repository.insertBrokerPosition(
            BrokerPositionEntity(
                brokerOrderId = orderId,
                idempotencyKey = idempotencyKey,
                symbol = InstrumentSymbolResolver.normalize(symbol),
                direction = direction.uppercase(),
                lotSize = lotSize,
                entryPrice = entryPrice,
                currentPrice = currentPrice,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                floatingPnlUsd = floating,
                strategyName = strategyName,
                executionMethod = BrokerExecutionMode.PAPER_SIMULATION.name,
                accountMode = AccountMode.DEMO.name,
                executionStatus = "OPEN",
                brokerResponse = brokerResponse,
                basketId = basketId,
                origin = origin,
                magicNumber = magicNumber
            )
        )
    }

    suspend fun attachToBasket(positionId: Long, basketId: String?, origin: String, magicNumber: Int) {
        repository.attachPositionToBasket(positionId, basketId, origin, magicNumber)
    }

    suspend fun updateMarkToMarket(position: BrokerPositionEntity, bid: Double, ask: Double): BrokerPositionEntity {
        val markPrice = if (position.direction.equals("BUY", ignoreCase = true)) bid else ask
        val floating = ProfitLossCalculator.calculatePnlUsd(
            symbol = position.symbol,
            direction = position.direction,
            entryPrice = position.entryPrice,
            currentPrice = markPrice,
            lotSize = position.lotSize
        )
        val updated = position.copy(
            currentPrice = markPrice,
            floatingPnlUsd = floating,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.updateBrokerPosition(updated)
        return updated
    }

    suspend fun updateSlTp(position: BrokerPositionEntity, newSl: Double?, newTp: Double?, note: String): BrokerPositionEntity {
        val updated = position.copy(
            stopLoss = newSl,
            takeProfit = newTp,
            executionStatus = "MODIFIED",
            brokerResponse = note,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.updateBrokerPosition(updated)
        return updated
    }

    suspend fun reducePositionVolume(position: BrokerPositionEntity, remainingLot: Double, note: String): BrokerPositionEntity {
        val floating = ProfitLossCalculator.calculatePnlUsd(
            symbol = position.symbol,
            direction = position.direction,
            entryPrice = position.entryPrice,
            currentPrice = position.currentPrice,
            lotSize = remainingLot
        )
        val updated = position.copy(
            lotSize = remainingLot,
            floatingPnlUsd = floating,
            executionStatus = "MODIFIED",
            brokerResponse = note,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.updateBrokerPosition(updated)
        return updated
    }

    suspend fun markPositionClosed(
        position: BrokerPositionEntity,
        exitPrice: Double,
        realizedPnlUsd: Double,
        note: String
    ): BrokerPositionEntity {
        val now = System.currentTimeMillis()
        val closed = position.copy(
            currentPrice = exitPrice,
            exitPrice = exitPrice,
            floatingPnlUsd = 0.0,
            realizedPnlUsd = realizedPnlUsd,
            executionStatus = "CLOSED",
            brokerResponse = note,
            closedAtEpochMs = now,
            updatedAtEpochMs = now
        )
        repository.updateBrokerPosition(closed)
        return closed
    }
}
