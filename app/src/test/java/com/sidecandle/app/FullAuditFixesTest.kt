package com.sidecandle.app

import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.cloud.CloudSyncViewModel
import com.sidecandle.app.customstrategy.BotTradeRiskEngine
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeCoordinator
import com.sidecandle.app.customstrategy.TradeProtectionKind
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.ui.SideCandleViewModel
import com.sidecandle.app.ui.autobotresult.LiveBotRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests covering the full-app audit fixes:
 * - Multi-symbol tick throttling keyed per (botId, symbol)
 * - Strict symbol price lookup blocking cross-symbol fallback
 * - Conservative SL priority on simultaneous SL+TP gap exits
 * - Unified RiskSettings -> AutoTradingConfig synchronization
 * - LiveBotRepository numeric validation
 * - Non-MT5 intrabar breakeven & trailing stop protection
 * - Independent Firestore stream error isolation preserving healthy streams
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FullAuditFixesTest {

    @Test
    fun tickThrottleKey_isolatesSymbolsPerBot() {
        val k1 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(7L, "XAUUSD")
        val k2 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(7L, "EURUSD")
        val k3 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(7L, "EUR/USD")
        val k4 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(8L, "XAUUSD")

        assertTrue("Expected distinct throttle keys for different symbols on same bot", k1 != k2)
        assertEquals("Normalized symbol separator should share the same key", k2, k3)
        assertTrue("Expected distinct throttle keys for different bots on same symbol", k1 != k4)
    }

    @Test
    fun resolveSymbolOrderPrice_neverSubstitutesPrimarySymbolPriceForMissingSecondarySymbol() {
        val prices = mapOf("XAUUSD" to 2650.50)

        // Secondary symbol EURUSD missing -> MUST return null, never XAUUSD's 2650.50
        val secondary = CustomStrategyRuntimeCoordinator.resolveSymbolOrderPrice(
            actionSym = "EURUSD",
            fallbackPrimarySym = "XAUUSD",
            priceMap = prices,
            fallbackPrimaryPrice = 2650.50
        )
        assertNull("Must reject secondary symbol when its own live quote is absent", secondary)

        // Primary symbol may use fallbackPrimaryPrice safely
        val primary = CustomStrategyRuntimeCoordinator.resolveSymbolOrderPrice(
            actionSym = "XAUUSD",
            fallbackPrimarySym = "XAUUSD",
            priceMap = emptyMap(),
            fallbackPrimaryPrice = 2650.50
        )
        assertEquals(2650.50, primary ?: 0.0, 1e-6)

        // Separator-normalized match in priceMap resolves accurately
        val normalizedMatch = CustomStrategyRuntimeCoordinator.resolveSymbolOrderPrice(
            actionSym = "EUR/USD",
            fallbackPrimarySym = "XAUUSD",
            priceMap = mapOf("EURUSD" to 1.0842),
            fallbackPrimaryPrice = 2650.50
        )
        assertEquals(1.0842, normalizedMatch ?: 0.0, 1e-6)
    }

    @Test
    fun resolveGapExitOutcome_prefersStopLossWhenBothSlAndTpTrigger() {
        val bothHit = CustomStrategyRuntimeCoordinator.resolveGapExitOutcome(slHit = true, tpHit = true)
        assertEquals("Stop Loss", bothHit.label)
        assertEquals("SL_HIT", bothHit.signal)
        assertEquals("CLOSED_SL", bothHit.eventKind)

        val slOnly = CustomStrategyRuntimeCoordinator.resolveGapExitOutcome(slHit = true, tpHit = false)
        assertEquals("Stop Loss", slOnly.label)
        assertEquals("SL_HIT", slOnly.signal)

        val tpOnly = CustomStrategyRuntimeCoordinator.resolveGapExitOutcome(slHit = false, tpHit = true)
        assertEquals("Take Profit", tpOnly.label)
        assertEquals("TP_HIT", tpOnly.signal)
        assertEquals("CLOSED_TP", tpOnly.eventKind)
    }

    @Test
    fun syncRiskSettingsToAutoTrading_propagatesUnifiedLimits() {
        val existing = AutoTradingConfig(
            fixedLotSize = 2.0,
            maxDailyLossUsd = 500.0,
            maxOpenPositions = 5,
            maxDailyTrades = 25,
            riskPercentPerTrade = 1.0,
            sessionStartHourUtc = 0,
            sessionEndHourUtc = 23
        )
        val risk = RiskSettings(
            maxRiskPercent = 1.5,
            maxDailyLossUsd = 200.0,
            maxLotSize = 0.5,
            maxOpenPositions = 2,
            maxDailyTrades = 6,
            tradingStartHourUtc = 8,
            tradingEndHourUtc = 16
        )

        val synced = SideCandleViewModel.syncRiskSettingsToAutoTrading(existing, risk)

        assertEquals(1.5, synced.riskPercentPerTrade, 1e-6)
        assertEquals(200.0, synced.maxDailyLossUsd, 1e-6)
        assertEquals(0.5, synced.fixedLotSize, 1e-6) // capped to maxLotSize
        assertEquals(2, synced.maxOpenPositions)
        assertEquals(6, synced.maxDailyTrades)
        assertEquals(8, synced.sessionStartHourUtc)
        assertEquals(16, synced.sessionEndHourUtc)
    }

    @Test
    fun liveBotRepositoryValidation_rejectsInvalidLotAndDailyLoss() {
        assertNotNull(LiveBotRepository.validateRiskInputs(lotSize = 0.0, maxDailyLoss = 100.0))
        assertNotNull(LiveBotRepository.validateRiskInputs(lotSize = -0.1, maxDailyLoss = 100.0))
        assertNotNull(LiveBotRepository.validateRiskInputs(lotSize = Double.NaN, maxDailyLoss = 100.0))
        assertNotNull(LiveBotRepository.validateRiskInputs(lotSize = 0.1, maxDailyLoss = -1.0))
        assertNull(LiveBotRepository.validateRiskInputs(lotSize = 0.1, maxDailyLoss = 0.0))
        assertNull(LiveBotRepository.validateRiskInputs(lotSize = 1.0, maxDailyLoss = 250.0))
    }

    @Test
    fun botTradeRiskEngine_locksBreakevenAndTrailingStopForPaperTrades() {
        val trade = PaperTradeEntity(
            id = 42L,
            strategyId = 1L,
            strategyName = "Pine Test",
            symbol = "XAUUSD",
            timeframe = "5m",
            direction = "BUY",
            entryPrice = 2650.00,
            lotSize = 0.1,
            stopLossPrice = 2647.00,
            takeProfitPrice = 2660.00,
            reason = "EMA cross",
            status = "OPEN",
            openedAtEpochMs = 1_000L
        )
        // Gold point size ~ 0.01 -> +4.00 move is +400 points
        val beUpdate = BotTradeRiskEngine.evaluateProtection(
            trade = trade,
            currentPrice = 2654.00,
            trailingStopPoints = 0.0,
            breakevenTriggerPoints = 200.0,
            breakevenOffsetPoints = 20.0
        )
        assertNotNull(beUpdate)
        assertEquals(TradeProtectionKind.BREAKEVEN, beUpdate!!.kind)
        assertEquals(2650.20, beUpdate.newStopLoss, 1e-4)

        val trailUpdate = BotTradeRiskEngine.evaluateProtection(
            trade = trade.copy(stopLossPrice = beUpdate.newStopLoss),
            currentPrice = 2656.00,
            trailingStopPoints = 200.0,
            breakevenTriggerPoints = 200.0,
            breakevenOffsetPoints = 20.0
        )
        assertNotNull(trailUpdate)
        assertEquals(TradeProtectionKind.TRAILING_STOP, trailUpdate!!.kind)
        assertEquals(2654.00, trailUpdate.newStopLoss, 1e-4)
    }

    @Test
    fun isolateCloudStream_keepsHealthyStreamAliveWhenSiblingFails() = runTest {
        val healthyValues = MutableStateFlow(listOf("trade_1"))
        val errors = mutableMapOf<String, String>()
        val healthyState = mutableListOf<List<String>>()
        val failedState = mutableListOf<List<String>>()

        val failingFlow = flow<List<String>> {
            emit(listOf("run_1"))
            throw IllegalStateException("permission denied")
        }

        val healthyJob = launch {
            CloudSyncViewModel.isolateCloudStream(
                streamName = "Trades",
                source = healthyValues,
                onError = { name, msg, _ -> errors[name] = msg },
                onValue = { name, value ->
                    errors.remove(name)
                    healthyState.add(value)
                }
            )
        }
        val failingJob = launch {
            CloudSyncViewModel.isolateCloudStream(
                streamName = "Bot Runs",
                source = failingFlow,
                onError = { name, msg, _ -> errors[name] = msg },
                onValue = { name, value ->
                    errors.remove(name)
                    failedState.add(value)
                }
            )
        }
        advanceUntilIdle()

        assertEquals(listOf(listOf("run_1")), failedState)
        assertTrue("Failing stream should record scoped error", errors.containsKey("Bot Runs"))
        assertTrue("Healthy stream must not record error", !errors.containsKey("Trades"))

        // Healthy stream continues updating after sibling failure
        healthyValues.value = listOf("trade_1", "trade_2")
        advanceUntilIdle()

        assertEquals(listOf(listOf("trade_1"), listOf("trade_1", "trade_2")), healthyState)

        healthyJob.cancel()
        failingJob.cancel()
    }
}
