package com.sidecandle.app

import com.sidecandle.app.broker.BrokerEngine
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.hedgebot.HedgeBasketDecision
import com.sidecandle.app.hedgebot.HedgeBotCloseController
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotDefaults
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeCloseState
import com.sidecandle.app.hedgebot.HedgeCycleBrokerAdapter
import com.sidecandle.app.hedgebot.HedgeCycleCompletionSummary
import com.sidecandle.app.hedgebot.HedgePersistedCycleState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.round

class HedgeBotProfitTargetCloseTest {

    private fun leg(
        id: Long,
        direction: String,
        lotSize: Double = 0.01,
        entryPrice: Double = 2650.0,
        basketId: String = "HB-900001",
        origin: String = "BOT",
        magicNumber: Int = HedgeBotDefaults.DEFAULT_MAGIC_NUMBER,
        floatingPnlUsd: Double = 0.0,
        realizedPnlUsd: Double? = null,
        swapUsd: Double = 0.0,
        commissionUsd: Double = 0.0,
        executionStatus: String = "OPEN",
        ticketId: String = "TICKET-$id"
    ): BrokerPositionEntity = BrokerPositionEntity(
        id = id,
        idempotencyKey = "IDEM-$id",
        brokerOrderId = ticketId,
        symbol = "XAUUSD",
        direction = direction,
        lotSize = lotSize,
        entryPrice = entryPrice,
        currentPrice = entryPrice,
        stopLoss = null,
        takeProfit = null,
        floatingPnlUsd = floatingPnlUsd,
        realizedPnlUsd = realizedPnlUsd,
        executionMethod = "EXNESS_API",
        executionStatus = executionStatus,
        strategyName = "HedgeBot",
        accountMode = "DEMO",
        openedAtEpochMs = 1_000L * id,
        closedAtEpochMs = if (executionStatus == "CLOSED") 9_000L * id else null,
        updatedAtEpochMs = 1_000L * id,
        basketId = basketId,
        origin = origin,
        magicNumber = magicNumber,
        swapUsd = swapUsd,
        commissionUsd = commissionUsd
    )

