package com.sidecandle.app

import com.sidecandle.app.customstrategy.BotBarDeduplicator
import com.sidecandle.app.customstrategy.BotExecutionContext
import com.sidecandle.app.customstrategy.BotLifecycleEvent
import com.sidecandle.app.customstrategy.BotOrderActionType
import com.sidecandle.app.customstrategy.BotTickSnapshot
import com.sidecandle.app.customstrategy.CustomStrategyTemplates
import com.sidecandle.app.customstrategy.Mt5BotSandboxEngine
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.StrategyDefaults
import com.sidecandle.app.customstrategy.TechnicalIndicators
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.marketdata.ChartTimeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class BackgroundBotLifecycleTest {

    @Test
    fun barDeduplicatorPreventsDoubleExecutionAcrossDualDispatchersAndResetsOnStop() {
        val dedup = BotBarDeduplicator()
        val bar1 = 1_700_000_000_000L
        val bar2 = bar1 + 300_000L

        // First dispatch (e.g., always-on MarketDataEngine bus) claims bar1
        assertTrue(dedup.claim(10L, "XAUUSD", "5m", bar1))
        // Second dispatch (e.g., InAppChartStrategyEngine) for same bar is deduplicated
        assertFalse(dedup.claim(10L, "xauusd", "M5", bar1))
        // Stale older bar is rejected
        assertFalse(dedup.claim(10L, "XAUUSD", "5m", bar1 - 300_000L))
        // Independent bot ID on same symbol/bar is allowed
        assertTrue(dedup.claim(11L, "XAUUSD", "5m", bar1))
        // Next closed bar advances cleanly
        assertTrue(dedup.claim(10L, "XAUUSD", "5m", bar2))
        assertFalse(dedup.claim(10L, "XAUUSD", "5m", bar2))

        // Stopping & restarting bot 10 clears only bot 10's dedup history for immediate evaluation
        dedup.clearForBot(10L)
        assertTrue(dedup.claim(10L, "XAUUSD", "5m", bar2))
        // Bot 11 remains unaffected
        assertFalse(dedup.claim(11L, "XAUUSD", "5m", bar1))
    }

    @Test
    fun lazyOnInitHydrationRestoresHeikinAshiScalperStateAfterRestartAndEvaluatesImmediately() {
        val haTemplate = CustomStrategyTemplates.ALL.first {
            it.id == CustomStrategyTemplates.HEIKIN_ASHI_SCALPER_TEMPLATE_ID
        }
        val candles = buildBullishFlipCandlesAboveEma50(utcHour = 11)
        val lastClose = candles.last().close

        // Simulate post-restart recovery: stateMap was cleared in memory, so coordinator runs ON_INIT first
        val recoveredInit = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_INIT,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles
            )
        )
        assertTrue("Lazy on_init() recovery must succeed: ${recoveredInit.errorMessage}", recoveredInit.success)
        assertTrue("Recovered state must contain bot settings", recoveredInit.updatedStateMap.containsKey("lots"))

        // Immediately run ON_BAR with hydrated stateMap -> emits valid BUY action
        val barRes = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                tick = BotTickSnapshot(
                    symbol = "XAUUSD",
                    bid = lastClose,
                    ask = lastClose + 0.12,
                    last = lastClose,
                    spreadPoints = 12.0,
                    timestampMs = candles.last().timestampMs
                ),
                stateMap = recoveredInit.updatedStateMap,
                paramsMap = recoveredInit.updatedParamsMap
            )
        )
        assertTrue("on_bar after lazy hydration failed: ${barRes.errorMessage}", barRes.success)
        assertEquals(1, barRes.actions.size)
        assertEquals(BotOrderActionType.BUY, barRes.actions.first().type)
    }

    @Test
    fun feedAlignmentHelperMatchesBotPrimarySymbolAndNormalizedTimeframe() {
        val bot = CustomStrategyEntity(
            id = 42L,
            name = "HeikinAshiScalper",
            description = "HA Scalper",
            language = "PYTHON_MT5_BOT",
            instrumentsCsv = "XAUUSD, EURUSD",
            timeframe = "5m",
            code = "class Bot:\n    def on_bar(self, bar):\n        pass",
            isEnabled = true,
            isPaused = false
        )
        val primarySym = StrategyDefaults.parseInstruments(bot.instrumentsCsv).first()
        val alignedTf = ChartTimeframe.fromCode(bot.timeframe)

        assertEquals("XAUUSD", primarySym)
        assertEquals(ChartTimeframe.M5, alignedTf)
        assertTrue(StrategyDefaults.matchesChart(bot, primarySym, alignedTf.code))
        assertFalse(StrategyDefaults.matchesChart(bot, "BTCUSD", ChartTimeframe.H1.code))
    }

    private fun buildBullishFlipCandlesAboveEma50(utcHour: Int): List<OhlcvCandle> {
        val lastBarTime = ZonedDateTime.of(2026, 5, 1, utcHour, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val total = 70
        val candles = ArrayList<OhlcvCandle>(total)
        for (i in 0 until total - 3) {
            val base = 2300.0 + i * 1.2
            candles += OhlcvCandle(
                timestampMs = lastBarTime - (total - 1 - i) * 300_000L,
                open = base,
                high = base + 1.5,
                low = base - 0.3,
                close = base + 1.1,
                volume = 100.0
            )
        }
        val peak = candles.last().close
        candles += OhlcvCandle(
            timestampMs = lastBarTime - 2 * 300_000L,
            open = peak,
            high = peak + 0.2,
            low = peak - 5.0,
            close = peak - 4.5,
            volume = 110.0
        )
        val afterDrop1 = candles.last().close
        candles += OhlcvCandle(
            timestampMs = lastBarTime - 300_000L,
            open = afterDrop1,
            high = afterDrop1 + 0.1,
            low = afterDrop1 - 5.0,
            close = afterDrop1 - 4.5,
            volume = 115.0
        )
        val prevHa = TechnicalIndicators.heikinAshi(candles)
        val expectedHaOpen = (prevHa.open.last() + prevHa.close.last()) / 2.0
        val buyOpen = expectedHaOpen + 0.2
        val buyClose = expectedHaOpen + 6.5
        candles += OhlcvCandle(
            timestampMs = lastBarTime,
            open = buyOpen,
            high = buyClose + 0.4,
            low = expectedHaOpen,
            close = buyClose,
            volume = 150.0
        )
        return candles
    }
}
