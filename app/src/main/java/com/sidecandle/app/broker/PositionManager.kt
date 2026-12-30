package com.sidecandle.app.broker

import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.exnessapi.ExnessDealItem
import com.sidecandle.app.exnessapi.ExnessPosition
import kotlin.math.abs

/**
 * PositionManager — manages open positions in Room persistence, marks them to market
 * from the existing chart price feed, reconciles externally closed Exness trades,
 * and handles SL/TP modification and closing.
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
                executionMethod = BrokerExecutionMode.EXNESS_API.name,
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

    /**
     * Reconciles Room open Exness positions against a verified snapshot from the Exness broker.
     * - Marks any trade missing from [exnessOpenPositions] (e.g., closed on Exness website or SL/TP hit)
     *   as CLOSED using matching deal history when available.
     * - Syncs external volume/SL/TP changes for trades that remain open.
     *
     * Guard: Caller must only invoke this when Exness is connected, authenticated, and [lastSyncMs] > 0.
     * Returns the number of positions closed during reconciliation.
     */
    suspend fun reconcileWithExness(
        exnessOpenPositions: List<ExnessPosition>,
        exnessDeals: List<ExnessDealItem>,
        lastSyncMs: Long,
        currencyToUsdRate: Double = 1.0
    ): Int {
        if (lastSyncMs <= 0L) return 0
        val roomOpen = getOpenPositions()
        if (roomOpen.isEmpty()) return 0
        val safeRate = currencyToUsdRate.takeIf { it.isFinite() && it > 0.0 } ?: 1.0

        val openByTicket = exnessOpenPositions
            .filter { it.positionId.isNotBlank() && !it.state.equals("closed", ignoreCase = true) }
            .associateBy { it.positionId.trim() }

        var closedCount = 0
        val closedTargets = findExternallyClosedPositions(
            roomOpenPositions = roomOpen,
            exnessOpenPositions = exnessOpenPositions,
            lastSyncMs = lastSyncMs
        )
        for (pos in closedTargets) {
            val deal = matchClosingDeal(pos, exnessDeals)
            val exitPrice = deal?.price?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                ?: pos.currentPrice
            val dealProfitUsd = deal?.profit?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { it * safeRate }
            val dealSwapUsd = deal?.swap?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { it * safeRate } ?: 0.0
            val dealCommUsd = deal?.commission?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { it * safeRate } ?: 0.0
            val realizedPnl = if (dealProfitUsd != null) {
                kotlin.math.round((dealProfitUsd + dealSwapUsd + dealCommUsd) * 100.0) / 100.0
            } else {
                kotlin.math.round((pos.floatingPnlUsd + pos.swapUsd + pos.commissionUsd) * 100.0) / 100.0
            }
            val note = if (deal != null) {
                "Closed externally on Exness (deal #${deal.dealId})"
            } else {
                "Closed externally on Exness (synced)"
            }
            markPositionClosed(pos, exitPrice, realizedPnl, note)
            closedCount++
        }

        // Sync external modifications (partial close volume, SL/TP, swap/commission) on positions still open
        for (pos in roomOpen) {
            if (!pos.executionMethod.equals(BrokerExecutionMode.EXNESS_API.name, ignoreCase = true)) continue
            val ticket = pos.brokerOrderId.trim()
            if (ticket.isBlank()) continue
            val exPos = openByTicket[ticket] ?: continue

            val newLot = exPos.volume.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: pos.lotSize
            val newSl = if (exPos.stopLossPrice.isBlank()) {
                pos.stopLoss
            } else {
                exPos.stopLossPrice.toDoubleOrNull()?.takeIf { it > 0.0 }
            }
            val newTp = if (exPos.takeProfitPrice.isBlank()) {
                pos.takeProfit
            } else {
                exPos.takeProfitPrice.toDoubleOrNull()?.takeIf { it > 0.0 }
            }
            val newSwapUsd = exPos.swap.toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
                kotlin.math.round(it * safeRate * 100.0) / 100.0
            } ?: pos.swapUsd
            val newCommUsd = exPos.commission.toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
                kotlin.math.round(it * safeRate * 100.0) / 100.0
            } ?: pos.commissionUsd
            val lotChanged = abs(newLot - pos.lotSize) > 1e-6
            val slChanged = newSl != pos.stopLoss
            val tpChanged = newTp != pos.takeProfit
            val swapChanged = abs(newSwapUsd - pos.swapUsd) > 1e-4
            val commChanged = abs(newCommUsd - pos.commissionUsd) > 1e-4
            if (lotChanged || slChanged || tpChanged || swapChanged || commChanged) {
                val updated = pos.copy(
                    lotSize = newLot,
                    stopLoss = newSl,
                    takeProfit = newTp,
                    swapUsd = newSwapUsd,
                    commissionUsd = newCommUsd,
                    brokerResponse = "Synced from Exness",
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                repository.updateBrokerPosition(updated)
            }
        }
        return closedCount
    }

    companion object {
        /**
         * Pure reconciliation helper returning open Exness-backed Room positions that are no longer
         * present on Exness (for example, closed on the Exness website or stopped out).
         * Skips positions opened after [lastSyncMs] to prevent racing an older snapshot.
         */
        fun findExternallyClosedPositions(
            roomOpenPositions: List<BrokerPositionEntity>,
            exnessOpenPositions: List<ExnessPosition>,
            lastSyncMs: Long
        ): List<BrokerPositionEntity> {
            if (lastSyncMs <= 0L) return emptyList()
            val openTickets = exnessOpenPositions
                .filter { it.positionId.isNotBlank() && !it.state.equals("closed", ignoreCase = true) }
                .map { it.positionId.trim() }
                .toSet()
            return roomOpenPositions.filter { pos ->
                pos.executionMethod.equals(BrokerExecutionMode.EXNESS_API.name, ignoreCase = true) &&
                    pos.brokerOrderId.isNotBlank() &&
                    pos.openedAtEpochMs <= lastSyncMs &&
                    pos.brokerOrderId.trim() !in openTickets
            }
        }

        internal fun matchClosingDeal(
            position: BrokerPositionEntity,
            deals: List<ExnessDealItem>
        ): ExnessDealItem? {
            if (deals.isEmpty()) return null
            val ticket = position.brokerOrderId.trim()
            if (ticket.isEmpty()) return null
            return deals.firstOrNull { it.positionId.trim() == ticket }
                ?: deals.firstOrNull { it.dealId.trim() == ticket }
        }

        /** Detects broker rejection messages meaning the position was already closed externally. */
        fun isAlreadyClosedOnBrokerError(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            val m = message.lowercase()
            return m.contains("not found") ||
                m.contains("already closed") ||
                m.contains("does not exist") ||
                m.contains("unknown position") ||
                m.contains("invalid position") ||
                m.contains("position closed")
        }
    }
}
