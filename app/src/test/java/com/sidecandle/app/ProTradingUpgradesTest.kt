package com.sidecandle.app

import com.sidecandle.app.customstrategy.BotTradeRiskEngine
import com.sidecandle.app.customstrategy.TradeProtectionKind
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.marketdata.BackgroundBotStreamTarget
import com.sidecandle.app.marketdata.BotMultiStreamResolver
import com.sidecandle.app.marketdata.ChartStyle
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.MarketCandle
import com.sidecandle.app.marketdata.MarketCandleTransforms
import com.sidecandle.app.ui.autobotresult.Bot
import com.sidecandle.app.ui.autobotresult.BotPerformanceAnalytics
import com.sidecandle.app.ui.autobotresult.Trade
import com.sidecandle.app.ui.autobotresult.TradeSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests covering the 4 Pro Trading upgrades:
 * 1. Trailing Stop & Auto-Breakeven one-way SL protection engine.
 * 2. Multi-symbol concurrent background stream resolver.
 * 3. Heikin Ashi candle transform & chart style parsing.
 * 4. Interactive Bot Equity Curve & Pro Performance Analytics.
 */
class ProTradingUpgradesTest {

    // --- 1. Trailing Stop & Auto-Breakeven ---

    @Test
    fun buyTrade_movesStopToBreakeven_andNeverWidensOnPullback() {
        // XAUUSD point size is 0.01 (100 points = $1.00)
        val trade = PaperTradeEntity(
            id = 1L,
            strategyId = 10L,
            strategyName = "Gold Scalper",
            symbol = "XAUUSD",
            timeframe = "1m",
            direction = "BUY",
            entryPrice = 2650.00,
            lotSize = 0.05,
            stopLossPrice = 2647.50,
            takeProfitPrice = 2660.00,
            reason = "Entry",
            status = "OPEN"
        )

        // Not enough profit yet (+0.50 = 50 pts < 100 pts trigger)
        val noMove = BotTradeRiskEngine.evaluateProtection(
            trade = trade,
            currentPrice = 2650.50,
            trailingStopPoints = 0.0,
            breakevenTriggerPoints = 100.0,
            breakevenOffsetPoints = 10.0
        )
        assertNull(noMove)

        // Profit hits +1.20 (120 pts >= 100 pts trigger) -> SL locks to 2650.00 + 10*0.01 = 2650.10
        val beMove = BotTradeRiskEngine.evaluateProtection(
            trade = trade,
            currentPrice = 2651.20,
            trailingStopPoints = 0.0,
            breakevenTriggerPoints = 100.0,
            breakevenOffsetPoints = 10.0
        )
        assertNotNull(beMove)
        assertEquals(TradeProtectionKind.BREAKEVEN, beMove!!.kind)
        assertEquals(2650.10, beMove.newStopLoss, 1e-4)

        // Price pulls back to 2650.40 after SL is already locked at 2650.10 -> never widens!
        val lockedTrade = trade.copy(stopLossPrice = beMove.newStopLoss)
        val pullback = BotTradeRiskEngine.evaluateProtection(
            trade = lockedTrade,
            currentPrice = 2650.40,
            trailingStopPoints = 80.0,
            breakevenTriggerPoints = 100.0,
            breakevenOffsetPoints = 10.0
        )
        assertNull(pullback)
    }

