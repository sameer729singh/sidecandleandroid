package com.sidecandle.app.broker

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.marketdata.LiveQuoteTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SideCandleBrokerEngineTest {

    @Test
    fun marginCalculatorComputesCorrectNotionalAndFreeMargin() {
        // XAUUSD: 100 oz * 2500 * 0.10 lot = $25,000 notional / 200 leverage = $125.00
        assertEquals(125.0, MarginCalculator.requiredMarginUsd("XAUUSD", 2500.0, 0.10, 200), 0.01)
        // BTCUSDT: 1 BTC * 90000 * 0.02 lot = $1,800 / 100 leverage = $18.00
        assertEquals(18.0, MarginCalculator.requiredMarginUsd("BTCUSDT", 90_000.0, 0.02, 100), 0.01)
        // USDJPY: 100,000 * 0.01 lot / 200 = $5.00
        assertEquals(5.0, MarginCalculator.requiredMarginUsd("USDJPY", 150.0, 0.01, 200), 0.01)

        assertEquals(9_875.0, MarginCalculator.freeMarginUsd(10_000.0, 125.0), 0.01)
        assertEquals(8_000.0, MarginCalculator.marginLevelPercent(10_000.0, 125.0)!!, 0.01)
        assertNull(MarginCalculator.marginLevelPercent(10_000.0, 0.0))
    }

    @Test
    fun profitLossCalculatorHandlesBuySellSpreadAndTradeEstimates() {
        // BUY XAUUSD +$10 on 0.10 lot (100 oz contract) = +$100
        assertEquals(100.0, ProfitLossCalculator.calculatePnlUsd("XAUUSD", "BUY", 2650.0, 2660.0, 0.10), 0.01)
        // SELL XAUUSD -$10 favorable move on 0.10 lot = +$100
        assertEquals(100.0, ProfitLossCalculator.calculatePnlUsd("XAUUSD", "SELL", 2650.0, 2640.0, 0.10), 0.01)
        // Spread cost: $0.24 * 100 * 0.10 = $2.40
        assertEquals(2.40, ProfitLossCalculator.calculateSpreadCostUsd("XAUUSD", 2649.88, 2650.12, 0.10), 0.01)

        val est = ProfitLossCalculator.estimateTrade(
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.10,
            entryPrice = 2650.0,
            bid = 2649.88,
            ask = 2650.12,
            stopLoss = 2640.0,
            takeProfit = 2670.0,
            leverage = 200
        )
        assertEquals(132.5, est.estimatedMarginUsd, 0.01)
        assertEquals(-100.0, est.estimatedSlPnlUsd!!, 0.01)
        assertEquals(200.0, est.estimatedTpPnlUsd!!, 0.01)
    }

    @Test
    fun executionEngineSimulatesSpreadFillAndTriggersSlTp() {
        val tick = LiveQuoteTick(
            symbol = "XAUUSD",
            lastPrice = 2650.0,
            bid = 2649.88,
            ask = 2650.12,
            timestampEpochMs = 1_735_000_000_000L,
            providerId = "binance"
        )
        val quote = ExecutionEngine.toBrokerQuote("XAUUSD", tick)!!
        assertEquals(2649.88, quote.bid, 0.001)
        assertEquals(2650.12, quote.ask, 0.001)

        val buyFill = ExecutionEngine.simulateFill("BUY", "XAUUSD", 0.05, quote)
        assertEquals(2650.12, buyFill.fillPrice, 0.001)
        val sellFill = ExecutionEngine.simulateFill("SELL", "XAUUSD", 0.05, quote)
        assertEquals(2649.88, sellFill.fillPrice, 0.001)

        val buyPos = BrokerPositionEntity(
            id = 1L,
            brokerOrderId = "SC-1",
            idempotencyKey = "k-1",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.05,
            entryPrice = 2650.12,
            currentPrice = 2650.0,
            stopLoss = 2645.0,
            takeProfit = 2660.0,
            floatingPnlUsd = 0.0,
            realizedPnlUsd = null,
            executionMethod = BrokerExecutionMode.PAPER_SIMULATION.name,
            accountMode = "DEMO",
            strategyName = "Manual",
            executionStatus = "OPEN"
        )
        assertNull(ExecutionEngine.checkSlTpTrigger(buyPos, bid = 2652.0, ask = 2652.2))
        val slHit = ExecutionEngine.checkSlTpTrigger(buyPos, bid = 2644.9, ask = 2645.1)
        assertEquals("STOP_LOSS", slHit?.reason)
        val tpHit = ExecutionEngine.checkSlTpTrigger(buyPos, bid = 2660.1, ask = 2660.3)
        assertEquals("TAKE_PROFIT", tpHit?.reason)

        val sellPos = buyPos.copy(id = 2L, direction = "SELL", stopLoss = 2655.0, takeProfit = 2640.0)
        assertEquals("STOP_LOSS", ExecutionEngine.checkSlTpTrigger(sellPos, bid = 2654.8, ask = 2655.1)?.reason)
        assertEquals("TAKE_PROFIT", ExecutionEngine.checkSlTpTrigger(sellPos, bid = 2639.7, ask = 2639.9)?.reason)
    }

    @Test
    fun pendingOrderManagerValidatesAndTriggersAllFourOrderTypes() {
        val manager = PendingOrderManager(context = null)

        // Placement validation
        assertNotNull(PendingOrderManager.validatePendingPlacement(OrderExecutionType.BUY_LIMIT, 2660.0, 2649.8, 2650.2))
        assertNull(PendingOrderManager.validatePendingPlacement(OrderExecutionType.BUY_LIMIT, 2640.0, 2649.8, 2650.2))
        assertNotNull(PendingOrderManager.validatePendingPlacement(OrderExecutionType.SELL_LIMIT, 2640.0, 2649.8, 2650.2))
        assertNull(PendingOrderManager.validatePendingPlacement(OrderExecutionType.SELL_LIMIT, 2660.0, 2649.8, 2650.2))
        assertNull(PendingOrderManager.validatePendingPlacement(OrderExecutionType.BUY_STOP, 2660.0, 2649.8, 2650.2))
        assertNull(PendingOrderManager.validatePendingPlacement(OrderExecutionType.SELL_STOP, 2640.0, 2649.8, 2650.2))

        manager.addPending(
            BrokerPendingOrder(
                orderId = "P-BL",
                symbol = "XAUUSD",
                direction = "BUY",
                orderType = OrderExecutionType.BUY_LIMIT,
                lotSize = 0.05,
                entryPrice = 2640.0
            )
        )
        manager.addPending(
            BrokerPendingOrder(
                orderId = "P-SL",
                symbol = "XAUUSD",
                direction = "SELL",
                orderType = OrderExecutionType.SELL_LIMIT,
                lotSize = 0.05,
                entryPrice = 2660.0
            )
        )
        manager.addPending(
            BrokerPendingOrder(
                orderId = "P-BS",
                symbol = "XAUUSD",
                direction = "BUY",
                orderType = OrderExecutionType.BUY_STOP,
                lotSize = 0.05,
                entryPrice = 2670.0
            )
        )
        manager.addPending(
            BrokerPendingOrder(
                orderId = "P-SS",
                symbol = "XAUUSD",
                direction = "SELL",
                orderType = OrderExecutionType.SELL_STOP,
                lotSize = 0.05,
                entryPrice = 2630.0
            )
        )
        assertEquals(4, manager.listPending().size)

        // Price drops to 2639.9 -> triggers BUY_LIMIT only
        val hit1 = manager.popTriggeredOrders("XAUUSD", bid = 2639.7, ask = 2639.9)
        assertEquals(listOf("P-BL"), hit1.map { it.orderId })

        // Price drops to 2629.5 -> triggers SELL_STOP
        val hit2 = manager.popTriggeredOrders("XAUUSD", bid = 2629.5, ask = 2629.8)
        assertEquals(listOf("P-SS"), hit2.map { it.orderId })

        // Price rallies to 2661.0 -> triggers SELL_LIMIT
        val hit3 = manager.popTriggeredOrders("XAUUSD", bid = 2661.0, ask = 2661.3)
        assertEquals(listOf("P-SL"), hit3.map { it.orderId })

        // Cancel remaining BUY_STOP
        assertNotNull(manager.cancelPending("P-BS"))
        assertTrue(manager.listPending().isEmpty())
    }

    @Test
    fun accountManagerTracksBalanceEquityMarginAndReset() {
        val accountManager = AccountManager(context = null)
        accountManager.configurePaperAccount(
            newInitialBalanceUsd = 5_000.0,
            newLeverage = 500,
            resetCurrentBalance = true
        )
        assertEquals(5_000.0, accountManager.getBalanceUsd(), 0.01)
        assertEquals(500, accountManager.getLeverage())

        accountManager.applyRealizedPnl(250.0)
        assertEquals(5_250.0, accountManager.getBalanceUsd(), 0.01)
        assertEquals(250.0, accountManager.getClosedPnlUsd(), 0.01)

        val openPos = listOf(
            BrokerPositionEntity(
                id = 1L,
                brokerOrderId = "SC-10",
                idempotencyKey = "k-10",
                symbol = "XAUUSD",
                direction = "BUY",
                lotSize = 0.10,
                entryPrice = 2500.0,
                currentPrice = 2510.0,
                stopLoss = null,
                takeProfit = null,
                floatingPnlUsd = 100.0,
                realizedPnlUsd = null,
                executionMethod = BrokerExecutionMode.PAPER_SIMULATION.name,
                accountMode = "DEMO",
                strategyName = "Manual",
                executionStatus = "OPEN"
            )
        )
        val snap = accountManager.buildSnapshot(openPos, pendingOrdersCount = 1)
        assertEquals(5_250.0, snap.balance, 0.01)
        assertEquals(5_350.0, snap.equity, 0.01)
        assertEquals(50.0, snap.usedMargin, 0.01) // 25000 / 500
        assertEquals(5_300.0, snap.freeMargin, 0.01)
        assertEquals(250.0, snap.closedPnlUsd, 0.01)
        assertEquals(1, snap.openPositionsCount)
        assertEquals(1, snap.pendingOrdersCount)
    }

    @Test
    fun orderManagerIdempotencyAndExecutionEngineSlTpTriggers() {
        val orderManager = OrderManager()
        assertFalse(orderManager.isDuplicate("idem-1"))
        assertTrue(orderManager.registerIdempotencyKey("idem-1"))
        assertTrue(orderManager.isDuplicate("idem-1"))
        assertFalse(orderManager.registerIdempotencyKey("idem-1"))
        val id1 = orderManager.nextOrderId("SC")
        val id2 = orderManager.nextOrderId("SC")
        assertTrue(id1.startsWith("SC-") && id1 != id2)

        val buyPos = BrokerPositionEntity(
            id = 2L,
            brokerOrderId = id1,
            idempotencyKey = "idem-buy",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.10,
            entryPrice = 2650.0,
            currentPrice = 2650.0,
            stopLoss = 2640.0,
            takeProfit = 2670.0,
            floatingPnlUsd = 0.0,
            realizedPnlUsd = null,
            executionMethod = BrokerExecutionMode.PAPER_SIMULATION.name,
            accountMode = "DEMO",
            strategyName = "Manual",
            executionStatus = "OPEN"
        )
        assertNull(ExecutionEngine.checkSlTpTrigger(buyPos, bid = 2655.0, ask = 2655.3))
        assertEquals("STOP_LOSS", ExecutionEngine.checkSlTpTrigger(buyPos, bid = 2639.5, ask = 2639.8)?.reason)
        assertEquals("TAKE_PROFIT", ExecutionEngine.checkSlTpTrigger(buyPos, bid = 2670.5, ask = 2670.8)?.reason)

        val sellPos = buyPos.copy(id = 3L, direction = "SELL", stopLoss = 2660.0, takeProfit = 2630.0)
        assertEquals("STOP_LOSS", ExecutionEngine.checkSlTpTrigger(sellPos, bid = 2660.2, ask = 2660.5)?.reason)
        assertEquals("TAKE_PROFIT", ExecutionEngine.checkSlTpTrigger(sellPos, bid = 2629.2, ask = 2629.5)?.reason)
    }
}
