package com.sidecandle.app

import com.sidecandle.app.broker.BrokerEngine
import com.sidecandle.app.broker.PositionManager
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.AutomationLogDao
import com.sidecandle.app.db.BacktestReportDao
import com.sidecandle.app.db.BotVersionDao
import com.sidecandle.app.db.BrokerPositionDao
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.BrokerSignalDao
import com.sidecandle.app.db.CachedCandleDao
import com.sidecandle.app.db.ChartConfigDao
import com.sidecandle.app.db.ChartDrawingDao
import com.sidecandle.app.db.CustomStrategyDao
import com.sidecandle.app.db.CustomStrategyLogDao
import com.sidecandle.app.db.LiveActivityLogDao
import com.sidecandle.app.db.MarketInstrumentDao
import com.sidecandle.app.db.MonitoringDiagnosticLogDao
import com.sidecandle.app.db.PaperTradeDao
import com.sidecandle.app.db.RecordedCandleDao
import com.sidecandle.app.db.StrategyDao
import com.sidecandle.app.db.TradeHistoryDao
import com.sidecandle.app.db.TradingAlertDao
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.exnessapi.ExnessPosition
import com.sidecandle.app.hedgebot.HedgeBasketDecision
import com.sidecandle.app.hedgebot.HedgeBotCloseController
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotDefaults
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotMode
import com.sidecandle.app.hedgebot.HedgeCloseState
import com.sidecandle.app.hedgebot.HedgeCycleBrokerAdapter
import com.sidecandle.app.hedgebot.HedgeCycleCompletionSummary
import com.sidecandle.app.hedgebot.HedgeEditValidation
import com.sidecandle.app.hedgebot.HedgePersistedCycleState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant

class HedgeBotMultiGroupTrackingTest {

    private fun leg(
        id: Long,
        basketId: String,
        symbol: String = "XAUUSD",
        direction: String,
        lotSize: Double,
        entryPrice: Double,
        currentPrice: Double = entryPrice,
        floatingPnlUsd: Double = 0.0,
        realizedPnlUsd: Double? = null,
        swapUsd: Double = 0.0,
        commissionUsd: Double = 0.0,
        openedAtEpochMs: Long = 10_000L * id,
        origin: String = "BOT",
        magicNumber: Int = HedgeBotDefaults.DEFAULT_MAGIC_NUMBER,
        executionStatus: String = "OPEN",
        ticketId: String = "TKT-$id",
        idempotencyKey: String = "HB-LEG-$basketId-L$id",
        brokerResponse: String = "Synced • $basketId-L$id",
        strategyName: String = "HedgeBot"
    ): BrokerPositionEntity = BrokerPositionEntity(
        id = id,
        idempotencyKey = idempotencyKey,
        brokerOrderId = ticketId,
        symbol = symbol,
        direction = direction,
        lotSize = lotSize,
        entryPrice = entryPrice,
        currentPrice = currentPrice,
        stopLoss = null,
        takeProfit = null,
        floatingPnlUsd = floatingPnlUsd,
        realizedPnlUsd = realizedPnlUsd,
        executionMethod = "EXNESS_API",
        executionStatus = executionStatus,
        strategyName = strategyName,
        brokerResponse = brokerResponse,
        accountMode = "DEMO",
        openedAtEpochMs = openedAtEpochMs,
        closedAtEpochMs = if (executionStatus == "CLOSED") openedAtEpochMs + 5_000L else null,
        updatedAtEpochMs = openedAtEpochMs,
        basketId = basketId,
        origin = origin,
        magicNumber = magicNumber,
        swapUsd = swapUsd,
        commissionUsd = commissionUsd
    )

