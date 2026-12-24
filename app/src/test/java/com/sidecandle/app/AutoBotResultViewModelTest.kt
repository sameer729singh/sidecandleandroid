package com.sidecandle.app

import com.sidecandle.app.ui.autobotresult.AutoBotResultViewModel
import com.sidecandle.app.ui.autobotresult.BotResultFilter
import com.sidecandle.app.ui.autobotresult.FakeBotRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoBotResultViewModelTest {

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
    fun loadsDemoBotsAndComputesCombinedTotalProfitLoss() = runTest(testDispatcher) {
        val repo = FakeBotRepository()
        val vm = AutoBotResultViewModel(repository = repo)

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(6, state.allBots.size)
        assertEquals(6, state.filteredBots.size)

        val expectedTotal = state.allBots.sumOf { it.totalProfitLoss }
        assertEquals(expectedTotal, state.totalProfitLossUsd, 0.001)
        assertTrue(state.allBots.any { it.isProfit })
        assertTrue(state.allBots.any { !it.isProfit })

        collectJob.cancel()
    }

    @Test
    fun filterChipsPartitionBotsIntoProfitAndLoss() = runTest(testDispatcher) {
        val repo = FakeBotRepository()
        val vm = AutoBotResultViewModel(repository = repo)

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }
        advanceUntilIdle()

        vm.selectFilter(BotResultFilter.PROFIT)
        advanceUntilIdle()
        val profitBots = vm.uiState.value.filteredBots
        assertTrue(profitBots.isNotEmpty())
        assertTrue(profitBots.all { it.totalProfitLoss >= 0.0 })

        vm.selectFilter(BotResultFilter.LOSS)
        advanceUntilIdle()
        val lossBots = vm.uiState.value.filteredBots
        assertTrue(lossBots.isNotEmpty())
        assertTrue(lossBots.all { it.totalProfitLoss < 0.0 })

        assertEquals(vm.uiState.value.allBots.size, profitBots.size + lossBots.size)

        vm.selectFilter(BotResultFilter.ALL)
        advanceUntilIdle()
        assertEquals(vm.uiState.value.allBots.size, vm.uiState.value.filteredBots.size)

        collectJob.cancel()
    }

    @Test
    fun selectingBotTogglingRunningAndSavingSettingsUpdatesState() = runTest(testDispatcher) {
        val repo = FakeBotRepository()
        val vm = AutoBotResultViewModel(repository = repo)

        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.uiState.collect {}
        }
        advanceUntilIdle()

        val firstBot = vm.uiState.value.allBots.first()
        val initialRunning = firstBot.isRunning

        vm.selectBot(firstBot.id)
        advanceUntilIdle()
        assertEquals(firstBot.id, vm.uiState.value.selectedBot?.id)
        assertTrue(vm.uiState.value.selectedBot!!.lastFiveTrades.size <= 5)

        vm.confirmToggleBotRunning(firstBot.id)
        advanceUntilIdle()
        assertEquals(!initialRunning, vm.uiState.value.selectedBot?.isRunning)

        vm.saveBotSettings(botId = firstBot.id, lotSize = 0.25, maxDailyLoss = 450.0)
        advanceUntilIdle()
        val updated = vm.uiState.value.selectedBot
        assertNotNull(updated)
        assertEquals(0.25, updated!!.lotSize, 0.0001)
        assertEquals(450.0, updated.maxDailyLoss, 0.0001)

        vm.dismissBotDetail()
        advanceUntilIdle()
        assertNull(vm.uiState.value.selectedBot)

        collectJob.cancel()
    }

    @Test
    fun botMetricsCalculateWinsLossesAndWinRateAccurately() = runTest(testDispatcher) {
        val repo = FakeBotRepository()
        repo.loadBots()
        val bots = repo.bots.first { it.isNotEmpty() }

        bots.forEach { bot ->
            assertEquals(bot.trades.size, bot.totalTrades)
            assertEquals(bot.wins + bot.losses, bot.totalTrades)
            assertTrue(bot.winRatePercent in 0..100)
            assertTrue(bot.lastFiveTrades.size <= 5)
        }
    }
}
