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
        assertNotNull("Expected 1m confirmed breakout candidate even without active trendline", result.candidate)
        assertEquals("BUY", result.candidate!!.direction)
        assertEquals(pending.setupKey, result.candidate.setupKey)
    }
}
