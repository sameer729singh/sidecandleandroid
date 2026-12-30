package com.sidecandle.app.exnessapi

import com.sidecandle.app.broker.AccountManager
import com.sidecandle.app.broker.BrokerExecutionMode
import com.sidecandle.app.broker.OrderExecutionType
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

/**
 * Tests the complete Exness Trader API v1 snapshot parsing, SL/TP order linking,
 * pending vs open separation, duplicate filtering, WebSocket event routing,
 * AccountManager counts/errors, and PositionManager reconciliation (insert/update/clear/close).
 */
class ExnessOrderSyncTest {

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
            method.name.contains("Snapshot") ||
                method.name.contains("AllOpen") ||
                method.name.contains("OpenTrades") ||
                method.name.startsWith("getAll") -> emptyList<Any>()
            else -> Unit
        }
    } as T

    private class InMemoryBrokerPositionDao : BrokerPositionDao {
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

        override suspend fun updateSlTp(
            id: Long,
            stopLoss: Double?,
            takeProfit: Double?,
            brokerResponse: String,
            updatedAt: Long
        ) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(
                    stopLoss = stopLoss,
                    takeProfit = takeProfit,
                    executionStatus = "MODIFIED",
                    brokerResponse = brokerResponse,
                    updatedAtEpochMs = updatedAt
                )
            }
        }

        override suspend fun updateMarketMark(
            id: Long,
            currentPrice: Double,
            floatingPnlUsd: Double,
            updatedAt: Long
        ) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(
                    currentPrice = currentPrice,
                    floatingPnlUsd = floatingPnlUsd,
                    updatedAtEpochMs = updatedAt
                )
            }
        }

        override suspend fun attachToBasket(
            id: Long,
            basketId: String?,
            origin: String,
            magicNumber: Int,
            updatedAt: Long
        ) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(
                    basketId = basketId,
                    origin = origin,
                    magicNumber = magicNumber,
                    updatedAtEpochMs = updatedAt
                )
            }
        }

        override suspend fun markClosed(
            id: Long,
            exitPrice: Double,
            realizedPnlUsd: Double,
            brokerResponse: String,
            closedAt: Long
        ) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(
                    exitPrice = exitPrice,
                    currentPrice = exitPrice,
                    realizedPnlUsd = realizedPnlUsd,
                    floatingPnlUsd = 0.0,
                    executionStatus = "CLOSED",
                    brokerResponse = brokerResponse,
                    closedAtEpochMs = closedAt,
                    updatedAtEpochMs = closedAt
                )
            }
        }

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
    fun parseSnapshotSeparatesOpenPositionsPendingOrdersAndLinksSltpOrders() {
        val officialExnessJson = """
            {
              "account_state": {
                "balance": "9785.00",
                "equity": "9792.40",
                "used_margin": "12.50"
              },
              "positions": [
                {
                  "position_id": "1001",
                  "direction": "buy",
                  "instrument": "XAUUSDm",
                  "initial_volume": "0.02",
                  "volume": "0.02",
                  "open_price": "2650.10",
                  "state": "open",
                  "create_time": "2026-12-30T10:15:00Z",
                  "commission": "-0.14",
                  "swap": "-0.06"
                },
                {
                  "position_id": "1001",
                  "direction": "buy",
                  "instrument": "XAUUSDm",
                  "volume": "0.02",
                  "open_price": "2650.10",
                  "state": "open"
                },
                {
                  "position_id": "1002",
                  "direction": "sell",
                  "instrument": "EURUSDm",
                  "volume": "0.10",
                  "open_price": "1.08500",
                  "state": "open",
                  "create_time": "2026-12-30T10:20:00Z",
                  "commission": "0",
                  "swap": "0"
                },
                {
                  "position_id": "1003",
                  "direction": "buy",
                  "instrument": "US30m",
                  "volume": "0.01",
                  "open_price": "43000.0",
                  "state": "closed"
                }
              ],
              "orders": [
                {
                  "order_id": "2001",
                  "position_id": "1001",
                  "order_type": "sltp",
                  "state": "placed",
                  "direction": "sell",
                  "instrument": "XAUUSDm",
                  "price": "0",
                  "stop_loss_price": "2640.00",
                  "take_profit_price": "2670.00",
                  "volume": "0.02"
                },
                {
                  "order_id": "3001",
                  "position_id": null,
                  "order_type": "limit",
                  "state": "placed",
                  "direction": "buy",
                  "instrument": "XAUUSDm",
                  "price": "2635.50",
                  "stop_loss_price": "2625.00",
                  "take_profit_price": "2660.00",
                  "volume": "0.03",
                  "create_time": "2026-12-30T11:00:00Z",
                  "comment": "MT5 Buy Limit"
                },
                {
                  "order_id": "3002",
                  "order_type": "limit",
                  "state": "pending_new",
                  "direction": "sell",
                  "instrument": "EURUSDm",
                  "price": "1.09200",
                  "stop_loss_price": null,
                  "take_profit_price": null,
                  "volume": "0.05"
                },
                {
                  "order_id": "3003",
                  "order_type": "stop",
                  "state": "placed",
                  "direction": "buy",
                  "instrument": "US30m",
                  "price": "43250.0",
                  "volume": "0.01"
                },
                {
                  "order_id": "3004",
                  "order_type": "stop",
                  "state": "placed",
                  "direction": "sell",
                  "instrument": "GBPUSDm",
                  "price": "1.25000",
                  "volume": "0.02"
                },
                {
                  "order_id": "3001",
                  "order_type": "limit",
                  "state": "placed",
                  "direction": "buy",
                  "instrument": "XAUUSDm",
                  "price": "2635.50",
                  "volume": "0.03"
                },
                {
                  "order_id": "4001",
                  "order_type": "limit",
                  "state": "cancelled",
                  "direction": "buy",
                  "instrument": "XAUUSDm",
                  "price": "2600.0",
                  "volume": "0.01"
                },
                {
                  "order_id": "4002",
                  "order_type": "stop",
                  "state": "filled",
                  "direction": "sell",
                  "instrument": "EURUSDm",
                  "price": "1.0800",
                  "volume": "0.01"
                },
                {
                  "order_id": "4003",
                  "order_type": "market",
                  "state": "placed",
                  "direction": "buy",
                  "instrument": "XAUUSDm",
                  "price": "2650.10",
                  "volume": "0.02"
                }
              ]
            }
        """.trimIndent()

        val snap = ExnessDirectClient.parseSnapshot(officialExnessJson)
        assertEquals("9785.00", snap.accountState.balance)
        assertEquals("9792.40", snap.accountState.equity)
        assertEquals("9779.90", snap.accountState.freeMargin)
        assertEquals("7.40", snap.accountState.unrealizedPnl)

        // Duplicate position 1001 deduplicated; active positions include 1001 and 1002 only.
        val activePositions = ExnessOrderMapper.filterActiveOpenPositions(snap.openPositions)
        assertEquals(listOf("1001", "1002"), activePositions.map { it.positionId })
        assertEquals("2640.00", activePositions[0].stopLossPrice)
        assertEquals("2670.00", activePositions[0].takeProfitPrice)
        assertEquals("-0.14", activePositions[0].commission)
        assertEquals("-0.06", activePositions[0].swap)
        assertEquals("", activePositions[1].stopLossPrice)
        assertEquals("", activePositions[1].takeProfitPrice)

        // Pending orders exclude sltp, market, cancelled, filled, and duplicate 3001.
        val mappedPending = ExnessOrderMapper.toBrokerPendingOrders(snap.activeOrders)
        assertEquals(listOf("3001", "3002", "3003", "3004"), mappedPending.map { it.orderId })

        val buyLimit = mappedPending[0]
        assertEquals(OrderExecutionType.BUY_LIMIT, buyLimit.orderType)
        assertEquals("BUY", buyLimit.direction)
        assertEquals("XAUUSD", buyLimit.symbol)
        assertEquals(2635.50, buyLimit.entryPrice, 0.001)
        assertEquals(0.03, buyLimit.lotSize, 0.0001)
        assertEquals(2625.00, buyLimit.stopLoss!!, 0.001)
        assertEquals(2660.00, buyLimit.takeProfit!!, 0.001)
        assertEquals("MT5 Buy Limit", buyLimit.strategyName)

        val sellLimit = mappedPending[1]
        assertEquals(OrderExecutionType.SELL_LIMIT, sellLimit.orderType)
        assertEquals("SELL", sellLimit.direction)
        assertEquals("EURUSD", sellLimit.symbol)
        assertNull(sellLimit.stopLoss) // JSON null must NOT become literal "null" or 0.0
        assertNull(sellLimit.takeProfit)

        val buyStop = mappedPending[2]
        assertEquals(OrderExecutionType.BUY_STOP, buyStop.orderType)
        assertEquals("BUY", buyStop.direction)
        assertEquals("US30", buyStop.symbol) // US30m suffix stripped cleanly

        val sellStop = mappedPending[3]
        assertEquals(OrderExecutionType.SELL_STOP, sellStop.orderType)
        assertEquals("SELL", sellStop.direction)
        assertEquals("GBPUSD", sellStop.symbol)
    }

    @Test
    fun reconcileWithExnessInsertsUpdatesClearsSltpAndClosesMt5PositionsWithoutDuplicates() = runBlocking {
        val dao = InMemoryBrokerPositionDao()
        val pm = PositionManager(buildRepo(dao))
        val ts1 = java.time.Instant.parse("2026-12-30T10:10:00Z").toEpochMilli()

        val initialPositions = listOf(
            ExnessPosition(
                positionId = "5001",
                instrument = "XAUUSDm",
                direction = "buy",
                volume = "0.05",
                openPrice = "2650.00",
                state = "open",
                createTime = "2026-12-30T10:00:00Z",
                swap = "-0.10",
                commission = "-0.25"
            ),
            ExnessPosition(
                positionId = "5002",
                instrument = "EURUSDm",
                direction = "sell",
                volume = "0.10",
                openPrice = "1.0850",
                state = "open",
                createTime = "2026-12-30T10:05:00Z"
            )
        )
        val initialOrders = listOf(
            ExnessOrder(
                orderId = "9001",
                positionId = "5001",
                orderType = "sltp",
                state = "placed",
                stopLossPrice = "2640.00",
                takeProfitPrice = "2675.00"
            )
        )

        // 1. Insert BUY and SELL placed directly in Exness MT5 when Room is empty.
        pm.reconcileWithExness(
            exnessOpenPositions = initialPositions,
            exnessDeals = emptyList(),
            lastSyncMs = ts1,
            activeOrders = initialOrders,
            hasAuthoritativeOrders = true,
            accountMode = AccountMode.REAL,
            accountId = "123456789"
        )
        assertEquals(2, pm.getOpenPositions().size)
        val buyPos = dao.findByBrokerOrderId("5001")!!
        assertEquals("XAUUSD", buyPos.symbol)
        assertEquals("BUY", buyPos.direction)
        assertEquals(0.05, buyPos.lotSize, 0.0001)
        assertEquals(2640.00, buyPos.stopLoss!!, 0.001)
        assertEquals(2675.00, buyPos.takeProfit!!, 0.001)
        assertEquals(-0.10, buyPos.swapUsd, 0.001)
        assertEquals(-0.25, buyPos.commissionUsd, 0.001)
        assertEquals(AccountMode.REAL.name, buyPos.accountMode)
        assertEquals(BrokerExecutionMode.EXNESS_API.name, buyPos.executionMethod)

        // 2. Re-sync same snapshot -> zero duplicates created.
        pm.reconcileWithExness(
            exnessOpenPositions = initialPositions,
            exnessDeals = emptyList(),
            lastSyncMs = ts1 + 3_000L,
            activeOrders = initialOrders,
            hasAuthoritativeOrders = true,
            accountMode = AccountMode.REAL,
            accountId = "123456789"
        )
        assertEquals(2, dao.items.size)

        // 3. Modify in Exness: volume reduced, SL/TP removed (sltp order gone), then close 5002.
        val modifiedPositions = listOf(
            initialPositions[0].copy(volume = "0.03", swap = "-0.15")
        )
        val closingDeals = listOf(
            ExnessDealItem(
                dealId = "D-77",
                positionId = "5002",
                instrument = "EURUSDm",
                side = "buy",
                volume = "0.10",
                price = "1.0840",
                profit = "10.00"
            )
        )
        val closedCount = pm.reconcileWithExness(
            exnessOpenPositions = modifiedPositions,
            exnessDeals = closingDeals,
            lastSyncMs = ts1 + 6_000L,
            activeOrders = emptyList(),
            hasAuthoritativeOrders = true,
            accountMode = AccountMode.REAL,
            accountId = "123456789"
        )
        assertEquals(1, closedCount)
        assertEquals(listOf("5001"), pm.getOpenPositions().map { it.brokerOrderId })
        val updatedBuy = dao.findByBrokerOrderId("5001")!!
        assertEquals(0.03, updatedBuy.lotSize, 0.0001)
        assertEquals(-0.15, updatedBuy.swapUsd, 0.001)
        assertNull(updatedBuy.stopLoss) // Cleared when authoritative orders no longer have sltp
        assertNull(updatedBuy.takeProfit)

        val closedSell = dao.findByBrokerOrderId("5002")!!
        assertEquals("CLOSED", closedSell.executionStatus)
        assertEquals(1.0840, closedSell.exitPrice!!, 0.0001)
        assertEquals(10.00, closedSell.realizedPnlUsd!!, 0.01)
    }

    @Test
    fun accountManagerCountsOnlyActivePendingOrdersAndPropagatesSyncError() {
        val manager = AccountManager(context = null)
        val uiState = ExnessApiUiState(
            isBackendSignedIn = true,
            isConnected = true,
            exnessAuthenticated = true,
            accountId = "987654321",
            accountInfo = ExnessAccountInfo(
                accountId = "987654321",
                accountName = "Standard Real",
                currency = "USD",
                leverage = "1:2000",
                tradeMode = "real"
            ),
            accountState = ExnessAccountState(
                balance = "9785.00",
                equity = "9785.00",
                usedMargin = "0.12",
                freeMargin = "9784.88",
                unrealizedPnl = "0.00"
            ),
            openPositions = listOf(
                ExnessPosition("1", "XAUUSDm", "buy", "0.01", state = "open"),
                ExnessPosition("2", "EURUSDm", "sell", "0.01", state = "closed")
            ),
            activeOrders = listOf(
                ExnessOrder("10", "XAUUSDm", "sltp", "sell", "0.01", "0", "placed", positionId = "1"),
                ExnessOrder("11", "XAUUSDm", "limit", "buy", "0.01", "2600.00", "placed"),
                ExnessOrder("12", "EURUSDm", "stop", "sell", "0.02", "1.0700", "pending_new"),
                ExnessOrder("13", "EURUSDm", "limit", "buy", "0.01", "1.0500", "cancelled")
            ),
            lastOrderSyncMs = 1_767_100_010_000L,
            lastOrderSyncError = "HTTP 502 SNAPSHOT_PARSE_ERROR"
        )

        val snap = manager.updateFromExness(uiState)
        assertTrue(snap.connected)
        assertEquals(1, snap.openPositionsCount)
        assertEquals(2, snap.pendingOrdersCount)
        assertEquals("HTTP 502 SNAPSHOT_PARSE_ERROR", snap.lastOrderSyncError)
        assertEquals(1_767_100_010_000L, snap.lastSyncedEpochMs)
    }

    @Test
    fun webSocketEventHandlerParsesAccountStateEventAndTradingStateSnapshot() {
        var latestAccountState: ExnessAccountState? = null
        var latestSnapshot: ExnessSnapshotBundle? = null
        var txEvents = 0

        val wsClient = ExnessDirectWebSocketClient(
            credentialsProvider = { ExnessCredentials() },
            onTick = {},
            onSnapshot = { latestSnapshot = it },
            onAccountState = { latestAccountState = it },
            onTransactionEvent = { txEvents++ }
        )

        wsClient.handleServerEventMessage(
            """
            {
              "event_type": "account_state_event",
              "payload": {
                "balance": "1000.00",
                "equity": "1015.50",
                "used_margin": "25.00"
              }
            }
            """.trimIndent()
        )
        val acct = latestAccountState
        assertNotNull(acct)
        assertEquals("1000.00", acct?.balance)
        assertEquals("1015.50", acct?.equity)
        assertEquals("990.50", acct?.freeMargin)
        assertEquals("15.50", acct?.unrealizedPnl)

        wsClient.handleServerEventMessage(
            """
            {
              "event_type": "trading_state_snapshot",
              "payload": {
                "account_state": { "balance": "1000.00", "equity": "1015.50", "used_margin": "25.00" },
                "positions": [
                  { "position_id": "77", "direction": "buy", "instrument": "BTCUSDm", "volume": "0.01", "open_price": "95000", "state": "open" }
                ],
                "orders": [
                  { "order_id": "88", "order_type": "limit", "state": "placed", "direction": "buy", "instrument": "BTCUSDm", "price": "94000", "volume": "0.01" }
                ]
              }
            }
            """.trimIndent()
        )
        val snap = latestSnapshot
        assertNotNull(snap)
        assertEquals(listOf("77"), snap?.openPositions?.map { it.positionId })
        assertEquals(listOf("88"), ExnessOrderMapper.filterActivePendingOrders(snap?.activeOrders.orEmpty()).map { it.orderId })

        wsClient.handleServerEventMessage("""{ "event_type": "transaction_event", "status": "success" }""")
        assertEquals(1, txEvents)
        assertFalse(snap?.openPositions.isNullOrEmpty())
    }

    @Test(expected = org.json.JSONException::class)
    fun parseSnapshotThrowsOnMalformedJsonInsteadOfReturningEmptyLists() {
        ExnessDirectClient.parseSnapshot("{not valid json")
    }
}
