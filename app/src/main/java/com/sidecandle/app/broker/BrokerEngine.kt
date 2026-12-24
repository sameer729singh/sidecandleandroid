package com.sidecandle.app.broker

import android.content.Context
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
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
 * BrokerEngine — native Side Candle independent paper-trading broker engine.
 *
 * Orchestrates:
 * - AccountManager
 * - OrderManager
 * - ExecutionEngine
 * - PositionManager
 * - PendingOrderManager
 * - MarginCalculator
 * - ProfitLossCalculator
 * - AutoTradingRiskGuard (RiskManager)
 * - TradeHistoryManager
 *
 * Consumes live market prices directly from Side Candle's existing MarketDataEngine
 * (never builds a duplicate market-price feed).
 */
class BrokerEngine(
    context: Context?,
    private val repository: SideCandleRepository,
    private val liveQuoteProvider: (String) -> LiveQuoteTick?
) {
    private val mutex = Mutex()

    val accountManager = AccountManager(context)
    val orderManager = OrderManager()
    val positionManager = PositionManager(repository)
    val pendingOrderManager = PendingOrderManager(context)
    val tradeHistoryManager = TradeHistoryManager(repository)

    fun getLiveQuote(symbol: String): BrokerInstrumentQuote? {
        val tick = liveQuoteProvider(symbol) ?: return null
        return ExecutionEngine.toBrokerQuote(symbol, tick)
    }

    suspend fun getAccountSnapshot(availableInstruments: List<String> = BrokerAccountSnapshot.DEFAULT_INSTRUMENTS): BrokerAccountSnapshot {
        val openPositions = positionManager.getOpenPositions()
        val pendingCount = pendingOrderManager.listPending().size
        val openBotTrades = repository.getAllOpenPaperTrades()
        var botFloatingPnl = 0.0
        var botUsedMargin = 0.0
        val leverage = accountManager.getLeverage()
        for (trade in openBotTrades) {
            val quote = getLiveQuote(trade.symbol)
            val markPrice = when {
                quote != null && trade.direction.equals("BUY", ignoreCase = true) -> quote.bid
                quote != null -> quote.ask
                else -> trade.entryPrice
            }
            val mult = StrategyBacktester.computePnlMultiplier(trade.symbol, trade.lotSize)
            botFloatingPnl += StrategyBacktester.computeTradePnl(
                direction = trade.direction,
                entryPrice = trade.entryPrice,
                exitPrice = markPrice,
                multiplier = mult
            )
            botUsedMargin += MarginCalculator.requiredMarginUsd(
                symbol = trade.symbol,
                price = markPrice,
                lotSize = trade.lotSize,
                leverage = leverage
            )
        }
        return accountManager.buildSnapshot(
            openPositions = openPositions,
            pendingOrdersCount = pendingCount,
            availableInstruments = availableInstruments,
            additionalFloatingPnlUsd = botFloatingPnl,
            additionalUsedMarginUsd = botUsedMargin,
            additionalOpenPositionsCount = openBotTrades.size
        )
    }

    /**
     * Applies realized P/L from an automated bot paper trade closing so persisted Balance
     * and Total Equity stay strictly synchronized with bot results.
     */
    suspend fun applyExternalRealizedPnl(
        realizedPnlUsd: Double,
        availableInstruments: List<String> = BrokerAccountSnapshot.DEFAULT_INSTRUMENTS
    ): BrokerAccountSnapshot = mutex.withLock {
        accountManager.applyRealizedPnl(realizedPnlUsd)
        getAccountSnapshot(availableInstruments)
    }

    suspend fun configurePaperAccount(
        initialBalanceUsd: Double?,
        leverage: Int?,
        resetBalance: Boolean,
        closeOpenPositionsOnReset: Boolean = false,
        accountName: String? = null
    ): BrokerAccountSnapshot = mutex.withLock {
        if (resetBalance && closeOpenPositionsOnReset) {
            val now = System.currentTimeMillis()
            positionManager.getOpenPositions().forEach { pos ->
                val quote = getLiveQuote(pos.symbol)
                val exit = ExecutionEngine.resolveExitPrice(pos, quote)
                val pnl = ProfitLossCalculator.calculatePnlUsd(pos.symbol, pos.direction, pos.entryPrice, exit, pos.lotSize)
                positionManager.markPositionClosed(pos, exit, pnl, "Closed on paper account reset")
            }
            repository.getAllOpenPaperTrades().forEach { trade ->
                val quote = getLiveQuote(trade.symbol)
                val exit = when {
                    quote != null && trade.direction.equals("BUY", ignoreCase = true) -> quote.bid
                    quote != null -> quote.ask
                    else -> trade.entryPrice
                }
                val mult = StrategyBacktester.computePnlMultiplier(trade.symbol, trade.lotSize)
                val pnl = StrategyBacktester.computeTradePnl(trade.direction, trade.entryPrice, exit, mult)
                repository.savePaperTrade(
                    trade.copy(
                        exitPrice = exit,
                        profitLossUsd = pnl,
                        status = "CLOSED",
                        closedAtEpochMs = now
                    )
                )
            }
        }
        accountManager.configurePaperAccount(
            newInitialBalanceUsd = initialBalanceUsd,
            newLeverage = leverage,
            resetCurrentBalance = resetBalance,
            newAccountName = accountName
        )
        getAccountSnapshot()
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
        return ProfitLossCalculator.estimateTrade(
            symbol = symbol,
            direction = direction,
            lotSize = lotSize,
            entryPrice = effEntry,
            bid = quote?.bid,
            ask = quote?.ask,
            stopLoss = stopLoss,
            takeProfit = takeProfit,
            leverage = accountManager.getLeverage()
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

        val liveQuote = getLiveQuote(normSymbol)
        val account = getAccountSnapshot()
        val effectiveEntry = when {
            request.orderType.isPending -> request.entryPrice
            liveQuote != null -> if (direction == "BUY") liveQuote.ask else liveQuote.bid
            request.entryPrice > 0.0 -> request.entryPrice
            else -> 0.0
        }
        if (effectiveEntry <= 0.0) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = "Live price for $normSymbol is still loading from the chart feed. Please wait 1 second and try again."
            )
        }

        // Validate pending order price relation to current live Bid/Ask
        if (request.orderType.isPending) {
            val pendingErr = PendingOrderManager.validatePendingPlacement(
                orderType = request.orderType,
                entryPrice = effectiveEntry,
                bid = liveQuote?.bid,
                ask = liveQuote?.ask
            )
            if (pendingErr != null) {
                return BrokerOrderResponse(
                    outcome = BrokerExecutionOutcome.REJECTED,
                    idempotencyKey = request.idempotencyKey,
                    message = pendingErr
                )
            }
        }

        // Validate SL/TP directionality
        val slTpErr = validateSlTp(direction, effectiveEntry, request.stopLoss, request.takeProfit)
        if (slTpErr != null) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = slTpErr
            )
        }

        // Validate margin
        val requiredMargin = MarginCalculator.requiredMarginUsd(
            symbol = normSymbol,
            price = effectiveEntry,
            lotSize = request.lotSize,
            leverage = account.leverage
        )
        if (requiredMargin > account.freeMargin) {
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.REJECTED,
                idempotencyKey = request.idempotencyKey,
                message = "Insufficient free margin: need $${String.format(Locale.US, "%,.2f", requiredMargin)}, available $${String.format(Locale.US, "%,.2f", account.freeMargin)}. Reduce lot size or adjust balance/leverage."
            )
        }

        orderManager.registerIdempotencyKey(request.idempotencyKey)
        val orderId = orderManager.nextOrderId("SC")

        if (request.orderType.isPending) {
            val pending = BrokerPendingOrder(
                orderId = orderId,
                idempotencyKey = request.idempotencyKey,
                symbol = normSymbol,
                direction = direction,
                orderType = request.orderType,
                lotSize = request.lotSize,
                entryPrice = effectiveEntry,
                stopLoss = request.stopLoss,
                takeProfit = request.takeProfit,
                origin = request.origin,
                strategyName = request.strategyName
            )
            pendingOrderManager.addPending(pending)
            return BrokerOrderResponse(
                outcome = BrokerExecutionOutcome.PENDING_PLACED,
                brokerOrderId = orderId,
                idempotencyKey = request.idempotencyKey,
                executedPrice = effectiveEntry,
                executedLotSize = request.lotSize,
                requiredMarginUsd = requiredMargin,
                message = "Paper Broker placed ${request.orderType.label} $normSymbol (${String.format(Locale.US, "%.2f", request.lotSize)} lot @ ${SmartAlertEngine.formatPrice(effectiveEntry)} • #$orderId)."
            )
        }

        val markPrice = if (liveQuote != null) {
            if (direction == "BUY") liveQuote.bid else liveQuote.ask
        } else {
            effectiveEntry
        }
        val spreadCost = if (liveQuote != null) {
            ProfitLossCalculator.calculateSpreadCostUsd(normSymbol, liveQuote.bid, liveQuote.ask, request.lotSize)
        } else {
            0.0
        }
        val fillMessage = "Paper Broker filled $direction $normSymbol (${String.format(Locale.US, "%.2f", request.lotSize)} lot @ ${SmartAlertEngine.formatPrice(effectiveEntry)} • #$orderId)."
        val newPosId = positionManager.openPosition(
            orderId = orderId,
            idempotencyKey = request.idempotencyKey,
            symbol = normSymbol,
            direction = direction,
            lotSize = request.lotSize,
            entryPrice = effectiveEntry,
            currentPrice = markPrice,
            stopLoss = request.stopLoss,
            takeProfit = request.takeProfit,
            strategyName = request.strategyName,
            brokerResponse = fillMessage,
            basketId = request.basketId,
            origin = if (request.origin == TradeOrigin.AUTO) "BOT" else "MANUAL",
            magicNumber = request.magicNumber
        )
        return BrokerOrderResponse(
            outcome = BrokerExecutionOutcome.EXECUTED,
            brokerOrderId = orderId,
            positionId = newPosId,
            idempotencyKey = request.idempotencyKey,
            executedPrice = effectiveEntry,
            executedLotSize = request.lotSize,
            requiredMarginUsd = requiredMargin,
            executionCostUsd = spreadCost,
            message = fillMessage
        )
    }

    /**
     * Called on every live tick emitted by Side Candle's existing MarketDataEngine.
     * 1) Updates floating P/L on matching open positions.
     * 2) Automatically closes any position whose Stop Loss or Take Profit is hit.
     * 3) Automatically triggers any Pending Order (Buy/Sell Limit & Stop) whose condition is reached.
     */
    suspend fun onMarketTick(
        symbol: String,
        tick: LiveQuoteTick,
        emergencyStopActive: Boolean = false
    ): BrokerTickUpdateSummary = mutex.withLock {
        val quote = ExecutionEngine.toBrokerQuote(symbol, tick)
            ?: return BrokerTickUpdateSummary(symbol = symbol)

        val openPositions = positionManager.getOpenPositions()
            .filter { InstrumentSymbolResolver.isSameInstrument(it.symbol, quote.symbol) }

        var updatedCount = 0
        val slTpClosed = mutableListOf<Pair<BrokerPositionEntity, String>>()

        for (pos in openPositions) {
            val updatedPos = positionManager.updateMarkToMarket(pos, bid = quote.bid, ask = quote.ask)
            updatedCount++

            val hit = ExecutionEngine.checkSlTpTrigger(updatedPos, bid = quote.bid, ask = quote.ask)
            if (hit != null) {
                val realizedPnl = ProfitLossCalculator.calculatePnlUsd(
                    symbol = updatedPos.symbol,
                    direction = updatedPos.direction,
                    entryPrice = updatedPos.entryPrice,
                    currentPrice = hit.exitPrice,
                    lotSize = updatedPos.lotSize
                )
                accountManager.applyRealizedPnl(realizedPnl)
                val note = "${hit.reason.replace('_', ' ')} triggered @ ${SmartAlertEngine.formatPrice(hit.exitPrice)} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)"
                val closedPos = positionManager.markPositionClosed(updatedPos, hit.exitPrice, realizedPnl, note)
                tradeHistoryManager.recordClosedTrade(closedPos, closedPos.lotSize, hit.exitPrice, realizedPnl)
                slTpClosed += (closedPos to hit.reason)
            }
        }

        val triggeredList = mutableListOf<BrokerPendingOrder>()
        if (!emergencyStopActive) {
            val candidates = pendingOrderManager.popTriggeredOrders(quote.symbol, bid = quote.bid, ask = quote.ask)
            for (pending in candidates) {
                val account = getAccountSnapshot()
                val fillPrice = if (pending.direction.equals("BUY", ignoreCase = true)) quote.ask else quote.bid
                val markPrice = if (pending.direction.equals("BUY", ignoreCase = true)) quote.bid else quote.ask
                val reqMargin = MarginCalculator.requiredMarginUsd(pending.symbol, fillPrice, pending.lotSize, account.leverage)
                if (reqMargin <= account.freeMargin) {
                    val fillMsg = "Pending ${pending.orderType.label} #${pending.orderId} triggered @ ${SmartAlertEngine.formatPrice(fillPrice)}."
                    positionManager.openPosition(
                        orderId = pending.orderId,
                        idempotencyKey = pending.idempotencyKey,
                        symbol = pending.symbol,
                        direction = pending.direction,
                        lotSize = pending.lotSize,
                        entryPrice = fillPrice,
                        currentPrice = markPrice,
                        stopLoss = pending.stopLoss,
                        takeProfit = pending.takeProfit,
                        strategyName = pending.strategyName,
                        brokerResponse = fillMsg
                    )
                    triggeredList += pending
                }
            }
        }

        BrokerTickUpdateSummary(
            symbol = quote.symbol,
            updatedPositionsCount = updatedCount,
            triggeredPendingOrders = triggeredList,
            closedSlTpPositions = slTpClosed
        )
    }

    suspend fun modifyPositionSlTp(positionId: Long, newSl: Double?, newTp: Double?): BrokerModifyResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerModifyResult(false, "Open position not found.")
        if (pos.executionStatus == "CLOSED") {
            return BrokerModifyResult(false, "Position #${pos.brokerOrderId} is already closed.")
        }
        val refPrice = pos.currentPrice.takeIf { it > 0.0 } ?: pos.entryPrice
        val err = validateSlTp(pos.direction, refPrice, newSl, newTp)
        if (err != null) return BrokerModifyResult(false, err)

        val note = "Updated SL=${newSl?.let { SmartAlertEngine.formatPrice(it) } ?: "--"} TP=${newTp?.let { SmartAlertEngine.formatPrice(it) } ?: "--"}"
        positionManager.updateSlTp(pos, newSl, newTp, note)
        BrokerModifyResult(true, "Updated SL/TP on #${pos.brokerOrderId}.")
    }

    suspend fun closePosition(positionId: Long): BrokerCloseResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerCloseResult(false, message = "Open position not found.")
        if (pos.executionStatus == "CLOSED") {
            return BrokerCloseResult(false, message = "Position #${pos.brokerOrderId} is already closed.")
        }
        val quote = getLiveQuote(pos.symbol)
        val exitPrice = ExecutionEngine.resolveExitPrice(pos, quote)
        val realizedPnl = ProfitLossCalculator.calculatePnlUsd(
            symbol = pos.symbol,
            direction = pos.direction,
            entryPrice = pos.entryPrice,
            currentPrice = exitPrice,
            lotSize = pos.lotSize
        )
        accountManager.applyRealizedPnl(realizedPnl)
        val note = "Closed ${pos.direction} ${pos.symbol} #${pos.brokerOrderId} @ ${SmartAlertEngine.formatPrice(exitPrice)} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)."
        val closed = positionManager.markPositionClosed(pos, exitPrice, realizedPnl, note)
        tradeHistoryManager.recordClosedTrade(closed, closed.lotSize, exitPrice, realizedPnl)
        BrokerCloseResult(true, exitPrice = exitPrice, realizedPnlUsd = realizedPnl, message = note)
    }

    suspend fun partialClosePosition(positionId: Long, closeVolume: Double): BrokerCloseResult = mutex.withLock {
        val pos = positionManager.getPositionById(positionId)
            ?: return BrokerCloseResult(false, message = "Open position not found.")
        if (pos.executionStatus == "CLOSED") {
            return BrokerCloseResult(false, message = "Position #${pos.brokerOrderId} is already closed.")
        }
        val cleanVol = round(closeVolume * 100.0) / 100.0
        if (cleanVol < 0.01 || cleanVol > pos.lotSize + 1e-6) {
            return BrokerCloseResult(false, message = "Partial close volume must be between 0.01 and ${String.format(Locale.US, "%.2f", pos.lotSize)} lots.")
        }
        val remaining = round((pos.lotSize - cleanVol) * 100.0) / 100.0
        if (remaining < 0.01) {
            // Delegate full close without re-entering mutex
            val quote = getLiveQuote(pos.symbol)
            val exitPrice = ExecutionEngine.resolveExitPrice(pos, quote)
            val realizedPnl = ProfitLossCalculator.calculatePnlUsd(pos.symbol, pos.direction, pos.entryPrice, exitPrice, pos.lotSize)
            accountManager.applyRealizedPnl(realizedPnl)
            val note = "Closed ${pos.direction} ${pos.symbol} #${pos.brokerOrderId} @ ${SmartAlertEngine.formatPrice(exitPrice)} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)."
            val closed = positionManager.markPositionClosed(pos, exitPrice, realizedPnl, note)
            tradeHistoryManager.recordClosedTrade(closed, closed.lotSize, exitPrice, realizedPnl)
            return BrokerCloseResult(true, exitPrice = exitPrice, realizedPnlUsd = realizedPnl, message = note)
        }
        val quote = getLiveQuote(pos.symbol)
        val exitPrice = ExecutionEngine.resolveExitPrice(pos, quote)
        val realizedPnl = ProfitLossCalculator.calculatePnlUsd(pos.symbol, pos.direction, pos.entryPrice, exitPrice, cleanVol)
        accountManager.applyRealizedPnl(realizedPnl)
        val note = "Partially closed ${String.format(Locale.US, "%.2f", cleanVol)} lot of #${pos.brokerOrderId} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)."
        positionManager.reducePositionVolume(pos, remaining, note)
        tradeHistoryManager.recordClosedTrade(pos, cleanVol, exitPrice, realizedPnl)
        BrokerCloseResult(true, exitPrice = exitPrice, realizedPnlUsd = realizedPnl, message = note)
    }

    suspend fun closeAllPositions(): Pair<Int, Double> = mutex.withLock {
        val open = positionManager.getOpenPositions()
        var closedCount = 0
        var totalPnl = 0.0
        for (pos in open) {
            val quote = getLiveQuote(pos.symbol)
            val exitPrice = ExecutionEngine.resolveExitPrice(pos, quote)
            val realizedPnl = ProfitLossCalculator.calculatePnlUsd(pos.symbol, pos.direction, pos.entryPrice, exitPrice, pos.lotSize)
            accountManager.applyRealizedPnl(realizedPnl)
            val note = "Closed All #${pos.brokerOrderId} @ ${SmartAlertEngine.formatPrice(exitPrice)} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)"
            val closed = positionManager.markPositionClosed(pos, exitPrice, realizedPnl, note)
            tradeHistoryManager.recordClosedTrade(closed, closed.lotSize, exitPrice, realizedPnl)
            closedCount++
            totalPnl += realizedPnl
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

    /**
     * Atomically offsets opposing BUY/SELL tickets sharing the same basket using mid-price
     * Close By settlement (avoiding double spread on matched volume), then market-closes residual legs.
     */
    suspend fun closeByBasket(
        basketId: String,
        useCloseBy: Boolean = true,
        reasonLabel: String = "Basket Close"
    ): Pair<Int, Double> = mutex.withLock {
        val legs = positionManager.getOpenPositions()
            .filter { it.basketId == basketId }
            .sortedBy { it.openedAtEpochMs }
            .toMutableList()
        if (legs.isEmpty()) return 0 to 0.0

        var closedCount = 0
        var totalPnl = 0.0

        if (useCloseBy) {
            val buys = legs.filter { it.direction.equals("BUY", ignoreCase = true) }.toMutableList()
            val sells = legs.filter { it.direction.equals("SELL", ignoreCase = true) }.toMutableList()

            while (buys.isNotEmpty() && sells.isNotEmpty()) {
                val buy = buys.removeAt(0)
                val sell = sells.removeAt(0)
                val matchedVol = round(minOf(buy.lotSize, sell.lotSize) * 100.0) / 100.0
                val quote = getLiveQuote(buy.symbol)
                val midPrice = quote?.mid?.takeIf { it.isFinite() && it > 0.0 }
                    ?: ((buy.currentPrice + sell.currentPrice) / 2.0).takeIf { it.isFinite() && it > 0.0 }
                    ?: buy.entryPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: sell.entryPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: continue
                val buyPnl = ProfitLossCalculator.calculatePnlUsd(buy.symbol, "BUY", buy.entryPrice, midPrice, matchedVol)
                    .takeIf { it.isFinite() } ?: 0.0
                val sellPnl = ProfitLossCalculator.calculatePnlUsd(sell.symbol, "SELL", sell.entryPrice, midPrice, matchedVol)
                    .takeIf { it.isFinite() } ?: 0.0
                val pairPnl = (round((buyPnl + sellPnl) * 100.0) / 100.0).takeIf { it.isFinite() } ?: 0.0
                accountManager.applyRealizedPnl(pairPnl)
                totalPnl += pairPnl

                val buyNote = "$reasonLabel (Close By #${sell.brokerOrderId}) @ ${SmartAlertEngine.formatPrice(midPrice)} (${String.format(Locale.US, "%+.2f", buyPnl)} USD)"
                val sellNote = "$reasonLabel (Close By #${buy.brokerOrderId}) @ ${SmartAlertEngine.formatPrice(midPrice)} (${String.format(Locale.US, "%+.2f", sellPnl)} USD)"

                val buyRem = round((buy.lotSize - matchedVol) * 100.0) / 100.0
                if (buyRem < 0.01) {
                    val closedBuy = positionManager.markPositionClosed(buy, midPrice, buyPnl, buyNote)
                    tradeHistoryManager.recordClosedTrade(closedBuy, matchedVol, midPrice, buyPnl)
                    closedCount++
                } else {
                    val updatedBuy = positionManager.reducePositionVolume(buy, buyRem, buyNote)
                    tradeHistoryManager.recordClosedTrade(buy, matchedVol, midPrice, buyPnl)
                    buys.add(0, updatedBuy)
                }

                val sellRem = round((sell.lotSize - matchedVol) * 100.0) / 100.0
                if (sellRem < 0.01) {
                    val closedSell = positionManager.markPositionClosed(sell, midPrice, sellPnl, sellNote)
                    tradeHistoryManager.recordClosedTrade(closedSell, matchedVol, midPrice, sellPnl)
                    closedCount++
                } else {
                    val updatedSell = positionManager.reducePositionVolume(sell, sellRem, sellNote)
                    tradeHistoryManager.recordClosedTrade(sell, matchedVol, midPrice, sellPnl)
                    sells.add(0, updatedSell)
                }
            }

            // Close any remaining unmatched residual leg at market Bid/Ask
            for (pos in (buys + sells)) {
                val quote = getLiveQuote(pos.symbol)
                val exitPrice = ExecutionEngine.resolveExitPrice(pos, quote)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: pos.currentPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: pos.entryPrice
                val realizedPnl = ProfitLossCalculator.calculatePnlUsd(pos.symbol, pos.direction, pos.entryPrice, exitPrice, pos.lotSize)
                    .takeIf { it.isFinite() } ?: 0.0
                accountManager.applyRealizedPnl(realizedPnl)
                val note = "$reasonLabel (Market Residual) #${pos.brokerOrderId} @ ${SmartAlertEngine.formatPrice(exitPrice)} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)"
                val closed = positionManager.markPositionClosed(pos, exitPrice, realizedPnl, note)
                tradeHistoryManager.recordClosedTrade(closed, closed.lotSize, exitPrice, realizedPnl)
                closedCount++
                totalPnl += realizedPnl
            }
        } else {
            for (pos in legs) {
                val quote = getLiveQuote(pos.symbol)
                val exitPrice = ExecutionEngine.resolveExitPrice(pos, quote)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: pos.currentPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: pos.entryPrice
                val realizedPnl = ProfitLossCalculator.calculatePnlUsd(pos.symbol, pos.direction, pos.entryPrice, exitPrice, pos.lotSize)
                    .takeIf { it.isFinite() } ?: 0.0
                accountManager.applyRealizedPnl(realizedPnl)
                val note = "$reasonLabel #${pos.brokerOrderId} @ ${SmartAlertEngine.formatPrice(exitPrice)} (${String.format(Locale.US, "%+.2f", realizedPnl)} USD)"
                val closed = positionManager.markPositionClosed(pos, exitPrice, realizedPnl, note)
                tradeHistoryManager.recordClosedTrade(closed, closed.lotSize, exitPrice, realizedPnl)
                closedCount++
                totalPnl += realizedPnl
            }
        }

        val safeTotalPnl = (round(totalPnl * 100.0) / 100.0).takeIf { it.isFinite() } ?: 0.0
        closedCount to safeTotalPnl
    }

    fun cancelPendingOrder(orderId: String): BrokerModifyResult {
        val removed = pendingOrderManager.cancelPending(orderId)
            ?: return BrokerModifyResult(false, "Pending order #$orderId not found.")
        return BrokerModifyResult(true, "Cancelled ${removed.orderType.label} ${removed.symbol} #$orderId.")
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
