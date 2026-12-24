package com.sidecandle.app

import com.sidecandle.app.broker.AccountManager
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.ui.autobotresult.AutoBotResultViewModel
import com.sidecandle.app.ui.autobotresult.Bot
import com.sidecandle.app.ui.autobotresult.BotRepository
import com.sidecandle.app.ui.autobotresult.BotResultSource
import com.sidecandle.app.ui.autobotresult.FakeBotRepository
import com.sidecandle.app.ui.autobotresult.Trade
import com.sidecandle.app.ui.autobotresult.TradeSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BotEquitySyncTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun accountManagerIncludesBotFloatingAndRealizedPnlInTotalEquity() {
        val accountManager = AccountManager(context = null)
        assertEquals(10_000.0, accountManager.getBalanceUsd(), 0.01)

        // Manual broker position with +$40 floating P/L + open bot position with +$125.50 floating P/L
        val manualPos = BrokerPositionEntity(
            id = 1L,
            brokerOrderId = "SC-1001",
            idempotencyKey = "idem-1",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.05,
            entryPrice = 2650.0,
            currentPrice = 2658.0,
            floatingPnlUsd = 40.0,
            strategyName = "Manual",
            executionMethod = "PAPER_SIMULATION",
            accountMode = "DEMO",
            executionStatus = "OPEN"
        )
        val openSnap = accountManager.buildSnapshot(
            openPositions = listOf(manualPos),
            pendingOrdersCount = 0,
            additionalFloatingPnlUsd = 125.50,
            additionalUsedMarginUsd = 50.0,
            additionalOpenPositionsCount = 1
        )
        assertEquals(10_000.0, openSnap.balance, 0.01)
        assertEquals(165.50, openSnap.floatingPnlUsd, 0.01)
        assertEquals(10_165.50, openSnap.equity, 0.01)
        assertEquals(2, openSnap.openPositionsCount)
        assertTrue(openSnap.usedMargin >= 50.0)

        // Bot trade closes with +$125.50 realized P/L (now 0 open bot trades)
        accountManager.applyRealizedPnl(125.50)
        val afterBotCloseSnap = accountManager.buildSnapshot(
            openPositions = listOf(manualPos),
            pendingOrdersCount = 0,
            additionalFloatingPnlUsd = 0.0,
            additionalUsedMarginUsd = 0.0,
            additionalOpenPositionsCount = 0
        )
        assertEquals(10_125.50, afterBotCloseSnap.balance, 0.01)
        assertEquals(125.50, afterBotCloseSnap.closedPnlUsd, 0.01)
        assertEquals(40.0, afterBotCloseSnap.floatingPnlUsd, 0.01)
        // Total Equity remains 10,165.50 with zero double-counting!
        assertEquals(10_165.50, afterBotCloseSnap.equity, 0.01)
        assertEquals(1, afterBotCloseSnap.openPositionsCount)
    }

    @Test
    fun autoBotResultViewModelShowsLiveBotsFirstAndTogglesCleanlyToDemo() = runTest(testDispatcher) {
        val fakeLiveRepo = object : BotRepository {
            private val _bots = MutableStateFlow(
                listOf(
                    Bot(
                        id = "live_1",
                        name = "HeikinAshiScalper",
                        isRunning = true,
                        lotSize = 0.01,
                        maxDailyLoss = 250.0,
                        trades = listOf(
                            Trade("pt_1", "XAUUSD", TradeSide.BUY, 84.50, "LIVE • Open")
                        )
                    )
                )
            )
            override val bots: StateFlow<List<Bot>> = _bots.asStateFlow()
            override suspend fun loadBots() = Unit
            override suspend fun setBotRunning(botId: String, running: Boolean) {
                _bots.update { list -> list.map { if (it.id == botId) it.copy(isRunning = running) else it } }
            }
            override suspend fun updateBotSettings(botId: String, lotSize: Double, maxDailyLoss: Double) {
                _bots.update { list -> list.map { if (it.id == botId) it.copy(lotSize = lotSize, maxDailyLoss = maxDailyLoss) else it } }
            }
        }

        val vm = AutoBotResultViewModel(
            repository = FakeBotRepository(),
            liveRepository = fakeLiveRepo
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }
        advanceUntilIdle()

        // Defaults to LIVE source showing real bots first
        assertEquals(BotResultSource.LIVE, vm.uiState.value.source)
        assertTrue(vm.uiState.value.hasLiveSource)
        assertEquals(1, vm.uiState.value.allBots.size)
        assertEquals("HeikinAshiScalper", vm.uiState.value.allBots.first().name)
        assertEquals(84.50, vm.uiState.value.totalProfitLossUsd, 0.001)

        // Start/Stop and settings mutate the LIVE repo when in LIVE mode
        vm.confirmToggleBotRunning("live_1")
        vm.saveBotSettings("live_1", 0.05, 500.0)
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.allBots.first().isRunning)
        assertEquals(0.05, vm.uiState.value.allBots.first().lotSize, 0.0001)

        // Toggle to DEMO -> shows 6 demo bots without modifying live repo
        vm.selectSource(BotResultSource.DEMO)
        advanceUntilIdle()
        assertEquals(BotResultSource.DEMO, vm.uiState.value.source)
        assertEquals(6, vm.uiState.value.allBots.size)

        // Toggle back to LIVE -> still shows real HeikinAshiScalper bot
        vm.selectSource(BotResultSource.LIVE)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.allBots.size)
        assertEquals("HeikinAshiScalper", vm.uiState.value.allBots.first().name)

        collectJob.cancel()
    }
}