    @Test
    fun sellTrade_trailsStopDownwardOneWay() {
        // XAUUSD point = 0.01; trailing 150 pts = $1.50
        val trade = PaperTradeEntity(
            id = 2L,
            strategyId = 10L,
            strategyName = "Gold Short",
            symbol = "XAUUSD",
            timeframe = "5m",
            direction = "SELL",
            entryPrice = 2660.00,
            lotSize = 0.05,
            stopLossPrice = 2663.00,
            takeProfitPrice = 2650.00,
            reason = "Short",
            status = "OPEN"
        )

        // Price drops to 2656.00 -> trail SL = 2656.00 + 1.50 = 2657.50 (strictly lower than 2663.00)
        val trail1 = BotTradeRiskEngine.evaluateProtection(
            trade = trade,
            currentPrice = 2656.00,
            trailingStopPoints = 150.0,
            breakevenTriggerPoints = 0.0,
            breakevenOffsetPoints = 0.0
        )
        assertNotNull(trail1)
        assertEquals(TradeProtectionKind.TRAILING_STOP, trail1!!.kind)
        assertEquals(2657.50, trail1.newStopLoss, 1e-4)

        // Price bounces to 2657.00 -> candidate 2658.50 is worse than 2657.50 -> must not widen
        val bounced = BotTradeRiskEngine.evaluateProtection(
            trade = trade.copy(stopLossPrice = trail1.newStopLoss),
            currentPrice = 2657.00,
            trailingStopPoints = 150.0,
            breakevenTriggerPoints = 0.0,
            breakevenOffsetPoints = 0.0
        )
        assertNull(bounced)
    }

    // --- 2. Multi-Symbol Concurrent Stream Resolver ---

    @Test
    fun multiStreamResolver_returnsOnlyExtraRunningBotStreamsDeduplicated() {
        val strategies = listOf(
            CustomStrategyEntity(
                id = 1L,
                name = "Gold 1m",
                code = "",
                instrumentsCsv = "XAUUSD",
                timeframe = "1m",
                isEnabled = true,
                isPaused = false
            ),
            CustomStrategyEntity(
                id = 2L,
                name = "Crypto + FX",
                code = "",
                instrumentsCsv = "BTCUSD, EURUSD",
                timeframe = "5m",
                isEnabled = true,
                isPaused = false
            ),
            CustomStrategyEntity(
                id = 3L,
                name = "Duplicate BTC",
                code = "",
                instrumentsCsv = "BTCUSD",
                timeframe = "5m",
                isEnabled = true,
                isPaused = false
            ),
            CustomStrategyEntity(
                id = 4L,
                name = "Paused ETH",
                code = "",
                instrumentsCsv = "ETHUSD",
                timeframe = "15m",
                isEnabled = true,
                isPaused = true
            ),
            CustomStrategyEntity(
                id = 5L,
                name = "Stopped GBP",
                code = "",
                instrumentsCsv = "GBPUSD",
                timeframe = "1h",
                isEnabled = false,
                isPaused = false
            )
        )

        val extra = BotMultiStreamResolver.resolveExtraTargets(
            strategies = strategies,
            primaryChartSymbol = "XAUUSD",
            primaryChartTimeframe = ChartTimeframe.M1
        )

        assertEquals(2, extra.size)
        assertTrue(extra.contains(BackgroundBotStreamTarget("BTCUSD", ChartTimeframe.M5)))
        assertTrue(extra.contains(BackgroundBotStreamTarget("EURUSD", ChartTimeframe.M5)))
    }

    // --- 3. Heikin Ashi Candle Transform ---

    @Test
    fun heikinAshiTransform_computesExactSmoothedOhlcAndPreservesTimestamps() {
        assertEquals(ChartStyle.HEIKIN_ASHI, ChartStyle.fromRaw("HEIKIN_ASHI"))

        val raw = listOf(
            MarketCandle(1_000_000L, open = 100.0, high = 110.0, low = 95.0, close = 105.0, volume = 50.0),
            MarketCandle(1_060_000L, open = 106.0, high = 120.0, low = 102.0, close = 118.0, volume = 75.0)
        )
        val ha = MarketCandleTransforms.toHeikinAshi(raw)
        assertEquals(2, ha.size)

        // Bar 0: haClose = (100+110+95+105)/4 = 102.5; haOpen = (100+105)/2 = 102.5
        assertEquals(1_000_000L, ha[0].openTimeEpochMs)
        assertEquals(102.5, ha[0].open, 1e-6)
        assertEquals(102.5, ha[0].close, 1e-6)
        assertEquals(110.0, ha[0].high, 1e-6)
        assertEquals(95.0, ha[0].low, 1e-6)

        // Bar 1: haClose = (106+120+102+118)/4 = 111.5; haOpen = (102.5+102.5)/2 = 102.5
        assertEquals(1_060_000L, ha[1].openTimeEpochMs)
        assertEquals(102.5, ha[1].open, 1e-6)
        assertEquals(111.5, ha[1].close, 1e-6)
        assertEquals(120.0, ha[1].high, 1e-6)
        assertEquals(102.0, ha[1].low, 1e-6)
    }

