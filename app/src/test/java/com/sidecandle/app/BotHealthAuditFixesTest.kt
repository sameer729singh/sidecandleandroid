package com.sidecandle.app

import com.sidecandle.app.customstrategy.CustomStrategyRuntimeCoordinator
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.StrategyExecutionMode
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.ematrendline.BotExecutionStatus
import com.sidecandle.app.ematrendline.DailyRiskStats
import com.sidecandle.app.ematrendline.EmaTrendlineBreakoutEngine
import com.sidecandle.app.ematrendline.EmaTrendlineConfig
import com.sidecandle.app.ematrendline.InstrumentContractSpec
import com.sidecandle.app.ematrendline.Pending1mSetup
import com.sidecandle.app.marketdata.BotMultiStreamResolver
import com.sidecandle.app.marketdata.ChartTimeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotHealthAuditFixesTest {

    @Test
    fun alertOnlyModeSkipsMarginCheckWhenNoBrokerBalanceConnected() {
        assertFalse(CustomStrategyRuntimeCoordinator.shouldEnforceMarginCheck(StrategyExecutionMode.ALERT_ONLY, 0.0))
        assertTrue(CustomStrategyRuntimeCoordinator.shouldEnforceMarginCheck(StrategyExecutionMode.ALERT_ONLY, 500.0))
        assertTrue(CustomStrategyRuntimeCoordinator.shouldEnforceMarginCheck(StrategyExecutionMode.LIVE_TRADING, 0.0))
        assertTrue(CustomStrategyRuntimeCoordinator.shouldEnforceMarginCheck(StrategyExecutionMode.LIVE_TRADING, 500.0))
    }

    @Test
    fun multiStreamResolverDeduplicatesEquivalentNormalizedSymbols() {
        val bot = CustomStrategyEntity(
            id = 1L,
            name = "GoldBot",
            instrumentsCsv = "XAU/USD, XAUUSDm, BTCUSD",
            timeframe = "5m",
            code = "pass",
            isEnabled = true,
            isPaused = false
        )
        val targets = BotMultiStreamResolver.resolveExtraTargets(
            strategies = listOf(bot),
            primaryChartSymbol = "XAUUSD",
            primaryChartTimeframe = ChartTimeframe.M5
        )
        assertEquals(listOf("BTCUSD|5m"), targets.map { it.key })
    }

    @Test
    fun emaTrendline1mConfirmationSucceedsEvenWhenTrendlineInvalidated() {
        val baseTime = 1_700_000_000_000L
        val candles15m = MutableList(220) { i ->
            val close = 2600.0 + i * 0.6
            OhlcvCandle(
                timestampMs = baseTime + i * 900_000L,
                open = close - 0.5,
                high = close + 0.8,
                low = close - 0.8,
                close = close,
                volume = 100.0
            )
        }
        val cfg = EmaTrendlineConfig(
            symbol = "XAUUSD",
            use1mConfirmation = true,
            confirm1mWindowBars = 5,
            riskPercentPerTrade = 1.0,
            maxEquityAllocationPercent = 30.0
        )
        val series = EmaTrendlineBreakoutEngine.computeSeries(candles15m, cfg)
        val barIdx = candles15m.lastIndex
        val bar15m = candles15m[barIdx]
        val pending = Pending1mSetup(
            setupKey = "XAUUSD_BUY_TEST_${bar15m.timestampMs}",
            direction = "BUY",
            breakoutLevel = bar15m.close - 1.0,
            sourceBarTimeMs = bar15m.timestampMs,
            expiresAfterBarTimeMs = bar15m.timestampMs + 5 * 60_000L,
            initialStopLoss = bar15m.close - 4.0,
            firstTakeProfit = bar15m.close + 8.0,
            projectedRiskReward = 2.0,
            trendlineLabel = "R 3T"
        )
        val candles1m = listOf(
            OhlcvCandle(bar15m.timestampMs, bar15m.close - 0.8, bar15m.close + 0.5, bar15m.close - 1.0, bar15m.close + 0.2, 50.0)
        )

        val result = EmaTrendlineBreakoutEngine.evaluateBar(
            candles15m = candles15m,
            series = series,
            barIndex = barIdx,
            config = cfg,
            contract = InstrumentContractSpec.forSymbol("XAUUSD"),
            equityUsd = 10_000.0,
            openTradesCount = 0,
            usedSetupKeys = emptySet(),
            dailyStats = DailyRiskStats(),
            pending1m = pending,
            candles1m = candles1m
        )

        assertEquals(BotExecutionStatus.IN_TRADE, result.status)
        val candidate = requireNotNull(result.candidate) { "Expected 1m confirmed breakout candidate even without active trendline" }
        assertEquals("BUY", candidate.direction)
        assertEquals(pending.setupKey, candidate.setupKey)
    }

    @Test
    fun exnessSignalPersistenceSkipsTransientFailures() {
        assertTrue(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = true, status = "accepted"))
        assertTrue(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = true, status = "filled"))
        assertTrue(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = false, status = "rejected"))
        assertTrue(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = false, status = "pending"))
        assertFalse(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = false, status = "error"))
        assertFalse(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = false, status = "failed"))
        assertFalse(com.sidecandle.app.exnessapi.ExnessApiCoordinator.shouldPersistSignalAsProcessed(ok = false, status = ""))
    }

    @Test
    fun coordinatorSymbolHelpersMatchBrokerSuffixes() {
        val k1 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(42L, "XAU/USD")
        val k2 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(42L, "XAUUSDm")
        val k3 = CustomStrategyRuntimeCoordinator.buildTickThrottleKey(42L, "XAUUSD")
        assertEquals(k1, k2)
        assertEquals(k2, k3)

        val resolved = CustomStrategyRuntimeCoordinator.resolveSymbolOrderPrice(
            actionSym = "XAUUSD",
            fallbackPrimarySym = "EURUSD",
            priceMap = mapOf("XAUUSDm" to 2651.25),
            fallbackPrimaryPrice = 1.0850
        )
        assertEquals(2651.25, requireNotNull(resolved), 0.0001)
    }

    @Test
    fun allBuiltInStrategyTemplatesValidateAndMt5BotSeesLivePositions() {
        val baseTime = 1_700_000_000_000L
        val candles = List(80) { i ->
            val close = 2600.0 + i * 0.4
            OhlcvCandle(
                timestampMs = baseTime + i * 300_000L,
                open = close - 0.3,
                high = close + 0.6,
                low = close - 0.6,
                close = close,
                volume = 100.0
            )
        }

        val templates = com.sidecandle.app.customstrategy.CustomStrategyTemplates.ALL
        assertTrue("Expected built-in templates to be non-empty", templates.isNotEmpty())
        for (tpl in templates) {
            val validation = com.sidecandle.app.customstrategy.SandboxedScriptEngine.validate(tpl.code, tpl.language)
            assertTrue("Template '${tpl.name}' failed validation: ${validation.summary}", validation.isValid)
        }

        val probeBot = """
            class PositionProbeBot:
                def on_init(self):
                    self.log("init")
                def on_bar(self):
                    open_pos = self.positions()
                    self.log("pos_count=" + str(len(open_pos)))
                    if len(open_pos) > 0:
                        self.close(open_pos[0].id)
        """.trimIndent()
        val livePos = com.sidecandle.app.customstrategy.BotPositionSnapshot(
            id = "987654",
            symbol = "XAUUSDm",
            direction = "BUY",
            lotSize = 0.02,
            entryPrice = 2620.0,
            stopLoss = 2610.0,
            takeProfit = 2640.0,
            floatingPnl = 12.5
        )
        val res = com.sidecandle.app.customstrategy.Mt5BotSandboxEngine.executeEvent(
            code = probeBot,
            event = com.sidecandle.app.customstrategy.BotLifecycleEvent.ON_BAR,
            context = com.sidecandle.app.customstrategy.BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                positions = listOf(livePos)
            )
        )
        assertTrue("MT5 probe bot failed: ${res.errorMessage}", res.success)
        assertTrue("Expected probe bot to see 1 live position", res.logs.any { it.message.contains("pos_count=1") })
        assertTrue(
            "Expected probe bot to emit CLOSE for live Exness ticket 987654",
            res.actions.any {
                it.type == com.sidecandle.app.customstrategy.BotOrderActionType.CLOSE &&
                    it.positionId == "987654"
            }
        )
    }
}
