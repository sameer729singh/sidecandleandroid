package com.sidecandle.app.broker

import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.exnessapi.ExnessDealItem
import com.sidecandle.app.exnessapi.ExnessOrder
import com.sidecandle.app.exnessapi.ExnessOrderMapper
import com.sidecandle.app.exnessapi.ExnessPosition
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * PositionManager — manages open positions in Room persistence, marks them to market
 * from the existing chart price feed, reconciles externally opened/modified/closed Exness trades,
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
        magicNumber: Int = 0,
        accountMode: String = AccountMode.DEMO.name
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
                accountMode = accountMode,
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
     * - Inserts active Exness positions missing from Room (for example, opened directly in Exness MT5).
     * - Marks any trade missing from [exnessOpenPositions] (e.g., closed on Exness terminal or SL/TP hit)
     *   as CLOSED using matching deal history when available.
     * - Syncs external symbol/direction/volume/entry/SL/TP/swap/commission changes for trades still open.
     *
     * Guard: Caller must only invoke this when Exness is connected, authenticated, and [lastSyncMs] > 0.
     * Returns the number of positions closed during reconciliation.
     */
    suspend fun reconcileWithExness(
        exnessOpenPositions: List<ExnessPosition>,
        exnessDeals: List<ExnessDealItem>,
        lastSyncMs: Long,
        currencyToUsdRate: Double = 1.0,
        activeOrders: List<ExnessOrder> = emptyList(),
        hasAuthoritativeOrders: Boolean = false,
        accountMode: AccountMode = AccountMode.DEMO,
        accountId: String = "",
        liveQuoteLookup: (String) -> BrokerInstrumentQuote? = { null },
        defaultHedgeMagicNumber: Int = com.sidecandle.app.hedgebot.HedgeBotDefaults.DEFAULT_MAGIC_NUMBER
    ): Int {
        if (lastSyncMs <= 0L) return 0
        val roomOpen = getOpenPositions()
        val safeRate = currencyToUsdRate.takeIf { it.isFinite() && it > 0.0 } ?: 1.0

        val activeExnessPositions = ExnessOrderMapper.filterActiveOpenPositions(exnessOpenPositions)
        val openByTicket = activeExnessPositions.associateBy { it.positionId.trim() }
        val activeSltpByPosId = ExnessOrderMapper.filterActiveSltpOrders(activeOrders)
            .associateBy { it.positionId.trim() }

        var closedCount = 0
        val closedTargets = findExternallyClosedPositions(
            roomOpenPositions = roomOpen,
            exnessOpenPositions = activeExnessPositions,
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
                round((dealProfitUsd + dealSwapUsd + dealCommUsd) * 100.0) / 100.0
            } else {
                round((pos.floatingPnlUsd + pos.swapUsd + pos.commissionUsd) * 100.0) / 100.0
            }
            val note = if (deal != null) {
                "Closed externally on Exness (deal #${deal.dealId})"
            } else {
                "Closed externally on Exness (synced)"
            }
            markPositionClosed(pos, exitPrice, realizedPnl, note)
            closedCount++
        }

        val roomOpenByTicket = roomOpen
            .filter {
                it.executionMethod.equals(BrokerExecutionMode.EXNESS_API.name, ignoreCase = true) &&
                    it.brokerOrderId.isNotBlank()
            }
            .associateBy { it.brokerOrderId.trim() }

        var insertedCount = 0
        var updatedCount = 0
        val syncNote = if (accountId.isNotBlank()) "Synced from Exness #$accountId" else "Synced from Exness"

        for (exPos in activeExnessPositions) {
            val ticket = exPos.positionId.trim()
            if (ticket.isBlank()) continue
            val sltpOrder = activeSltpByPosId[ticket]
            val symbol = InstrumentSymbolResolver.stripBrokerSuffix(exPos.instrument)
                .ifBlank { InstrumentSymbolResolver.normalize(exPos.instrument) }
            val direction = exPos.direction.trim().uppercase(Locale.US).ifBlank { "BUY" }
            val lot = exPos.volume.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            val entry = exPos.openPrice.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            val rawSl = resolveSlTpPrice(exPos.stopLossPrice, sltpOrder?.stopLossPrice)
            val rawTp = resolveSlTpPrice(exPos.takeProfitPrice, sltpOrder?.takeProfitPrice)
            val hasSlInfo = exPos.stopLossPrice.isNotBlank() || sltpOrder?.stopLossPrice?.isNotBlank() == true
            val hasTpInfo = exPos.takeProfitPrice.isNotBlank() || sltpOrder?.takeProfitPrice?.isNotBlank() == true
            val swapUsd = exPos.swap.toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
                round(it * safeRate * 100.0) / 100.0
            }
            val commUsd = exPos.commission.toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
                round(it * safeRate * 100.0) / 100.0
            }

            val existingOpen = roomOpenByTicket[ticket]
            if (existingOpen != null) {
                val newSymbol = symbol.ifBlank { existingOpen.symbol }
                val newDirection = direction.ifBlank { existingOpen.direction }
                val newLot = lot ?: existingOpen.lotSize
                val newEntry = entry ?: existingOpen.entryPrice
                val newSl = if (hasAuthoritativeOrders || hasSlInfo) rawSl else existingOpen.stopLoss
                val newTp = if (hasAuthoritativeOrders || hasTpInfo) rawTp else existingOpen.takeProfit
                val newSwapUsd = swapUsd ?: existingOpen.swapUsd
                val newCommUsd = commUsd ?: existingOpen.commissionUsd
                val newAccountMode = accountMode.name

                val parsedExisting = com.sidecandle.app.hedgebot.HedgeBotEngine.parseHedgeGroupComment(exPos.comment)
                val existingTag = com.sidecandle.app.hedgebot.HedgeBotEngine.parseHedgeGroupComment(existingOpen.brokerResponse)
                val keepTag = parsedExisting ?: existingTag
                val updatedNote = if (keepTag != null) {
                    "$syncNote • ${keepTag.groupId}${keepTag.legNumber?.let { "-L$it" }.orEmpty()}"
                } else {
                    syncNote
                }
                val parsedExistingIsBot = parsedExisting?.legNumber != null && parsedExisting.legNumber >= 2
                val updatedBasketId = existingOpen.basketId?.takeIf { it.isNotBlank() } ?: parsedExisting?.groupId
                val updatedOrigin = if (!existingOpen.basketId.isNullOrBlank()) {
                    existingOpen.origin
                } else if (parsedExisting != null) {
                    if (parsedExistingIsBot) "BOT" else "MANUAL"
                } else {
                    existingOpen.origin
                }
                val updatedMagic = if (!existingOpen.basketId.isNullOrBlank()) {
                    existingOpen.magicNumber
                } else if (parsedExisting != null) {
                    if (parsedExistingIsBot) defaultHedgeMagicNumber else 0
                } else {
                    existingOpen.magicNumber
                }

                val changed = newSymbol != existingOpen.symbol ||
                    newDirection != existingOpen.direction ||
                    abs(newLot - existingOpen.lotSize) > 1e-6 ||
                    abs(newEntry - existingOpen.entryPrice) > 1e-8 ||
                    newSl != existingOpen.stopLoss ||
                    newTp != existingOpen.takeProfit ||
                    abs(newSwapUsd - existingOpen.swapUsd) > 1e-4 ||
                    abs(newCommUsd - existingOpen.commissionUsd) > 1e-4 ||
                    newAccountMode != existingOpen.accountMode ||
                    updatedBasketId != existingOpen.basketId
                if (changed) {
                    val updated = existingOpen.copy(
                        symbol = newSymbol,
                        direction = newDirection,
                        lotSize = newLot,
                        entryPrice = newEntry,
                        stopLoss = newSl,
                        takeProfit = newTp,
                        swapUsd = newSwapUsd,
                        commissionUsd = newCommUsd,
                        accountMode = newAccountMode,
                        basketId = updatedBasketId,
                        origin = updatedOrigin,
                        magicNumber = updatedMagic,
                        brokerResponse = updatedNote,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                    repository.updateBrokerPosition(updated)
                    updatedCount++
                }
                continue
            }

            val syncIdemKey = "exness-sync-$ticket"
            val existingAny = repository.findBrokerPositionByOrderId(ticket)
                ?: repository.findBrokerPositionByIdempotency(syncIdemKey)

            val quote = liveQuoteLookup(symbol)
            val entryVal = entry ?: 0.0
            val lotVal = lot ?: 0.0
            val markPrice = exPos.currentPrice.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                ?: quote?.let { if (direction == "BUY") it.bid else it.ask }?.takeIf { it.isFinite() && it > 0.0 }
                ?: entryVal
            val brokerProfitUsd = exPos.profit.toDoubleOrNull()
                ?.takeIf { it.isFinite() && abs(it) > 1e-9 }
                ?.let { round(it * safeRate * 100.0) / 100.0 }
            val floatingUsd = brokerProfitUsd
                ?: if (entryVal > 0.0 && markPrice > 0.0 && lotVal > 0.0) {
                    ProfitLossCalculator.calculatePnlUsd(symbol, direction, entryVal, markPrice, lotVal)
                } else {
                    0.0
                }
            val openedMs = ExnessOrderMapper.parseIsoEpochMs(exPos.createTime) ?: lastSyncMs

            val parsedHedge = com.sidecandle.app.hedgebot.HedgeBotEngine.parseHedgeGroupComment(exPos.comment)
            val parsedIsBot = parsedHedge?.legNumber != null && parsedHedge.legNumber >= 2
            val restoredNote = if (parsedHedge != null) {
                "$syncNote • ${parsedHedge.groupId}${parsedHedge.legNumber?.let { "-L$it" }.orEmpty()}"
            } else {
                syncNote
            }

            if (existingAny != null) {
                val isClosed = existingAny.executionStatus.equals("CLOSED", ignoreCase = true)
                if (isClosed) {
                    val closedAt = existingAny.closedAtEpochMs ?: 0L
                    // Avoid resurrecting a trade from an in-flight snapshot taken right as we closed it.
                    if (lastSyncMs <= closedAt + 1_000L) {
                        continue
                    }
                }
                val keepGroupId = existingAny.basketId?.takeIf { it.isNotBlank() } ?: parsedHedge?.groupId
                val keepOrigin = if (!existingAny.basketId.isNullOrBlank()) {
                    existingAny.origin
                } else if (parsedHedge != null) {
                    if (parsedIsBot) "BOT" else "MANUAL"
                } else {
                    existingAny.origin
                }
                val keepMagic = if (!existingAny.basketId.isNullOrBlank()) {
                    existingAny.magicNumber
                } else if (parsedHedge != null) {
                    if (parsedIsBot) defaultHedgeMagicNumber else 0
                } else {
                    existingAny.magicNumber
                }
                val updated = existingAny.copy(
                    brokerOrderId = ticket,
                    symbol = symbol.ifBlank { existingAny.symbol },
                    direction = direction.ifBlank { existingAny.direction },
                    lotSize = lot ?: existingAny.lotSize,
                    entryPrice = entry ?: existingAny.entryPrice,
                    currentPrice = markPrice.takeIf { it > 0.0 } ?: existingAny.currentPrice,
                    stopLoss = if (hasAuthoritativeOrders || hasSlInfo) rawSl else existingAny.stopLoss,
                    takeProfit = if (hasAuthoritativeOrders || hasTpInfo) rawTp else existingAny.takeProfit,
                    floatingPnlUsd = floatingUsd,
                    swapUsd = swapUsd ?: existingAny.swapUsd,
                    commissionUsd = commUsd ?: existingAny.commissionUsd,
                    accountMode = accountMode.name,
                    executionStatus = "OPEN",
                    closedAtEpochMs = null,
                    exitPrice = null,
                    basketId = keepGroupId,
                    origin = keepOrigin,
                    magicNumber = keepMagic,
                    brokerResponse = restoredNote,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                repository.updateBrokerPosition(updated)
                updatedCount++
                continue
            }

            val restoredStrategy = when {
                parsedHedge != null && parsedIsBot -> com.sidecandle.app.hedgebot.HedgeBotDefaults.BOT_NAME
                parsedHedge != null -> "HedgeBot Manual Entry"
                else -> exPos.comment.ifBlank { "Exness Terminal" }
            }
            repository.insertBrokerPosition(
                BrokerPositionEntity(
                    brokerOrderId = ticket,
                    idempotencyKey = syncIdemKey,
                    symbol = symbol,
                    direction = direction,
                    lotSize = lotVal,
                    entryPrice = entryVal,
                    currentPrice = markPrice,
                    stopLoss = rawSl,
                    takeProfit = rawTp,
                    floatingPnlUsd = floatingUsd,
                    swapUsd = swapUsd ?: 0.0,
                    commissionUsd = commUsd ?: 0.0,
                    strategyName = restoredStrategy,
                    executionMethod = BrokerExecutionMode.EXNESS_API.name,
                    accountMode = accountMode.name,
                    executionStatus = "OPEN",
                    brokerResponse = restoredNote,
                    openedAtEpochMs = openedMs,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    basketId = parsedHedge?.groupId,
                    origin = if (parsedIsBot) "BOT" else "MANUAL",
                    magicNumber = if (parsedIsBot) defaultHedgeMagicNumber else 0
                )
            )
            insertedCount++
        }

        if (insertedCount > 0 || updatedCount > 0 || closedCount > 0) {
            runCatching {
                android.util.Log.i(
                    "ExnessOrderSync",
                    "RECONCILE acct=$accountId inserted=$insertedCount updated=$updatedCount closed=$closedCount totalBroker=${openByTicket.size} ts=$lastSyncMs"
                )
            }
        }
        return closedCount
    }

    private fun resolveSlTpPrice(positionValue: String, sltpOrderValue: String?): Double? =
        positionValue.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            ?: sltpOrderValue?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }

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