    // --- 4. Bot Equity Curve & Pro Performance Analytics ---

    @Test
    fun botPerformanceAnalytics_computesEquityCurveProfitFactorDrawdownAndStreak() {
        // Bot.trades is newest-first: chronological sequence is +200, -100, +50, +150
        val newestFirstTrades = listOf(
            Trade("t4", "XAUUSD", TradeSide.BUY, 150.0, "14:00"),
            Trade("t3", "XAUUSD", TradeSide.BUY, 50.0, "13:00"),
            Trade("t2", "XAUUSD", TradeSide.SELL, -100.0, "12:00"),
            Trade("t1", "XAUUSD", TradeSide.BUY, 200.0, "11:00")
        )

        val metrics = BotPerformanceAnalytics.compute(
            trades = newestFirstTrades,
            startingBalanceUsd = 10_000.0,
            newestFirst = true
        )

        assertEquals(4, metrics.totalTrades)
        assertEquals(3, metrics.wins)
        assertEquals(1, metrics.losses)
        assertEquals(75.0, metrics.winRatePercent, 1e-4)
        assertEquals(300.0, metrics.netProfitLossUsd, 1e-4)
        assertEquals(10_300.0, metrics.endingEquityUsd, 1e-4)
        // Profit Factor = (200 + 50 + 150) / 100 = 4.0
        assertEquals(4.0, metrics.profitFactor, 1e-4)
        // Peak after t1 = 10_200 -> drops to 10_100 after t2 => $100 drawdown (100 / 10200 * 100 = 0.9804%)
        assertEquals(100.0, metrics.maxDrawdownUsd, 1e-4)
        assertEquals((100.0 / 10_200.0) * 100.0, metrics.maxDrawdownPercent, 1e-4)
        // Expectancy = 300 / 4 = +75.0
        assertEquals(75.0, metrics.expectancyUsd, 1e-4)
        assertEquals(200.0, metrics.bestTradeUsd, 1e-4)
        assertEquals(-100.0, metrics.worstTradeUsd, 1e-4)
        assertEquals("2W", metrics.currentStreakLabel)
        // Points: Start (10000), t1 (10200), t2 (10100), t3 (10150), t4 (10300)
        assertEquals(5, metrics.points.size)
        assertEquals(10_200.0, metrics.points[1].cumulativeEquityUsd, 1e-4)
        assertEquals(10_100.0, metrics.points[2].cumulativeEquityUsd, 1e-4)
        assertEquals(10_300.0, metrics.points[4].cumulativeEquityUsd, 1e-4)
    }

    @Test
    fun botPerformanceAnalytics_handlesAllWinsPortfolioGracefully() {
        val bot = Bot(
            id = "b1",
            name = "Winner",
            isRunning = true,
            lotSize = 0.05,
            maxDailyLoss = 200.0,
            trades = listOf(
                Trade("a", "EURUSD", TradeSide.BUY, 80.0, "10:00"),
                Trade("b", "EURUSD", TradeSide.BUY, 40.0, "09:00")
            )
        )
        val portfolio = BotPerformanceAnalytics.computePortfolio(listOf(bot), startingBalanceUsd = 5_000.0)
        assertTrue(portfolio.profitFactor.isInfinite())
        assertEquals("∞", portfolio.profitFactorDisplay)
        assertEquals(0.0, portfolio.maxDrawdownUsd, 1e-4)
        assertEquals(5_120.0, portfolio.endingEquityUsd, 1e-4)
    }
}
