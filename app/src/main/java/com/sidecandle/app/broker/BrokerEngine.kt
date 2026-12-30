package com.sidecandle.app.broker

import android.content.Context
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.exnessapi.ExnessApiUiState
import com.sidecandle.app.exnessapi.ExnessTradingRepository
import com.sidecandle.app.marketdata.LiveQuoteTick
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import kotlin.math.round

data class BrokerTickUpdateSummary(
    val symbol: String,
    val updatedPositionsCount: Int = 0,
    val triggeredPendingOrders: List<BrokerPendingOrder> = emptyList(),
    val closedSlTpPositions: List<Pair<BrokerPositionEntity, String>> = emptyList()
)

/**
 * Unified Exness-backed BrokerEngine.
 * Paper trading, simulated fills, mock balances, and local SL/TP execution have been removed.
 * Every order, close, partial close, and SL/TP modify routes directly to [ExnessTradingRepository]
 * and fails closed whenever the Exness API is disconnected or rejects a request.
 */
class BrokerEngine(
    context: Context?,
    private val repository: SideCandleRepository,
    private val liveQuoteProvider: (String) -> LiveQuoteTick? = { null },
    var exnessRepositoryProvider: () -> ExnessTradingRepository? = { null }
) {
    private val mutex = Mutex()

    val accountManager = AccountManager(context)
    val orderManager = OrderManager()
    val positionManager = PositionManager(repository)
    val pendingOrderManager = PendingOrderManager(context)
    val tradeHistoryManager = TradeHistoryManager(repository)

    fun getLiveQuote(symbol: String): BrokerInstrumentQuote? {
        val exnessQuote = exnessRepositoryProvider()?.quoteFor(symbol)
        if (exnessQuote != null && exnessQuote.bidDouble > 0.0 && exnessQuote.askDouble > 0.0) {
            val point = MarginCalculator.pointSize(symbol).coerceAtLeast(1e-6)
            val spreadPts = exnessQuote.spreadDouble.takeIf { it > 0.0 }
                ?: ((exnessQuote.askDouble - exnessQuote.bidDouble).coerceAtLeast(0.0) / point)
            return BrokerInstrumentQuote(
                symbol = InstrumentSymbolResolver.normalize(symbol),
                bid = exnessQuote.bidDouble,
                ask = exnessQuote.askDouble,
                lastPrice = exnessQuote.midDouble,
                spreadPoints = spreadPts,
                pointSize = point,
                timestampEpochMs = exnessQuote.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                verifiedFromLiveFeed = true
            )
        }
        val tick = liveQuoteProvider(symbol) ?: return null
        return ExecutionEngine.toBrokerQuote(symbol, tick)
    }

    suspend fun getAccountSnapshot(
        availableInstruments: List<String> = BrokerAccountSnapshot.DEFAULT_INSTRUMENTS
    ): BrokerAccountSnapshot {
        val repo = exnessRepositoryProvider()
        if (repo != null) {
            return accountManager.updateFromExness(repo.state.value)
        }
        return accountManager.buildSnapshot(
            openPositions = emptyList(),
            pendingOrdersCount = 0,
            availableInstruments = availableInstruments
        )
    }

    fun estimateOrder(
        symbol: String,
        direction: String,
        lotSize: Double,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ): TradeEstimate {
        val quote = getLiveQuote(symbol)
        val effEntry = when {
            entryPriceOverride != null && entryPriceOverride > 0.0 -> entryPriceOverride
            quote != null -> if (direction.equals("BUY", ignoreCase = true)) quote.ask else quote.bid
            else -> 0.0
        }
        val leverage = accountManager.getLeverage().takeIf { it > 0 } ?: 1
        return ProfitLossCalculator.estimateTrade(
            symbol = symbol,
            direction = direction,
            lotSize = lotSize,
            entryPrice = effEntry,
            bid = quote?.bid,
            ask = quote?.ask,
            stopLoss = stopLoss,
            takeProfit = takeProfit,
            leverage = leverage
        )
    }

    suspend fun placeOrder(request: BrokerOrderRequest): BrokerOrderResponse = mutex.withLock {
        val normSymbol = InstrumentSymbolResolver.normalize(request.symbol)
        val direction = request.direction.trim().uppercase(Locale.US)
        if (direction != "BUY" && direction != "SELL") {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = "Invalid trade direction '$direction'."
            )
        }
        if (request.lotSize < 0.01 || request.lotSize > 100.0) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = "Lot size must be between 0.01 and 100.00."
            )
        }
        if (orderManager.isDuplicate(request.idempotencyKey) ||
            repository.hasOrderWithIdempotencyKey(request.idempotencyKey)
        ) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = "Duplicate order prevented by idempotency protection."
            )
        }

        val repo = exnessRepositoryProvider()
        if (repo == null || !repo.isTradingReady) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = "Exness API is disconnected. Open Settings → Exness Connection before placing orders."
            )
        }

        val mappedSymbol = repo.resolveSymbol(normSymbol)
        val res = repo.placeMarketOrder(
            side = direction,
            symbol = mappedSymbol,
            lotSize = request.lotSize,
            stopLossPrice = request.stopLoss,
            takeProfitPrice = request.takeProfit,
            comment = request.comment.ifBlank { request.strategyName.take(24) }
        )

        res.fold(
            onSuccess = { out ->
                val ticketId = out.positionId.ifBlank { out.operationId }
                orderManager.registerIdempotencyKey(request.idempotencyKey)
                val liveQuote = getLiveQuote(normSymbol)
                val execPrice = liveQuote?.let { if (direction == "BUY") it.ask else it.bid }
                    ?: request.entryPrice.takeIf { it > 0.0 }
                    ?: 0.0
                val initialMarkPrice = liveQuote?.let { if (direction == "BUY") it.bid else it.ask }
                    ?.takeIf { it > 0.0 }
                    ?: execPrice
                val fillMsg = out.message.ifBlank {
                    "Exness ${out.status.uppercase(Locale.US)} $direction $mappedSymbol (${String.format(Locale.US, "%.2f", request.lotSize)} lot • #$ticketId)"
                }
                val accountModeName = if (repo.currentAccountMode == com.sidecandle.app.exnessapi.ExnessAccountMode.LIVE) {
                    com.sidecandle.app.domain.AccountMode.REAL.name
                } else {
                    com.sidecandle.app.domain.AccountMode.DEMO.name
                }
                val newPosId = if (out.ok) {
                    positionManager.openPosition(
                        orderId = ticketId.ifBlank { request.idempotencyKey },
                        idempotencyKey = request.idempotencyKey,
                        symbol = normSymbol,
                        direction = direction,
                        lotSize = request.lotSize,
                        entryPrice = execPrice,
                        currentPrice = initialMarkPrice,
                        stopLoss = request.stopLoss,
                        takeProfit = request.takeProfit,
                        strategyName = request.strategyName,
                        brokerResponse = fillMsg,
                        basketId = request.basketId,
                        origin = if (request.origin == TradeOrigin.AUTO) "BOT" else "MANUAL",
                        magicNumber = request.magicNumber,
                        accountMode = accountModeName
                    )
                } else {
                    null
                }
                BrokerOrderResponse(
                    outcome = if (out.ok) BrokerExecutionOutcome.EXECUTED else BrokerExecutionOutcome.REJECTED,
                    brokerOrderId = ticketId,
                    positionId = newPosId,
                    idempotencyKey = request.idempotencyKey,
                    executedPrice = execPrice.takeIf { it > 0.0 },
                    executedLotSize = request.lotSize,
                    message = fillMsg
                )
            },
            onFailure = { err ->
                BrokerOrderResponse(
                    outcome = BrokerExecutionOutcome.FAILED,
                    idempotencyKey = request.idempotencyKey,
                    message = err.message ?: "Exness order execution failed."
                )
            }
        )
    }

    /**
     * Marks open positions for [symbol] using Exness-first Bid/Ask with chart tick fallback.
     * Display-only: never executes simulated fills or local SL/TP closes (Exness handles those natively).
     */
    suspend fun onMarketTick(
        symbol: String,
        tick: LiveQuoteTick,
        @Suppress("UNUSED_PARAMETER") emergencyStopActive: Boolean = false
    ): BrokerTickUpdateSummary = mutex.withLock {
        val norm = InstrumentSymbolResolver.normalize(symbol)
        val openForSymbol = positionManager.getOpenPositions()
            .filter { InstrumentSymbolResolver.isSameInstrument(it.symbol, norm) }
        if (openForSymbol.isEmpty()) return@withLock BrokerTickUpdateSummary(symbol = norm)
        val exQuote = exnessRepositoryProvider()?.quoteFor(norm)
        val resolved = LivePositionMarkTracker.resolveBestQuote(norm, exQuote, tick)
            ?: return@withLock BrokerTickUpdateSummary(symbol = norm)
        var updatedCount = 0
        for (pos in openForSymbol) {
            positionManager.updateMarkToMarket(pos, resolved.bid, resolved.ask)
            updatedCount++
        }
        BrokerTickUpdateSummary(symbol = norm, updatedPositionsCount = updatedCount)
    }

    suspend fun modifyPositionSlTp(positionId: Long, newSl: Double?, newTp: Double?): BrokerModifyResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerModifyResult(false, "Open position not found.")
        val repo = exnessRepositoryProvider()
        if (repo == null || !repo.isTradingReady) {
            return BrokerModifyResult(false, "Exness API disconnected. Open Settings → Exness Connection.")
        }
        val ticket = pos.brokerOrderId.ifBlank {
            return BrokerModifyResult(false, "Position is missing an Exness ticket ID.")
        }
        val res = repo.modifyPositionSlTp(
            positionId = ticket,
            stopLossPrice = newSl,
            takeProfitPrice = newTp,
            instrumentLabel = pos.symbol
        )
        return res.fold(
            onSuccess = { out ->
                val note = out.message.ifBlank {
                    "Updated SL=${newSl?.let { SmartAlertEngine.formatPrice(it) } ?: "--"} TP=${newTp?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}"
                }
                positionManager.updateSlTp(pos, newSl, newTp, note)
                BrokerModifyResult(true, note)
            },
            onFailure = { err ->
                BrokerModifyResult(false, err.message ?: "Failed to modify SL/TP on Exness.")
            }
        )
    }

    fun resolveAccountCurrencyToUsdRate(): Double {
        val repo = exnessRepositoryProvider() ?: return 1.0
        val currency = repo.state.value.accountInfo?.currency.orEmpty()
        return com.sidecandle.app.hedgebot.HedgeBotEngine.resolveAccountCurrencyToUsdRate(currency) { pair ->
            getLiveQuote(pair)?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
        }
    }

    suspend fun reconcileWithExnessState(exState: ExnessApiUiState): Int = mutex.withLock {
        val connected = exState.isConnected && exState.exnessAuthenticated && exState.lastSyncMs > 0L
        if (!connected) return 0
        val fxRate = com.sidecandle.app.hedgebot.HedgeBotEngine.resolveAccountCurrencyToUsdRate(
            exState.accountInfo?.currency.orEmpty()
        ) { pair -> getLiveQuote(pair)?.lastPrice?.takeIf { it.isFinite() && it > 0.0 } }
        val mode = if (exState.accountMode == com.sidecandle.app.exnessapi.ExnessAccountMode.LIVE) {
            com.sidecandle.app.domain.AccountMode.REAL
        } else {
            com.sidecandle.app.domain.AccountMode.DEMO
        }
        positionManager.reconcileWithExness(
            exnessOpenPositions = exState.openPositions,
            exnessDeals = exState.dealsHistory,
            lastSyncMs = exState.lastSyncMs,
            currencyToUsdRate = fxRate,
            activeOrders = exState.activeOrders,
            hasAuthoritativeOrders = true,
            accountMode = mode,
            accountId = exState.accountId,
            liveQuoteLookup = ::getLiveQuote
        )
    }

    suspend fun closePosition(positionId: Long): BrokerCloseResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerCloseResult(false, message = "Open position not found.")
        val repo = exnessRepositoryProvider()
        if (repo == null || !repo.isTradingReady) {
            return BrokerCloseResult(false, message = "Exness API disconnected. Open Settings → Exness Connection.")
        }
        val ticket = pos.brokerOrderId.ifBlank {
            return BrokerCloseResult(false, message = "Position is missing an Exness ticket ID.")
        }
        val res = repo.closePosition(ticket, volume = null, instrumentLabel = pos.symbol)
        return res.fold(
            onSuccess = { out ->
                val exitPrice = getLiveQuote(pos.symbol)?.let {
                    ExecutionEngine.resolveExitPrice(pos, it)
                } ?: pos.currentPrice
                val msg = out.message.ifBlank { "Closed ${pos.direction} ${pos.symbol} #$ticket via Exness." }
                positionManager.markPositionClosed(pos, exitPrice, pos.floatingPnlUsd, msg)
                BrokerCloseResult(true, exitPrice = exitPrice, realizedPnlUsd = pos.floatingPnlUsd, message = msg)
            },
            onFailure = { err ->
                val errMsg = err.message ?: "Exness close position failed."
                if (PositionManager.isAlreadyClosedOnBrokerError(errMsg)) {
                    val refreshed = repo.refreshBalance().isSuccess
                    val latest = repo.state.value
                    val absent = refreshed &&
                        latest.isConnected &&
                        latest.exnessAuthenticated &&
                        latest.openPositions.none { it.positionId.trim() == ticket.trim() }
                    if (absent) {
                        val deal = PositionManager.matchClosingDeal(pos, latest.dealsHistory)
                        val exitPrice = deal?.price?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: pos.currentPrice
                        val realizedPnl = deal?.profit?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: pos.floatingPnlUsd
                        positionManager.markPositionClosed(pos, exitPrice, realizedPnl, "Closed externally on Exness (synced)")
                        return@fold BrokerCloseResult(
                            true,
                            exitPrice = exitPrice,
                            realizedPnlUsd = realizedPnl,
                            message = "Position #$ticket was already closed on Exness — synced app."
                        )
                    }
                }
                BrokerCloseResult(false, message = errMsg)
            }
        )
    }

    suspend fun partialClosePosition(positionId: Long, closeVolume: Double): BrokerCloseResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerCloseResult(false, message = "Open position not found.")
        val repo = exnessRepositoryProvider()
        if (repo == null || !repo.isTradingReady) {
            return BrokerCloseResult(false, message = "Exness API disconnected. Open Settings → Exness Connection.")
        }
        val cleanVol = round(closeVolume * 100.0) / 100.0
        if (cleanVol < 0.01 || cleanVol > pos.lotSize + 1e-6) {
            return BrokerCloseResult(false, message = "Partial close volume must be between 0.01 and ${String.format(Locale.US, "%.2f", pos.lotSize)} lots.")
        }
        val ticket = pos.brokerOrderId.ifBlank {
            return BrokerCloseResult(false, message = "Position is missing an Exness ticket ID.")
        }
        val res = repo.closePosition(ticket, volume = cleanVol, instrumentLabel = pos.symbol)
        return res.fold(
            onSuccess = { out ->
                val remaining = round((pos.lotSize - cleanVol) * 100.0) / 100.0
                val msg = out.message.ifBlank { "Partially closed $cleanVol lot on #$ticket via Exness." }
                if (remaining < 0.01) {
                    positionManager.markPositionClosed(pos, pos.currentPrice, pos.floatingPnlUsd, msg)
                } else {
                    positionManager.reducePositionVolume(pos, remaining, msg)
                }
                BrokerCloseResult(true, exitPrice = pos.currentPrice, message = msg)
            },
            onFailure = { err ->
                val errMsg = err.message ?: "Exness partial close failed."
                if (PositionManager.isAlreadyClosedOnBrokerError(errMsg) && repo.refreshBalance().isSuccess) {
                    val latest = repo.state.value
                    if (latest.isConnected && latest.exnessAuthenticated && latest.openPositions.none { it.positionId.trim() == ticket.trim() }) {
                        val deal = PositionManager.matchClosingDeal(pos, latest.dealsHistory)
                        val exitPrice = deal?.price?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: pos.currentPrice
                        val realizedPnl = deal?.profit?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: pos.floatingPnlUsd
                        positionManager.markPositionClosed(pos, exitPrice, realizedPnl, "Closed externally on Exness (synced)")
                        return@fold BrokerCloseResult(
                            true,
                            exitPrice = exitPrice,
                            realizedPnlUsd = realizedPnl,
                            message = "Position #$ticket was already closed on Exness — synced app."
                        )
                    }
                }
                BrokerCloseResult(false, message = errMsg)
            }
        )
    }

    suspend fun closeAllPositions(): Pair<Int, Double> = mutex.withLock {
        val repo = exnessRepositoryProvider() ?: return 0 to 0.0
        if (!repo.isTradingReady) return 0 to 0.0
        val roomOpenByTicket = positionManager.getOpenPositions().associateBy { it.brokerOrderId.trim() }
        val exnessOpen = repo.state.value.openPositions
        var closedCount = 0
        var totalPnl = 0.0
        for (pos in exnessOpen) {
            val res = repo.closePosition(pos.positionId, volume = null, instrumentLabel = pos.instrument)
            if (res.isSuccess) {
                val pnl = pos.profit.toDoubleOrNull() ?: 0.0
                closedCount++
                totalPnl += pnl
                roomOpenByTicket[pos.positionId.trim()]?.let { roomPos ->
                    val exitPrice = pos.currentPrice.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: roomPos.currentPrice
                    positionManager.markPositionClosed(roomPos, exitPrice, pnl, "Closed All via Exness #${pos.positionId}")
                }
            }
        }
        closedCount to (round(totalPnl * 100.0) / 100.0)
    }

    suspend fun attachExistingPositionToBasket(
        positionId: Long,
        basketId: String?,
        origin: String = "MANUAL",
        magicNumber: Int = 0
    ): BrokerModifyResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerModifyResult(false, "Open position not found.")
        if (pos.executionStatus == "CLOSED") {
            return BrokerModifyResult(false, "Position #${pos.brokerOrderId} is already closed.")
        }
        positionManager.attachToBasket(positionId, basketId, origin, magicNumber)
        BrokerModifyResult(true, "Attached #${pos.brokerOrderId} to basket ${basketId ?: "none"}.")
    }

    data class BasketLegCloseOutcome(
        val positionId: Long,
        val ticketId: String,
        val direction: String,
        val lotSize: Double,
        val confirmedClosed: Boolean,
        val pendingVerification: Boolean,
        val realizedPnlUsd: Double,
        val status: String,
        val message: String
    )

    data class BasketCloseExecutionReport(
        val basketId: String,
        val attemptedLegs: Int,
        val confirmedClosedCount: Int,
        val remainingOpenLegs: Int,
        val totalRealizedPnlUsd: Double,
        val legOutcomes: List<BasketLegCloseOutcome>
    ) {
        val allClosed: Boolean get() = remainingOpenLegs == 0
    }

    suspend fun closeByBasket(
        basketId: String,
        @Suppress("UNUSED_PARAMETER") useCloseBy: Boolean = true,
        reasonLabel: String = "Basket Close"
    ): Pair<Int, Double> {
        val report = closeBasketLegsVerified(basketId = basketId, reasonLabel = reasonLabel, magicNumberFilter = null)
        return report.confirmedClosedCount to report.totalRealizedPnlUsd
    }

    suspend fun closeBasketLegsVerified(
        basketId: String,
        reasonLabel: String = "Basket Close",
        magicNumberFilter: Int? = null,
        liveMarksById: Map<Long, LivePositionMark> = emptyMap()
    ): BasketCloseExecutionReport = mutex.withLock {
        val repo = exnessRepositoryProvider()
        if (repo == null || !repo.isTradingReady) {
            val openNow = positionManager.getOpenPositions().filter {
                it.basketId == basketId && matchesMagicFilter(it, magicNumberFilter)
            }
            return BasketCloseExecutionReport(
                basketId = basketId,
                attemptedLegs = 0,
                confirmedClosedCount = 0,
                remainingOpenLegs = openNow.size,
                totalRealizedPnlUsd = 0.0,
                legOutcomes = openNow.map { leg ->
                    BasketLegCloseOutcome(
                        positionId = leg.id,
                        ticketId = leg.brokerOrderId,
                        direction = leg.direction,
                        lotSize = leg.lotSize,
                        confirmedClosed = false,
                        pendingVerification = false,
                        realizedPnlUsd = 0.0,
                        status = "DISCONNECTED",
                        message = "Exness API disconnected; cannot close #${leg.brokerOrderId}."
                    )
                }
            )
        }

        val fxRate = com.sidecandle.app.hedgebot.HedgeBotEngine.resolveAccountCurrencyToUsdRate(
            repo.state.value.accountInfo?.currency.orEmpty()
        ) { pair -> getLiveQuote(pair)?.lastPrice?.takeIf { it.isFinite() && it > 0.0 } }

        val legs = positionManager.getOpenPositions()
            .filter { it.basketId == basketId && matchesMagicFilter(it, magicNumberFilter) }
            .map { leg ->
                val mark = liveMarksById[leg.id]
                if (mark != null) {
                    leg.copy(
                        currentPrice = mark.currentPrice,
                        floatingPnlUsd = mark.floatingPnlUsd,
                        updatedAtEpochMs = maxOf(leg.updatedAtEpochMs, mark.updatedAtEpochMs)
                    )
                } else {
                    leg
                }
            }
        if (legs.isEmpty()) {
            return BasketCloseExecutionReport(
                basketId = basketId,
                attemptedLegs = 0,
                confirmedClosedCount = 0,
                remainingOpenLegs = 0,
                totalRealizedPnlUsd = 0.0,
                legOutcomes = emptyList()
            )
        }

        val outcomes = mutableListOf<BasketLegCloseOutcome>()
        var closedCount = 0
        var totalPnl = 0.0
        var needsBrokerRefresh = false

        for (leg in legs) {
            val ticket = leg.brokerOrderId.trim()
            if (ticket.isBlank()) {
                outcomes.add(
                    BasketLegCloseOutcome(
                        positionId = leg.id,
                        ticketId = "",
                        direction = leg.direction,
                        lotSize = leg.lotSize,
                        confirmedClosed = false,
                        pendingVerification = false,
                        realizedPnlUsd = 0.0,
                        status = "MISSING_TICKET",
                        message = "Position id=${leg.id} is missing an Exness ticket ID."
                    )
                )
                continue
            }

            val res = repo.closePosition(ticket, volume = null, instrumentLabel = leg.symbol)
            res.fold(
                onSuccess = { out ->
                    val statusLower = out.status.trim().lowercase(Locale.US)
                    val snapshotConfirmsAbsent = out.openPositions != null &&
                        out.openPositions.none { it.positionId.trim() == ticket }
                    val isConfirmed = out.ok && (statusLower == "confirmed" || snapshotConfirmsAbsent)
                    val isPending = out.ok && !isConfirmed && statusLower == "pending"

                    if (isConfirmed) {
                        val exitPrice = getLiveQuote(leg.symbol)?.let {
                            ExecutionEngine.resolveExitPrice(leg, it)
                        } ?: leg.currentPrice
                        // Compute realized P/L including swap & commission (converted only at Exness boundary)
                        val legNetPnl = round((leg.floatingPnlUsd + leg.swapUsd + leg.commissionUsd) * 100.0) / 100.0
                        positionManager.markPositionClosed(
                            leg,
                            exitPrice,
                            legNetPnl,
                            "$reasonLabel #$ticket (${out.status.uppercase(Locale.US)})"
                        )
                        closedCount++
                        totalPnl += legNetPnl
                        outcomes.add(
                            BasketLegCloseOutcome(
                                positionId = leg.id,
                                ticketId = ticket,
                                direction = leg.direction,
                                lotSize = leg.lotSize,
                                confirmedClosed = true,
                                pendingVerification = false,
                                realizedPnlUsd = legNetPnl,
                                status = out.status.uppercase(Locale.US),
                                message = out.message.ifBlank { "Closed #$ticket (${out.status})." }
                            )
                        )
                    } else if (isPending) {
                        // Do NOT mark closed yet! Leave open so VERIFYING step confirms against broker snapshot.
                        needsBrokerRefresh = true
                        outcomes.add(
                            BasketLegCloseOutcome(
                                positionId = leg.id,
                                ticketId = ticket,
                                direction = leg.direction,
                                lotSize = leg.lotSize,
                                confirmedClosed = false,
                                pendingVerification = true,
                                realizedPnlUsd = 0.0,
                                status = "PENDING",
                                message = out.message.ifBlank { "Close pending broker confirmation for #$ticket." }
                            )
                        )
                    } else {
                        needsBrokerRefresh = true
                        outcomes.add(
                            BasketLegCloseOutcome(
                                positionId = leg.id,
                                ticketId = ticket,
                                direction = leg.direction,
                                lotSize = leg.lotSize,
                                confirmedClosed = false,
                                pendingVerification = false,
                                realizedPnlUsd = 0.0,
                                status = out.status.uppercase(Locale.US).ifBlank { "REJECTED" },
                                message = out.message.ifBlank { "Broker rejected close for #$ticket." }
                            )
                        )
                    }
                },
                onFailure = { err ->
                    val errMsg = err.message ?: "Exness close request failed."
                    if (PositionManager.isAlreadyClosedOnBrokerError(errMsg)) {
                        needsBrokerRefresh = true
                    }
                    outcomes.add(
                        BasketLegCloseOutcome(
                            positionId = leg.id,
                            ticketId = ticket,
                            direction = leg.direction,
                            lotSize = leg.lotSize,
                            confirmedClosed = false,
                            pendingVerification = PositionManager.isAlreadyClosedOnBrokerError(errMsg),
                            realizedPnlUsd = 0.0,
                            status = if (PositionManager.isAlreadyClosedOnBrokerError(errMsg)) "VERIFY_ABSENT" else "FAILED",
                            message = errMsg
                        )
                    )
                }
            )
        }

        // Refresh broker snapshot and reconcile when any leg was pending/already-closed or failed
        if (needsBrokerRefresh) {
            val refreshed = repo.refreshBalance().isSuccess
            if (refreshed) {
                repo.refreshDeals()
                val latest = repo.state.value
                if (latest.isConnected && latest.exnessAuthenticated && latest.lastSyncMs > 0L) {
                    val mode = if (latest.accountMode == com.sidecandle.app.exnessapi.ExnessAccountMode.LIVE) {
                        com.sidecandle.app.domain.AccountMode.REAL
                    } else {
                        com.sidecandle.app.domain.AccountMode.DEMO
                    }
                    val reconciled = positionManager.reconcileWithExness(
                        exnessOpenPositions = latest.openPositions,
                        exnessDeals = latest.dealsHistory,
                        lastSyncMs = latest.lastSyncMs,
                        currencyToUsdRate = fxRate,
                        activeOrders = latest.activeOrders,
                        hasAuthoritativeOrders = true,
                        accountMode = mode,
                        accountId = latest.accountId,
                        liveQuoteLookup = ::getLiveQuote
                    )
                    closedCount += reconciled
                }
            }
        }

        val remainingOpen = positionManager.getOpenPositions().filter {
            it.basketId == basketId && matchesMagicFilter(it, magicNumberFilter)
        }
        BasketCloseExecutionReport(
            basketId = basketId,
            attemptedLegs = legs.size,
            confirmedClosedCount = closedCount,
            remainingOpenLegs = remainingOpen.size,
            totalRealizedPnlUsd = round(totalPnl * 100.0) / 100.0,
            legOutcomes = outcomes
        )
    }

    /**
     * Queries the broker snapshot & reconciles local positions to verify whether zero open legs
     * remain for [basketId]. Returns the count of still-open legs (0 = verified all closed).
     */
    suspend fun verifyBasketClosedOnBroker(
        basketId: String,
        magicNumberFilter: Int? = null
    ): Int = mutex.withLock {
        val repo = exnessRepositoryProvider()
        if (repo != null && repo.isTradingReady) {
            val refreshed = repo.refreshBalance().isSuccess
            if (refreshed) {
                repo.refreshDeals()
                val latest = repo.state.value
                if (latest.isConnected && latest.exnessAuthenticated && latest.lastSyncMs > 0L) {
                    val fxRate = com.sidecandle.app.hedgebot.HedgeBotEngine.resolveAccountCurrencyToUsdRate(
                        latest.accountInfo?.currency.orEmpty()
                    ) { pair -> getLiveQuote(pair)?.lastPrice?.takeIf { it.isFinite() && it > 0.0 } }
                    val mode = if (latest.accountMode == com.sidecandle.app.exnessapi.ExnessAccountMode.LIVE) {
                        com.sidecandle.app.domain.AccountMode.REAL
                    } else {
                        com.sidecandle.app.domain.AccountMode.DEMO
                    }
                    positionManager.reconcileWithExness(
                        exnessOpenPositions = latest.openPositions,
                        exnessDeals = latest.dealsHistory,
                        lastSyncMs = latest.lastSyncMs,
                        currencyToUsdRate = fxRate,
                        activeOrders = latest.activeOrders,
                        hasAuthoritativeOrders = true,
                        accountMode = mode,
                        accountId = latest.accountId,
                        liveQuoteLookup = ::getLiveQuote
                    )
                }
            }
        }
        positionManager.getOpenPositions().count {
            it.basketId == basketId && matchesMagicFilter(it, magicNumberFilter)
        }
    }

    private fun matchesMagicFilter(pos: BrokerPositionEntity, magicNumberFilter: Int?): Boolean {
        if (magicNumberFilter == null) return true
        return pos.magicNumber == 0 || pos.origin.equals("MANUAL", ignoreCase = true) || pos.magicNumber == magicNumberFilter
    }

    suspend fun cancelPendingOrder(orderId: String): BrokerModifyResult = mutex.withLock {
        val repo = exnessRepositoryProvider()
        if (repo != null) {
            if (!repo.isTradingReady) {
                return BrokerModifyResult(false, "Exness API disconnected. Open Settings → Exness Connection.")
            }
            val res = repo.cancelOrder(orderId.trim())
            return res.fold(
                onSuccess = { out ->
                    BrokerModifyResult(
                        success = out.ok,
                        message = out.message.ifBlank { "Order #$orderId cancel ${out.status}." }
                    )
                },
                onFailure = { err ->
                    BrokerModifyResult(false, err.message ?: "Failed to cancel pending order #$orderId on Exness.")
                }
            )
        }
        val removed = pendingOrderManager.cancelPending(orderId)
            ?: return BrokerModifyResult(false, "Pending order #$orderId not found.")
        return BrokerModifyResult(true, "Cancelled pending order #$orderId.")
    }

    fun cancelAllPendingOrders(): Int = pendingOrderManager.cancelAll()

    companion object {
        fun validateSlTp(direction: String, referencePrice: Double, stopLoss: Double?, takeProfit: Double?): String? {
            val isBuy = direction.equals("BUY", ignoreCase = true)
            if (stopLoss != null) {
                if (stopLoss <= 0.0) return "Stop Loss must be greater than 0."
                if (isBuy && stopLoss >= referencePrice) {
                    return "For BUY, Stop Loss must be below ${SmartAlertEngine.formatPrice(referencePrice)}."
                }
                if (!isBuy && stopLoss <= referencePrice) {
                    return "For SELL, Stop Loss must be above ${SmartAlertEngine.formatPrice(referencePrice)}."
                }
            }
            if (takeProfit != null) {
                if (takeProfit <= 0.0) return "Take Profit must be greater than 0."
                if (isBuy && takeProfit <= referencePrice) {
                    return "For BUY, Take Profit must be above ${SmartAlertEngine.formatPrice(referencePrice)}."
                }
                if (!isBuy && takeProfit >= referencePrice) {
                    return "For SELL, Take Profit must be below ${SmartAlertEngine.formatPrice(referencePrice)}."
                }
            }
            return null
        }
    }
}