    private class FakeCycleBroker(
        initialOpen: List<BrokerPositionEntity>,
        initialClosed: List<BrokerPositionEntity> = emptyList(),
        private val failCloseOnceTickets: MutableSet<String> = mutableSetOf(),
        private val pendingOnceTickets: MutableSet<String> = mutableSetOf(),
        private val onCloseAttempt: ((Int) -> Unit)? = null
    ) : HedgeCycleBrokerAdapter {
        val open = initialOpen.toMutableList()
        val closed = initialClosed.toMutableList()
        val closeCallTickets = mutableListOf<String>()
        val persistedStates = mutableListOf<HedgePersistedCycleState>()
        val completedSummaries = mutableListOf<HedgeCycleCompletionSummary>()
        val logs = mutableListOf<Pair<String, String>>()
        private var attemptCounter = 0

        override suspend fun getOpenPositions(): List<BrokerPositionEntity> = open.toList()
        override suspend fun getClosedPositions(): List<BrokerPositionEntity> = closed.toList()

        override suspend fun closeBasketLegs(
            basketId: String,
            magicNumber: Int,
            reasonLabel: String
        ): BrokerEngine.BasketCloseExecutionReport {
            attemptCounter++
            onCloseAttempt?.invoke(attemptCounter)
            val targets = open.filter {
                it.basketId == basketId && (it.magicNumber == 0 || it.origin == "MANUAL" || it.magicNumber == magicNumber)
            }
            val outcomes = mutableListOf<BrokerEngine.BasketLegCloseOutcome>()
            var confirmed = 0
            var totalPnl = 0.0

            for (pos in targets) {
                val ticket = pos.brokerOrderId
                closeCallTickets.add(ticket)
                when {
                    ticket in failCloseOnceTickets -> {
                        failCloseOnceTickets.remove(ticket)
                        outcomes.add(
                            BrokerEngine.BasketLegCloseOutcome(
                                positionId = pos.id,
                                ticketId = ticket,
                                direction = pos.direction,
                                lotSize = pos.lotSize,
                                confirmedClosed = false,
                                pendingVerification = false,
                                realizedPnlUsd = 0.0,
                                status = "FAILED",
                                message = "Simulated transient broker failure for #$ticket"
                            )
                        )
                    }
                    ticket in pendingOnceTickets -> {
                        pendingOnceTickets.remove(ticket)
                        outcomes.add(
                            BrokerEngine.BasketLegCloseOutcome(
                                positionId = pos.id,
                                ticketId = ticket,
                                direction = pos.direction,
                                lotSize = pos.lotSize,
                                confirmedClosed = false,
                                pendingVerification = true,
                                realizedPnlUsd = 0.0,
                                status = "PENDING",
                                message = "HTTP 202 pending confirmation for #$ticket"
                            )
                        )
                    }
                    else -> {
                        val net = round((pos.floatingPnlUsd + pos.swapUsd + pos.commissionUsd) * 100.0) / 100.0
                        open.removeAll { it.id == pos.id }
                        closed.add(
                            pos.copy(
                                floatingPnlUsd = 0.0,
                                realizedPnlUsd = net,
                                executionStatus = "CLOSED",
                                closedAtEpochMs = 50_000L
                            )
                        )
                        confirmed++
                        totalPnl += net
                        outcomes.add(
                            BrokerEngine.BasketLegCloseOutcome(
                                positionId = pos.id,
                                ticketId = ticket,
                                direction = pos.direction,
                                lotSize = pos.lotSize,
                                confirmedClosed = true,
                                pendingVerification = false,
                                realizedPnlUsd = net,
                                status = "CONFIRMED",
                                message = "Confirmed closed #$ticket"
                            )
                        )
                    }
                }
            }

            return BrokerEngine.BasketCloseExecutionReport(
                basketId = basketId,
                attemptedLegs = targets.size,
                confirmedClosedCount = confirmed,
                remainingOpenLegs = open.count { it.basketId == basketId },
                totalRealizedPnlUsd = round(totalPnl * 100.0) / 100.0,
                legOutcomes = outcomes
            )
        }

        override suspend fun verifyRemainingOpenLegs(basketId: String, magicNumber: Int): Int =
            open.count {
                it.basketId == basketId && (it.magicNumber == 0 || it.origin == "MANUAL" || it.magicNumber == magicNumber)
            }

        override suspend fun persistCycleState(cycleState: HedgePersistedCycleState) {
            persistedStates.add(cycleState)
        }

        override suspend fun onCycleCompleted(
            summary: HedgeCycleCompletionSummary,
            closedLegs: List<BrokerPositionEntity>
        ) {
            completedSummaries.add(summary)
        }

        override fun log(title: String, detail: String, isWarning: Boolean) {
            logs.add(title to detail)
        }
    }

    @Test
    fun `default profit target is 2_00 USD`() {
        val config = HedgeBotConfig()
        val defaults = HedgeBotEngine.buildSafeDefaults("XAUUSD")
        assertEquals(2.0, config.basketTpUsd, 0.0001)
        assertEquals(2.0, defaults.basketTpUsd, 0.0001)
    }