    private inline fun <reified T> stubDao(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java)
    ) { _, method, _ ->
        when {
            method.returnType == Flow::class.java -> emptyFlow<Any>()
            method.returnType == List::class.java -> emptyList<Any>()
            method.returnType == Int::class.java -> 0
            method.returnType == Long::class.java -> 0L
            method.returnType == Boolean::class.java -> false
            method.returnType == Double::class.java -> 0.0
            else -> Unit
        }
    } as T

    private class InMemoryPositionDao : BrokerPositionDao {
        val items = mutableListOf<BrokerPositionEntity>()
        private var nextId = 1L

        override fun observeAll(): Flow<List<BrokerPositionEntity>> = MutableStateFlow(items.toList())
        override fun observeOpen(): Flow<List<BrokerPositionEntity>> =
            MutableStateFlow(items.filter { it.executionStatus in setOf("OPEN", "MODIFIED", "PENDING") })
        override fun observeClosed(): Flow<List<BrokerPositionEntity>> =
            MutableStateFlow(items.filter { it.executionStatus in setOf("CLOSED", "REJECTED") })
        override suspend fun getOpenSnapshot(): List<BrokerPositionEntity> =
            items.filter { it.executionStatus in setOf("OPEN", "MODIFIED", "PENDING") }
        override suspend fun getClosedSnapshot(): List<BrokerPositionEntity> =
            items.filter { it.executionStatus in setOf("CLOSED", "REJECTED") }
        override suspend fun findByIdempotencyKey(key: String): BrokerPositionEntity? =
            items.firstOrNull { it.idempotencyKey == key }
        override suspend fun findByBrokerOrderId(orderId: String): BrokerPositionEntity? =
            items.firstOrNull { it.brokerOrderId == orderId }
        override suspend fun getById(id: Long): BrokerPositionEntity? = items.firstOrNull { it.id == id }
        override suspend fun upsert(position: BrokerPositionEntity): Long {
            val id = if (position.id > 0L) position.id else nextId++
            items.removeAll { it.id == id }
            items.add(position.copy(id = id))
            return id
        }
        override suspend fun updateSlTp(id: Long, stopLoss: Double?, takeProfit: Double?, brokerResponse: String, updatedAt: Long) = Unit
        override suspend fun updateMarketMark(id: Long, currentPrice: Double, floatingPnlUsd: Double, updatedAt: Long) = Unit
        override suspend fun attachToBasket(id: Long, basketId: String?, origin: String, magicNumber: Int, updatedAt: Long) = Unit
        override suspend fun markClosed(id: Long, exitPrice: Double, realizedPnlUsd: Double, brokerResponse: String, closedAt: Long) = Unit
        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
        }
    }

    private fun buildRepo(positionDao: BrokerPositionDao): SideCandleRepository = SideCandleRepository(
        chartConfigDao = stubDao<ChartConfigDao>(),
        strategyDao = stubDao<StrategyDao>(),
        tradeHistoryDao = stubDao<TradeHistoryDao>(),
        automationLogDao = stubDao<AutomationLogDao>(),
        liveActivityLogDao = stubDao<LiveActivityLogDao>(),
        tradingAlertDao = stubDao<TradingAlertDao>(),
        customStrategyDao = stubDao<CustomStrategyDao>(),
        recordedCandleDao = stubDao<RecordedCandleDao>(),
        backtestReportDao = stubDao<BacktestReportDao>(),
        paperTradeDao = stubDao<PaperTradeDao>(),
        customStrategyLogDao = stubDao<CustomStrategyLogDao>(),
        brokerSignalDao = stubDao<BrokerSignalDao>(),
        brokerPositionDao = positionDao,
        marketInstrumentDao = stubDao<MarketInstrumentDao>(),
        cachedCandleDao = stubDao<CachedCandleDao>(),
        chartDrawingDao = stubDao<ChartDrawingDao>(),
        diagnosticLogDao = stubDao<MonitoringDiagnosticLogDao>(),
        botVersionDao = stubDao<BotVersionDao>()
    )

    @Test
    fun `detects all 7 open legs regardless of input order or opening time`() {
        val cfg = HedgeBotConfig(
            isEnabled = true,
            symbol = "XAUUSD",
            maxHedgeLegs = 0, // unlimited
            maxOpenPositions = 0, // unlimited
            maxTotalBasketLots = 50.0,
            basketTpUsd = 100.0
        )
        // Intentionally scrambled order (newest/middle/oldest mixed)
        val open = listOf(
            leg(7, "HB-100001", direction = "BUY", lotSize = 0.64, entryPrice = 2635.0, openedAtEpochMs = 70_000L, ticketId = "10007"),
            leg(3, "HB-100001", direction = "BUY", lotSize = 0.04, entryPrice = 2645.0, openedAtEpochMs = 30_000L, ticketId = "10003"),
            leg(1, "HB-100001", direction = "BUY", lotSize = 0.01, entryPrice = 2650.0, openedAtEpochMs = 10_000L, origin = "MANUAL", magicNumber = 0, ticketId = "10001"),
            leg(5, "HB-100001", direction = "BUY", lotSize = 0.16, entryPrice = 2640.0, openedAtEpochMs = 50_000L, ticketId = "10005"),
            leg(2, "HB-100001", direction = "SELL", lotSize = 0.02, entryPrice = 2647.5, openedAtEpochMs = 20_000L, ticketId = "10002"),
            leg(6, "HB-100001", direction = "SELL", lotSize = 0.32, entryPrice = 2637.5, openedAtEpochMs = 60_000L, ticketId = "10006"),
            leg(4, "HB-100001", direction = "SELL", lotSize = 0.08, entryPrice = 2642.5, openedAtEpochMs = 40_000L, ticketId = "10004")
        )

        val baskets = HedgeBotEngine.buildAllActiveBaskets(
            config = cfg,
            openPositions = open,
            currentSpreadPoints = 15.0,
            bid = 2636.0,
            ask = 2636.2,
            includeAllSymbols = true
        )

        assertEquals(1, baskets.size)
        val basket = baskets.single()
        assertEquals(7, basket.totalLegs)
        assertEquals(7, basket.trackedLegs.size)
        assertEquals("10001", basket.originalTradeId)
        assertEquals(listOf("10001", "10002", "10003", "10004", "10005", "10006", "10007"), basket.trackedLegs.map { it.ticketId })
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), basket.trackedLegs.map { it.legNumber })
        assertEquals(1.27, basket.totalOpenLots, 0.001)
        assertEquals(7, basket.currentMaxLegNumber)
        // Next leg is Leg 8 SELL (not capped at 2!)
        assertEquals("SELL", basket.nextDirection)
        assertEquals(1.28, basket.nextLotSize, 0.001)

        // Verify full tracked leg metadata fields on Leg 5
        val leg5 = basket.trackedLegs[4]
        assertEquals("10005", leg5.ticketId)
        assertEquals("BUY", leg5.direction)
        assertEquals(0.16, leg5.lotSize, 0.0001)
        assertEquals(2640.0, leg5.entryPrice, 0.001)
        assertEquals(2636.0, leg5.currentPrice, 0.001)
        assertEquals(50_000L, leg5.openedAtEpochMs)
        assertEquals("10001", leg5.parentTradeId)
        assertEquals("10001", leg5.originalTradeId)
        assertEquals("HB-100001", leg5.groupId)
        assertEquals("BOT", leg5.origin)
        assertTrue(leg5.floatingPnlUsd < 0.0)
    }

    @Test
    fun `DEFENSIVE_LOCK no longer hardcodes a 2 leg cap and default maxOpenPositions is unlimited`() {
        assertEquals(0, HedgeBotDefaults.DEFAULT_MAX_OPEN_POSITIONS)
        assertEquals(0, HedgeBotMode.DEFENSIVE_LOCK.defaultMaxLegs)

        val unlimitedDefLock = HedgeBotConfig(
            hedgeMode = HedgeBotMode.DEFENSIVE_LOCK,
            maxHedgeLegs = 0
        )
        assertTrue(unlimitedDefLock.isUnlimitedLegs)
        assertEquals(Int.MAX_VALUE, unlimitedDefLock.effectiveMaxLegs)
        assertEquals("∞", unlimitedDefLock.formatMaxLegsLabel())

        val sixLegDefLock = HedgeBotConfig(
            hedgeMode = HedgeBotMode.DEFENSIVE_LOCK,
            maxHedgeLegs = 6
        )
        assertFalse(sixLegDefLock.isUnlimitedLegs)
        assertEquals(6, sixLegDefLock.effectiveMaxLegs)
        assertEquals("6", sixLegDefLock.formatMaxLegsLabel())

        val validation = HedgeBotEngine.validateSettingEdit(
            oldConfig = unlimitedDefLock,
            proposed = sixLegDefLock,
            activeBasket = null,
            otherBotMagicNumbers = emptySet(),
            isLiveMode = false,
            bypassRiskConfirm = true
        )
        assertTrue(validation is HedgeEditValidation.Allowed)
        assertEquals(6, (validation as HedgeEditValidation.Allowed).sanitizedConfig.maxHedgeLegs)
    }

    @Test
    fun `tracks multiple hedging groups independently across same and different symbols without mixing`() {
        val cfg = HedgeBotConfig(
            isEnabled = true,
            symbol = "XAUUSD",
            maxHedgeLegs = 0,
            maxTotalBasketLots = 10.0,
            basketTpUsd = 5.0
        )
        val open = listOf(
            // Group 1 on XAUUSD (3 legs)
            leg(1, "HB-100001", "XAUUSD", "BUY", 0.01, 2650.0, openedAtEpochMs = 1_000L, origin = "MANUAL", magicNumber = 0, ticketId = "G1-1", idempotencyKey = "HB-LEG-HB-100001-L1", brokerResponse = "HB-100001-L1"),
            leg(2, "HB-100001", "XAUUSD", "SELL", 0.02, 2647.5, openedAtEpochMs = 2_000L, ticketId = "G1-2", idempotencyKey = "HB-LEG-HB-100001-L2", brokerResponse = "HB-100001-L2"),
            leg(3, "HB-100001", "XAUUSD", "BUY", 0.04, 2650.0, openedAtEpochMs = 3_000L, ticketId = "G1-3", idempotencyKey = "HB-LEG-HB-100001-L3", brokerResponse = "HB-100001-L3"),
            // Group 2 on XAUUSD (2 legs — separate original trade!)
            leg(4, "HB-200002", "XAUUSD", "SELL", 0.02, 2660.0, openedAtEpochMs = 4_000L, origin = "MANUAL", magicNumber = 0, ticketId = "G2-1", idempotencyKey = "HB-LEG-HB-200002-L1", brokerResponse = "HB-200002-L1"),
            leg(5, "HB-200002", "XAUUSD", "BUY", 0.04, 2662.5, openedAtEpochMs = 5_000L, ticketId = "G2-2", idempotencyKey = "HB-LEG-HB-200002-L2", brokerResponse = "HB-200002-L2"),
            // Group 3 on EURUSD (3 legs)
            leg(6, "HB-300003", "EURUSD", "BUY", 0.10, 1.0800, openedAtEpochMs = 6_000L, origin = "MANUAL", magicNumber = 0, ticketId = "G3-1", idempotencyKey = "HB-LEG-HB-300003-L1", brokerResponse = "HB-300003-L1"),
            leg(7, "HB-300003", "EURUSD", "SELL", 0.20, 1.0780, openedAtEpochMs = 7_000L, ticketId = "G3-2", idempotencyKey = "HB-LEG-HB-300003-L2", brokerResponse = "HB-300003-L2"),
            leg(8, "HB-300003", "EURUSD", "BUY", 0.40, 1.0805, openedAtEpochMs = 8_000L, ticketId = "G3-3", idempotencyKey = "HB-LEG-HB-300003-L3", brokerResponse = "HB-300003-L3")
        )

        val baskets = HedgeBotEngine.buildAllActiveBaskets(
            config = cfg,
            openPositions = open,
            currentSpreadPoints = 10.0,
            includeAllSymbols = true,
            quoteLookup = { sym ->
                when (sym) {
                    "XAUUSD" -> Triple(2651.0, 2651.2, 20.0)
                    "EURUSD" -> Triple(1.0810, 1.0812, 2.0)
                    else -> null
                }
            }
        )

        assertEquals(3, baskets.size)
        assertEquals(listOf("HB-100001", "HB-200002", "HB-300003"), baskets.map { it.basketId })

        val g1 = baskets[0]
        assertEquals("XAUUSD", g1.symbol)
        assertEquals("G1-1", g1.originalTradeId)
        assertEquals(listOf("G1-1", "G1-2", "G1-3"), g1.trackedLegs.map { it.ticketId })
        assertTrue(g1.trackedLegs.all { it.groupId == "HB-100001" && it.originalTradeId == "G1-1" })
        assertEquals(2651.0, g1.trackedLegs[0].currentPrice, 0.001) // BUY marked at bid

        val g2 = baskets[1]
        assertEquals("XAUUSD", g2.symbol)
        assertEquals("G2-1", g2.originalTradeId)
        assertEquals(listOf("G2-1", "G2-2"), g2.trackedLegs.map { it.ticketId })
        assertTrue(g2.trackedLegs.all { it.groupId == "HB-200002" && it.originalTradeId == "G2-1" })
        assertEquals(2651.2, g2.trackedLegs[0].currentPrice, 0.001) // SELL marked at ask

        val g3 = baskets[2]
        assertEquals("EURUSD", g3.symbol)
        assertEquals("G3-1", g3.originalTradeId)
        assertEquals(listOf("G3-1", "G3-2", "G3-3"), g3.trackedLegs.map { it.ticketId })
        assertTrue(g3.trackedLegs.all { it.groupId == "HB-300003" && it.originalTradeId == "G3-1" })
        assertEquals(1.0810, g3.trackedLegs[0].currentPrice, 0.0001)
    }

    @Test
    fun `manual close of Leg 1 preserves originalTradeId and closing Leg 2 yields non-colliding L4`() {
        val cfg = HedgeBotConfig(
            isEnabled = true,
            symbol = "XAUUSD",
            hedgeTriggerDistance = 250.0, // $2.50 on gold
            maxHedgeLegs = 0,
            maxTotalBasketLots = 10.0,
            basketTpUsd = 100.0
        )
        // Leg 1 and Leg 2 were manually closed; Leg 3 is still open.
        val closed = listOf(
            leg(1, "HB-555555", direction = "BUY", lotSize = 0.01, entryPrice = 2650.0, openedAtEpochMs = 1_000L, origin = "MANUAL", magicNumber = 0, executionStatus = "CLOSED", realizedPnlUsd = -2.50, ticketId = "ORIG-555", idempotencyKey = "HB-LEG-HB-555555-L1", brokerResponse = "HB-555555-L1"),
            leg(2, "HB-555555", direction = "SELL", lotSize = 0.02, entryPrice = 2647.5, openedAtEpochMs = 2_000L, executionStatus = "CLOSED", realizedPnlUsd = 1.25, ticketId = "LEG2-555", idempotencyKey = "HB-LEG-HB-555555-L2", brokerResponse = "HB-555555-L2")
        )
        val open = listOf(
            leg(3, "HB-555555", direction = "BUY", lotSize = 0.04, entryPrice = 2650.0, openedAtEpochMs = 3_000L, floatingPnlUsd = -5.0, ticketId = "LEG3-555", idempotencyKey = "HB-LEG-HB-555555-L3", brokerResponse = "HB-555555-L3")
        )

        val basket = requireNotNull(
            HedgeBotEngine.buildAllActiveBaskets(cfg, open, currentSpreadPoints = 10.0, closedPositions = closed, includeAllSymbols = true).singleOrNull()
        )
        assertEquals(1, basket.totalLegs)
        assertEquals("ORIG-555", basket.originalTradeId)
        assertEquals("ORIG-555", basket.trackedLegs.single().originalTradeId)
        assertEquals("ORIG-555", basket.trackedLegs.single().parentTradeId)
        assertEquals(3, basket.trackedLegs.single().legNumber)
        assertEquals(3, basket.currentMaxLegNumber)
        assertEquals(-1.25, basket.closedLegsRealizedPnlUsd, 0.001)
        assertEquals(-6.25, basket.netBasketPnlUsd, 0.001)

        // Price drops to trigger next SELL leg -> must be L4 (NOT L2 or L3!)
        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid = 2647.0, ask = 2647.2)
        assertTrue(decision is HedgeBasketDecision.OpenHedgeLeg)
        val openLeg = decision as HedgeBasketDecision.OpenHedgeLeg
        assertEquals(4, openLeg.legNumber)
        assertEquals("HB-555555-L4", openLeg.uniqueLegId)
        assertEquals("SELL", openLeg.direction)
    }

    @Test
    fun `reconcileWithExness restores groupId origin magic and leg number from comments and preserves on update`() = runBlocking {
        val dao = InMemoryPositionDao()
        val pm = PositionManager(buildRepo(dao))
        val ts = Instant.parse("2026-12-30T12:00:00Z").toEpochMilli()

        val exnessSnapshot = listOf(
            ExnessPosition(
                positionId = "88001",
                instrument = "XAUUSDm",
                direction = "buy",
                volume = "0.01",
                openPrice = "2650.00",
                state = "open",
                createTime = "2026-12-30T11:50:00Z",
                comment = "HB HB-777888-L1"
            ),
            ExnessPosition(
                positionId = "88002",
                instrument = "XAUUSDm",
                direction = "sell",
                volume = "0.02",
                openPrice = "2647.50",
                state = "open",
                createTime = "2026-12-30T11:55:00Z",
                comment = "HB HB-777888-L3"
            )
        )

        pm.reconcileWithExness(
            exnessOpenPositions = exnessSnapshot,
            exnessDeals = emptyList(),
            lastSyncMs = ts,
            accountMode = AccountMode.REAL,
            accountId = "456789",
            defaultHedgeMagicNumber = 202699
        )

        val l1 = requireNotNull(dao.findByBrokerOrderId("88001"))
        assertEquals("HB-777888", l1.basketId)
        assertEquals("MANUAL", l1.origin)
        assertEquals(0, l1.magicNumber)
        assertEquals(1, HedgeBotEngine.extractLegNumber(l1))

        val l3 = requireNotNull(dao.findByBrokerOrderId("88002"))
        assertEquals("HB-777888", l3.basketId)
        assertEquals("BOT", l3.origin)
        assertEquals(202699, l3.magicNumber)
        assertEquals(3, HedgeBotEngine.extractLegNumber(l3))

        // Subsequent update (swap changes, comment missing in partial broker payload) must preserve leg suffix
        pm.reconcileWithExness(
            exnessOpenPositions = listOf(
                exnessSnapshot[0],
                exnessSnapshot[1].copy(swap = "-0.35", comment = "")
            ),
            exnessDeals = emptyList(),
            lastSyncMs = ts + 3_000L,
            accountMode = AccountMode.REAL,
            accountId = "456789",
            defaultHedgeMagicNumber = 202699
        )

        val l3AfterUpdate = requireNotNull(dao.findByBrokerOrderId("88002"))
        assertEquals(-0.35, l3AfterUpdate.swapUsd, 0.001)
        assertEquals("HB-777888", l3AfterUpdate.basketId)
        assertEquals(3, HedgeBotEngine.extractLegNumber(l3AfterUpdate))
    }

    @Test
    fun `restoreFromPersisted recovers multiple groups across symbols`() = runBlocking {
        val cfg = HedgeBotConfig(isEnabled = true, symbol = "XAUUSD", magicNumber = 202602)
        val open = listOf(
            leg(1, "HB-A1", "XAUUSD", "BUY", 0.01, 2650.0, origin = "MANUAL", magicNumber = 0),
            leg(2, "HB-A1", "XAUUSD", "SELL", 0.02, 2647.5),
            leg(3, "HB-B2", "EURUSD", "SELL", 0.10, 1.0850, origin = "MANUAL", magicNumber = 0),
            leg(4, "HB-B2", "EURUSD", "BUY", 0.20, 1.0870)
        )
        val logs = mutableListOf<Pair<String, String>>()
        val adapter = object : HedgeCycleBrokerAdapter {
            override suspend fun getOpenPositions(): List<BrokerPositionEntity> = open
            override suspend fun getClosedPositions(): List<BrokerPositionEntity> = emptyList()
            override suspend fun closeBasketLegs(basketId: String, magicNumber: Int, reasonLabel: String): BrokerEngine.BasketCloseExecutionReport =
                error("not used")
            override suspend fun verifyRemainingOpenLegs(basketId: String, magicNumber: Int): Int = 0
            override suspend fun persistCycleState(cycleState: HedgePersistedCycleState) = Unit
            override suspend fun onCycleCompleted(summary: HedgeCycleCompletionSummary, closedLegs: List<BrokerPositionEntity>) = Unit
            override fun log(title: String, detail: String, isWarning: Boolean) {
                logs.add(title to detail)
            }
        }
        val controller = HedgeBotCloseController(adapter, delayFn = {})
        val needsResume = controller.restoreFromPersisted(
            persisted = HedgePersistedCycleState(closeState = HedgeCloseState.NORMAL),
            openPositions = open,
            config = cfg
        ) { _, _, _, _, _, _ -> }

        assertFalse(needsResume)
        assertTrue(logs.any { (title, detail) ->
            title.contains("Recovered") && detail.contains("2 hedging group(s)") && detail.contains("4 total open leg(s)") &&
                detail.contains("HB-A1") && detail.contains("HB-B2")
        })
        assertNull(controller.activeClosingBasketId)
    }
}
