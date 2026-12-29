package com.sidecandle.app

import com.sidecandle.app.broker.BrokerEngine
import com.sidecandle.app.broker.BrokerExecutionOutcome
import com.sidecandle.app.broker.BrokerOrderRequest
import com.sidecandle.app.broker.OrderExecutionType
import com.sidecandle.app.broker.TradeOrigin
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.AutomationLogDao
import com.sidecandle.app.db.BacktestReportDao
import com.sidecandle.app.db.BotVersionDao
import com.sidecandle.app.db.BrokerPositionDao
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.BrokerSignalDao
import com.sidecandle.app.db.BrokerSignalEntity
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Pure JVM end-to-end regression test verifying that inserting a pending BrokerSignalEntity
 * with idempotencyKey "sig-alert-<id>" does NOT falsely collide with BrokerEngine.placeOrder,
 * while genuine duplicate orders with an already-executed key ARE still blocked.
 */
class AutoTradeIdempotencyTest {

    private inline fun <reified T> stubDao(): T {
        return Proxy.newProxyInstance(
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
    }

    private class InMemoryBrokerSignalDao : BrokerSignalDao {
        private val items = mutableListOf<BrokerSignalEntity>()
        private var nextId = 1L

        override fun observeAll(): Flow<List<BrokerSignalEntity>> = MutableStateFlow(items.toList())
        override suspend fun getById(id: Long): BrokerSignalEntity? = items.firstOrNull { it.id == id }
        override suspend fun findByIdempotencyKey(key: String): BrokerSignalEntity? =
            items.firstOrNull { it.idempotencyKey == key }
        override suspend fun getLatestDetected(): BrokerSignalEntity? =
            items.lastOrNull { it.approvalStatus == "DETECTED" }

        override suspend fun upsert(signal: BrokerSignalEntity): Long {
            val id = if (signal.id > 0L) signal.id else nextId++
            items.removeAll { it.id == id }
            items.add(signal.copy(id = id))
            return id
        }

        override suspend fun updateExecutionOutcome(
            id: Long,
            status: String,
            brokerOrderId: String?,
            brokerResponse: String,
            verifiedPrice: Double?,
            updatedAt: Long
        ) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(
                    approvalStatus = status,
                    brokerOrderId = brokerOrderId,
                    brokerResponse = brokerResponse,
                    verifiedBrokerPrice = verifiedPrice,
                    updatedAtEpochMs = updatedAt
                )
            }
        }

        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
        }

        override suspend fun clearAll() {
            items.clear()
        }
    }

    private class InMemoryBrokerPositionDao : BrokerPositionDao {
        private val items = mutableListOf<BrokerPositionEntity>()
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

    @Test
    fun pendingSignalWithSameIdempotencyKey_allowsFirstExecutionAndBlocksTrueDuplicate() = runBlocking {
        val signalDao = InMemoryBrokerSignalDao()
        val positionDao = InMemoryBrokerPositionDao()
        val repository = SideCandleRepository(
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
            brokerSignalDao = signalDao,
            brokerPositionDao = positionDao,
            marketInstrumentDao = stubDao<MarketInstrumentDao>(),
            cachedCandleDao = stubDao<CachedCandleDao>(),
            chartDrawingDao = stubDao<ChartDrawingDao>(),
            diagnosticLogDao = stubDao<MonitoringDiagnosticLogDao>(),
            botVersionDao = stubDao<BotVersionDao>()
        )
        val brokerEngine = BrokerEngine(
            context = null,
            repository = repository,
            liveQuoteProvider = { null }
        )

        val key = "sig-alert-99"

        // 1. Orchestrator inserts pending BrokerSignalEntity before calling BrokerEngine.placeOrder
        repository.insertBrokerSignal(
            BrokerSignalEntity(
                idempotencyKey = key,
                symbol = "XAUUSD",
                direction = "BUY",
                timeframe = "5m",
                strategyName = "EMA 9 / EMA 21 Crossover",
                reason = "EMA 9 crossed above EMA 21",
                detectedPrice = 3759.48,
                verifiedBrokerPrice = 3759.48,
                entryPrice = 3759.48,
                stopLoss = 3756.98,
                takeProfit = 3764.48,
                lotSize = 0.05,
                approvalStatus = "DETECTED",
                executionMode = "AUTOMATIC_EXECUTION"
            )
        )

        // Must NOT report duplicate just because the pending signal row exists in broker_signals
        assertFalse(
            "Pending signal row must not block first execution",
            repository.hasOrderWithIdempotencyKey(key)
        )

        // 2. With no broker connected (Exness removed), BrokerEngine fails closed without opening a simulated position
        val req = BrokerOrderRequest(
            idempotencyKey = key,
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.05,
            entryPrice = 3759.48,
            stopLoss = 3756.98,
            takeProfit = 3764.48,
            strategyName = "EMA 9 / EMA 21 Crossover",
            reason = "EMA 9 crossed above EMA 21",
            accountId = "PAPER-01",
            accountMode = AccountMode.DEMO,
            orderType = OrderExecutionType.MARKET,
            origin = TradeOrigin.AUTO
        )
        val firstResp = brokerEngine.placeOrder(req)
        assertEquals(
            "Expected fail-closed rejection when broker is disconnected, got: ${firstResp.message}",
            BrokerExecutionOutcome.REJECTED,
            firstResp.outcome
        )
        assertTrue(
            "Expected disconnected message, got: ${firstResp.message}",
            firstResp.message.contains("disconnected", ignoreCase = true)
        )
        assertEquals(0, positionDao.getOpenSnapshot().size)
        assertFalse(
            "Rejected disconnected attempt must not mark key as executed",
            repository.hasOrderWithIdempotencyKey(key)
        )

        // 3. Once a real execution record exists with the same idempotency key, duplicate attempts are blocked
        brokerEngine.positionManager.openPosition(
            orderId = "EX-1001",
            idempotencyKey = key,
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.05,
            entryPrice = 3759.48,
            currentPrice = 3759.48,
            stopLoss = 3756.98,
            takeProfit = 3764.48,
            strategyName = "EMA 9 / EMA 21 Crossover",
            brokerResponse = "FILLED"
        )
        assertTrue(repository.hasOrderWithIdempotencyKey(key))

        val duplicateResp = brokerEngine.placeOrder(req)
        assertEquals(BrokerExecutionOutcome.REJECTED, duplicateResp.outcome)
        assertTrue(
            "Expected duplicate-order protection message, got: ${duplicateResp.message}",
            duplicateResp.message.contains("Duplicate order", ignoreCase = true)
        )
        assertEquals(1, positionDao.getOpenSnapshot().size)
    }
}