    @Test
    fun `scenario 1 - target 2_00 closes all 4 legs when combined profit reaches 2_00`() = runBlocking {
        // Exact example table from specification: -$5 + $3 + $2 + $2 = +$2.00
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0, includeSwapsAndCommissions = true)
        val legs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -5.00),
            leg(2, "SELL", 0.02, floatingPnlUsd = 3.00),
            leg(3, "BUY", 0.04, floatingPnlUsd = 2.00),
            leg(4, "SELL", 0.08, floatingPnlUsd = 2.00)
        )
        val basket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 15.0))
        assertEquals(2.00, basket.netBasketPnlUsd, 0.001)
        assertEquals(0.00, basket.remainingProfitToTargetUsd, 0.001)

        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid = 2650.0, ask = 2650.2)
        assertTrue(decision is HedgeBasketDecision.CloseBasket)
        assertEquals("TP", (decision as HedgeBasketDecision.CloseBasket).closeReason)

        val broker = FakeCycleBroker(legs)
        val controller = HedgeBotCloseController(broker, delayFn = {})
        val states = mutableListOf<HedgeCloseState>()
        val result = controller.executeCloseCycle("HB-900001", cfg, "TP", basket.netBasketPnlUsd) { st, _, _, _, _, _ ->
            states.add(st)
        }

        assertTrue(result.completed)
        assertEquals(0, broker.open.size)
        assertEquals(4, result.closedLegsCount)
        assertEquals(2.00, result.finalRealizedPnlUsd, 0.001)
        assertEquals(HedgeCloseState.COMPLETED, controller.closeState)
        assertEquals(
            listOf(
                HedgeCloseState.PROFIT_TARGET_REACHED,
                HedgeCloseState.CLOSING_ALL,
                HedgeCloseState.VERIFYING,
                HedgeCloseState.COMPLETED
            ),
            states
        )
    }

    @Test
    fun `scenario 2 - target 5_00 closes all when combined profit reaches 5_00`() = runBlocking {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 5.0, includeSwapsAndCommissions = true)
        val legs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -3.00, swapUsd = -0.20),
            leg(2, "SELL", 0.02, floatingPnlUsd = 8.40, commissionUsd = -0.20)
        )
        // Net = -3.00 + 8.40 - 0.20 - 0.20 = +5.00
        val basket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 15.0))
        assertEquals(5.00, basket.netBasketPnlUsd, 0.001)
        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid = 2648.0, ask = 2648.2)
        assertTrue(decision is HedgeBasketDecision.CloseBasket)

        val broker = FakeCycleBroker(legs)
        val controller = HedgeBotCloseController(broker, delayFn = {})
        val result = controller.executeCloseCycle("HB-900001", cfg, "TP", basket.netBasketPnlUsd) { _, _, _, _, _, _ -> }
        assertTrue(result.completed)
        assertEquals(5.00, result.finalRealizedPnlUsd, 0.001)
        assertEquals(0, broker.open.size)
    }

    @Test
    fun `scenario 3 - multiple BUY and SELL legs are all closed`() = runBlocking {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0)
        val legs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -4.0),
            leg(2, "SELL", 0.02, floatingPnlUsd = 2.5),
            leg(3, "BUY", 0.04, floatingPnlUsd = -1.5),
            leg(4, "SELL", 0.08, floatingPnlUsd = 3.2),
            leg(5, "BUY", 0.16, floatingPnlUsd = 2.0)
        )
        val broker = FakeCycleBroker(legs)
        val controller = HedgeBotCloseController(broker, delayFn = {})
        val result = controller.executeCloseCycle("HB-900001", cfg, "TP", 2.2) { _, _, _, _, _, _ -> }

        assertTrue(result.completed)
        assertEquals(5, result.closedLegsCount)
        assertTrue(broker.open.isEmpty())
        assertTrue(broker.closeCallTickets.containsAll(listOf("TICKET-1", "TICKET-2", "TICKET-3", "TICKET-4", "TICKET-5")))
    }

    @Test
    fun `scenario 4 - failed and pending close requests retry safely until confirmed closed`() = runBlocking {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0)
        val legs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -1.0),
            leg(2, "SELL", 0.02, floatingPnlUsd = 1.8),
            leg(3, "BUY", 0.04, floatingPnlUsd = 1.5)
        )
        val broker = FakeCycleBroker(
            initialOpen = legs,
            failCloseOnceTickets = mutableSetOf("TICKET-2"),
            pendingOnceTickets = mutableSetOf("TICKET-3")
        )
        val controller = HedgeBotCloseController(broker, delayFn = {})
        val result = controller.executeCloseCycle("HB-900001", cfg, "TP", 2.3) { _, _, _, _, _, _ -> }

        assertTrue(result.completed)
        assertEquals(2, result.attempts)
        assertEquals(0, broker.open.size)
        assertEquals(3, result.closedLegsCount)
        assertEquals(2.30, result.finalRealizedPnlUsd, 0.001)
    }

    @Test
    fun `scenario 5 - new hedging signal arriving during closing or verifying is ignored`() = runBlocking {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0, hedgeTriggerDistance = 250.0)
        val legs = listOf(
            leg(1, "BUY", 0.01, entryPrice = 2650.0, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = 2.50)
        )
        val basket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 10.0))

        // While CLOSING_ALL or VERIFYING, even if price hits adverse trigger, NEVER return OpenHedgeLeg
        val duringClosing = HedgeBotEngine.evaluateBasketAction(
            config = cfg,
            basket = basket,
            bid = 2640.0,
            ask = 2640.2,
            closeState = HedgeCloseState.CLOSING_ALL
        )
        assertTrue(duringClosing is HedgeBasketDecision.CloseBasket)

        val duringVerifying = HedgeBotEngine.evaluateBasketAction(
            config = cfg,
            basket = basket,
            bid = 2640.0,
            ask = 2640.2,
            closeState = HedgeCloseState.VERIFYING
        )
        assertTrue(duringVerifying is HedgeBasketDecision.CloseBasket)

        val broker = FakeCycleBroker(legs, failCloseOnceTickets = mutableSetOf("TICKET-1"))
        val controller = HedgeBotCloseController(broker, maxAttemptsPerBurst = 1, delayFn = {})
        val partial = controller.executeCloseCycle("HB-900001", cfg, "TP", 2.5) { _, _, _, _, _, _ -> }
        assertFalse(partial.completed)
        assertEquals(HedgeCloseState.VERIFYING, controller.closeState)
        assertFalse(controller.canOpenNewLeg())
        assertTrue(controller.shouldIgnoreHedgeSignal("HB-900001"))
        assertTrue(broker.completedSummaries.isEmpty())
    }

    @Test
    fun `scenario 6 - one leg profitable but combined cycle in loss does not close`() {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0, basketMaxLossUsd = 100.0)
        val legs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -5.00),
            leg(2, "SELL", 0.02, floatingPnlUsd = 4.00) // Individual leg > $2 target, but combined = -$1.00!
        )
        val basket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 15.0))
        assertEquals(-1.00, basket.netBasketPnlUsd, 0.001)
        assertEquals(3.00, basket.remainingProfitToTargetUsd, 0.001)

        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid = 2650.0, ask = 2650.2)
        assertFalse(decision is HedgeBasketDecision.CloseBasket)
    }

    @Test
    fun `scenario 7 - combined profit below target continues monitoring`() {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0, hedgeTriggerDistance = 250.0)
        val legs = listOf(
            leg(1, "BUY", 0.01, entryPrice = 2650.0, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = 1.80, swapUsd = -0.10, commissionUsd = -0.20)
        )
        // Net = 1.80 - 0.10 - 0.20 = 1.50 (< 2.00)
        val basket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 15.0))
        assertEquals(1.50, basket.netBasketPnlUsd, 0.001)
        assertEquals(0.50, basket.remainingProfitToTargetUsd, 0.001)

        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid = 2650.0, ask = 2650.2)
        assertEquals(HedgeBasketDecision.None, decision)
    }

    @Test
    fun `scenario 8 - restart while trades open or mid-close recovers cycle and completes`() = runBlocking {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0)
        val openLegs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -1.0),
            leg(2, "SELL", 0.02, floatingPnlUsd = 3.2)
        )

        // 8a: Restart with normal open cycle
        val brokerNormal = FakeCycleBroker(openLegs)
        val controllerNormal = HedgeBotCloseController(brokerNormal, delayFn = {})
        val resumeCloseA = controllerNormal.restoreFromPersisted(
            HedgePersistedCycleState(),
            openLegs,
            cfg
        ) { _, _, _, _, _, _ -> }
        assertFalse(resumeCloseA)
        assertEquals(HedgeCloseState.NORMAL, controllerNormal.closeState)
        assertEquals(2, controllerNormal.remainingOpenLegsToClose)

        // 8b: Restart while interrupted mid-CLOSING_ALL with legs still open
        val brokerMidClose = FakeCycleBroker(openLegs)
        val controllerMidClose = HedgeBotCloseController(brokerMidClose, delayFn = {})
        val resumeCloseB = controllerMidClose.restoreFromPersisted(
            HedgePersistedCycleState(
                activeClosingBasketId = "HB-900001",
                activeClosingReason = "TP",
                closeState = HedgeCloseState.CLOSING_ALL,
                closeAttempts = 1
            ),
            openLegs,
            cfg
        ) { _, _, _, _, _, _ -> }
        assertTrue(resumeCloseB)
        assertEquals(HedgeCloseState.VERIFYING, controllerMidClose.closeState)
        assertEquals("HB-900001", controllerMidClose.activeClosingBasketId)

        val finalRes = controllerMidClose.executeCloseCycle("HB-900001", cfg, "TP", 2.2) { _, _, _, _, _, _ -> }
        assertTrue(finalRes.completed)
        assertEquals(HedgeCloseState.COMPLETED, controllerMidClose.closeState)
        assertNull(controllerMidClose.activeClosingBasketId)
        assertNotNull(controllerMidClose.lastCompletedCycle)
    }

    @Test
    fun `prior realized cycle legs are included without double counting and foreign magic is ignored`() {
        val cfg = HedgeBotConfig(isEnabled = true, basketTpUsd = 2.0, magicNumber = 202602, includeSwapsAndCommissions = true)
        val openLegs = listOf(
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, floatingPnlUsd = -2.00, swapUsd = -0.25, commissionUsd = -0.15),
            leg(2, "SELL", 0.02, magicNumber = 202602, floatingPnlUsd = 3.00),
            // Foreign bot leg with different magic number must NOT pollute this cycle!
            leg(99, "BUY", 0.10, magicNumber = 999999, floatingPnlUsd = 50.00)
        )
        val closedLegs = listOf(
            leg(3, "BUY", 0.01, magicNumber = 202602, executionStatus = "CLOSED", realizedPnlUsd = 1.40, ticketId = "CLOSED-3"),
            // Duplicate of open leg 1 (must NEVER double-count!)
            leg(1, "BUY", 0.01, origin = "MANUAL", magicNumber = 0, executionStatus = "CLOSED", realizedPnlUsd = 99.00, ticketId = "TICKET-1")
        )

        val basket = requireNotNull(
            HedgeBotEngine.buildActiveBasket(
                config = cfg,
                openPositions = openLegs,
                currentSpreadPoints = 15.0,
                closedPositions = closedLegs
            )
        )
        assertEquals(2, basket.totalLegs)
        assertEquals(1.40, basket.closedLegsRealizedPnlUsd, 0.001)
        // Net = (-2.00 + 3.00) + (-0.25 - 0.15) + 1.40 = 2.00
        assertEquals(2.00, basket.netBasketPnlUsd, 0.001)
        assertEquals(0.00, basket.remainingProfitToTargetUsd, 0.001)
    }

    @Test
    fun `account currency conversion converts USC EUR GBP JPY accurately to USD`() {
        val fx: (String) -> Double? = { pair ->
            when (pair) {
                "EURUSD" -> 1.10
                "GBPUSD" -> 1.25
                "USDJPY" -> 150.0
                else -> null
            }
        }
        assertEquals(1.0, HedgeBotEngine.resolveAccountCurrencyToUsdRate("USD", fx), 0.0001)
        assertEquals(0.01, HedgeBotEngine.resolveAccountCurrencyToUsdRate("USC", fx), 0.0001)
        assertEquals(1.10, HedgeBotEngine.resolveAccountCurrencyToUsdRate("EUR", fx), 0.0001)
        assertEquals(1.25, HedgeBotEngine.resolveAccountCurrencyToUsdRate("GBP", fx), 0.0001)
        assertEquals(1.0 / 150.0, HedgeBotEngine.resolveAccountCurrencyToUsdRate("JPY", fx), 0.00001)

        assertEquals(2.00, HedgeBotEngine.convertAmountToUsd(200.0, HedgeBotEngine.resolveAccountCurrencyToUsdRate("USC", fx)), 0.001)
        assertEquals(2.20, HedgeBotEngine.convertAmountToUsd(2.0, HedgeBotEngine.resolveAccountCurrencyToUsdRate("EUR", fx)), 0.001)
    }
}
