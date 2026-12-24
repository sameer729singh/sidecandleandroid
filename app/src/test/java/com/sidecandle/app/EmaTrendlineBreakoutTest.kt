package com.sidecandle.app

import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.ematrendline.BacktestParams
import com.sidecandle.app.ematrendline.ConfirmedPivot
import com.sidecandle.app.ematrendline.DailyRiskStats
import com.sidecandle.app.ematrendline.EmaTrailReference
import com.sidecandle.app.ematrendline.EmaTrendlineBacktester
import com.sidecandle.app.ematrendline.EmaTrendlineBreakoutEngine
import com.sidecandle.app.ematrendline.EmaTrendlineConfig
import com.sidecandle.app.ematrendline.EmaTrendlineExecutionMode
import com.sidecandle.app.ematrendline.EmaTrendlineTrade
import com.sidecandle.app.ematrendline.InstrumentContractSpec
import com.sidecandle.app.ematrendline.StopLossBufferMode
import com.sidecandle.app.ematrendline.TrailingStopMode
import com.sidecandle.app.ematrendline.TrendBias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EmaTrendlineBreakoutTest {

    private val baseTimeMs = 1_700_000_000_000L
    private val step15m = 900_000L

    private fun bar(i: Int, open: Double, high: Double, low: Double, close: Double): OhlcvCandle =
        OhlcvCandle(baseTimeMs + i * step15m, open, high, low, close, 100.0)

    @Test
    fun confirmedPivots_areStrictlyNonRepainting() {
        val candles = listOf(
            bar(0, 100.0, 102.0, 99.0, 101.0),
            bar(1, 101.0, 104.0, 100.0, 103.0),
            bar(2, 103.0, 106.0, 102.0, 105.0),
            bar(3, 105.0, 115.0, 104.0, 110.0), // true pivot high at index 3
            bar(4, 110.0, 108.0, 103.0, 104.0),
            bar(5, 104.0, 106.0, 101.0, 102.0),
            bar(6, 102.0, 104.0, 99.0, 100.0)
        )
        // With pivotLength=3, index 3 cannot be confirmed at bar 5 (only 2 right bars closed)
        val atBar5 = EmaTrendlineBreakoutEngine.detectConfirmedPivots(candles, pivotLength = 3, maxBarIndexInclusive = 5)
        assertTrue(atBar5.none { it.barIndex == 3 && it.isHigh })

        // At bar 6 (3 right bars closed), index 3 MUST confirm
        val atBar6 = EmaTrendlineBreakoutEngine.detectConfirmedPivots(candles, pivotLength = 3, maxBarIndexInclusive = 6)
        val pivot = atBar6.firstOrNull { it.barIndex == 3 && it.isHigh }
        assertNotNull(pivot)
        assertEquals(115.0, pivot!!.price, 1e-6)
        assertEquals(6, pivot.confirmedAtBarIndex)
    }

    @Test
    fun biasAndChopFilter_enforce200EmaAndRejectFlatMarket() {
        val cfg = EmaTrendlineConfig(emaTrendPeriod = 200, enableChopFilter = true)

        // Flat sideways series around 2000.0 -> CHOP
        val flat = List(230) { i -> bar(i, 2000.0, 2000.5, 1999.5, 2000.0) }
        val flatSeries = EmaTrendlineBreakoutEngine.computeSeries(flat, cfg)
        val (flatBias, flatReason) = EmaTrendlineBreakoutEngine.evaluateBias(flat, flatSeries, flat.lastIndex, cfg)
        assertEquals(TrendBias.CHOP, flatBias)
        assertTrue(flatReason.startsWith("Rejected:"))

        // Clean uptrend -> BULLISH
        val up = List(230) { i ->
            val p = 1900.0 + i * 1.5
            bar(i, p - 0.5, p + 1.5, p - 1.5, p + 0.5)
        }
        val upSeries = EmaTrendlineBreakoutEngine.computeSeries(up, cfg)
        val (upBias, _) = EmaTrendlineBreakoutEngine.evaluateBias(up, upSeries, up.lastIndex, cfg)
        assertEquals(TrendBias.BULLISH, upBias)

        // Clean downtrend -> BEARISH
        val down = List(230) { i ->
            val p = 2400.0 - i * 1.5
            bar(i, p + 0.5, p + 1.5, p - 1.5, p - 0.5)
        }
        val downSeries = EmaTrendlineBreakoutEngine.computeSeries(down, cfg)
        val (downBias, _) = EmaTrendlineBreakoutEngine.evaluateBias(down, downSeries, down.lastIndex, cfg)
        assertEquals(TrendBias.BEARISH, downBias)
    }

    @Test
    fun warmingUp_whenLessThan200Candles() {
        val cfg = EmaTrendlineConfig(emaTrendPeriod = 200)
        val shortCandles = List(120) { i -> bar(i, 2000.0, 2002.0, 1998.0, 2001.0) }
        val series = EmaTrendlineBreakoutEngine.computeSeries(shortCandles, cfg)
        val (bias, reason) = EmaTrendlineBreakoutEngine.evaluateBias(shortCandles, series, shortCandles.lastIndex, cfg)
        assertEquals(TrendBias.WARMING_UP, bias)
        assertTrue(reason.contains("Warming up"))
    }

    @Test
    fun slBufferModes_calculateAccurately() {
        val atr = 4.0
        val tick = 0.01
        val price = 2000.0

        val atrCfg = EmaTrendlineConfig(slBufferMode = StopLossBufferMode.ATR_FRACTION, slBufferValue = 0.25)
        assertEquals(1.0, EmaTrendlineBreakoutEngine.computeSlBuffer(price, atr, tick, atrCfg), 1e-6)

        val pctCfg = EmaTrendlineConfig(slBufferMode = StopLossBufferMode.PERCENT, slBufferValue = 0.1)
        assertEquals(2.0, EmaTrendlineBreakoutEngine.computeSlBuffer(price, atr, tick, pctCfg), 1e-6)

        val ptsCfg = EmaTrendlineConfig(slBufferMode = StopLossBufferMode.FIXED_POINTS, slBufferValue = 50.0)
        assertEquals(0.50, EmaTrendlineBreakoutEngine.computeSlBuffer(price, atr, tick, ptsCfg), 1e-6)
    }

    @Test
    fun positionSizing_respectsBothRiskPercentAndMaxAllocationCap() {
        val contract = InstrumentContractSpec.forSymbol("XAUUSD") // contract=100, lev=100, tick=0.01, tickVal=1.0
        // Equity $10,000, Risk 1% = $100, wide stop ($10) -> risk-limited lot ~ 0.09
        val riskCfg = EmaTrendlineConfig(riskPercentPerTrade = 1.0, maxEquityAllocationPercent = 25.0)
        val riskSized = EmaTrendlineBreakoutEngine.computePositionSize(10_000.0, 2000.0, 1990.0, riskCfg, contract)
        assertTrue(riskSized.accepted)
        assertTrue(riskSized.allocationPercentUsed <= 25.0 + 1e-6)
        assertTrue(riskSized.riskAmountUsd <= 105.0)

        // Ultra-tight stop ($0.20) with high risk% -> MUST be capped by 25% Max Equity Allocation ($2,500 margin)
        val allocCfg = EmaTrendlineConfig(riskPercentPerTrade = 5.0, maxEquityAllocationPercent = 25.0)
        val allocSized = EmaTrendlineBreakoutEngine.computePositionSize(10_000.0, 2000.0, 1999.80, allocCfg, contract)
        assertTrue(allocSized.accepted)
        assertTrue(allocSized.allocationPercentUsed <= 25.0 + 1e-6)
        assertTrue(allocSized.marginRequiredUsd <= 2500.0 + 1e-6)

        // Tiny equity where minimum lot exceeds allocation cap -> rejected cleanly
        val rejected = EmaTrendlineBreakoutEngine.computePositionSize(50.0, 2000.0, 1950.0, riskCfg, contract)
        assertFalse(rejected.accepted)
        assertNotNull(rejected.rejectReason)
    }

    @Test
    fun trendlineDetection_buildsDescendingResistanceAndRejectsInvalidatedLines() {
        val pivots = listOf(
            ConfirmedPivot(10, 100L, 2050.0, isHigh = true, confirmedAtBarIndex = 13),
            ConfirmedPivot(22, 200L, 2038.0, isHigh = true, confirmedAtBarIndex = 25),
            ConfirmedPivot(34, 300L, 2026.0, isHigh = true, confirmedAtBarIndex = 37)
        )
        val candles = List(45) { i ->
            val ceiling = 2050.0 - (i - 10) * 1.0
            val c = (ceiling - 4.0).coerceAtLeast(2000.0)
            bar(i, c - 1.0, c + 1.0, c - 2.0, c)
        }
        val cfg = EmaTrendlineConfig(minTrendlineTouches = 2, maxTrendlineSteepnessAtrPerBar = 2.0, touchToleranceAtr = 0.5)
        val (res, sup) = EmaTrendlineBreakoutEngine.detectActiveTrendlines(candles, pivots, breakoutBarIndex = 40, atr = 4.0, config = cfg)
        assertNotNull(res)
        assertNull(sup)
        assertEquals(3, res!!.touchCount)
        assertTrue(res.slopePerBar < 0.0)
    }

    @Test
    fun tradeLifecycle_breakevenIsMonotonicAndPartialTpExecutes() {
        val contract = InstrumentContractSpec.forSymbol("XAUUSD")
        val cfg = EmaTrendlineConfig(
            enableBreakeven = true,
            breakevenTriggerR = 1.0,
            estimatedCostBufferPoints = 10.0,
            enablePartialTakeProfit = true,
            partialTakeProfitPercent = 50.0,
            trailingMode = TrailingStopMode.SWING_PIVOT
        )
        val trade = EmaTrendlineTrade(
            id = "T1", setupKey = "K1", symbol = "XAUUSD", timeframe = "15m",
            direction = "BUY", mode = EmaTrendlineExecutionMode.PAPER, status = "OPEN",
            openedAtMs = baseTimeMs, entryPrice = 2000.0, initialLotSize = 0.20, remainingLotSize = 0.20,
            initialHardStopLoss = 1995.0, activeStopLoss = 1995.0, firstTakeProfit = 2010.0
        )

        // Bar reaches +1R (2005.0) -> Breakeven shifts SL to 2000.10
        val bar1 = bar(1, 2000.0, 2006.0, 1999.0, 2005.0)
        val afterBe = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
            trade, bar1, bar(0, 1999.0, 2001.0, 1998.0, 2000.0),
            2004.0, 2002.0, 2003.0, 2001.5, null, null, cfg, contract
        )
        assertTrue(afterBe.breakevenMoved)
        assertEquals(2000.10, afterBe.activeStopLoss, 1e-6)

        // Bar reaches TP1 (2010.0) -> 50% partial booked, remaining lot 0.10, SL stays >= BE
        val bar2 = bar(2, 2005.0, 2011.0, 2004.0, 2009.5)
        val afterPartial = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
            afterBe, bar2, bar1,
            2008.0, 2005.0, 2004.0, 2002.0, null, null, cfg, contract
        )
        assertEquals("OPEN", afterPartial.status)
        assertTrue(afterPartial.partialClosed)
        assertEquals(0.10, afterPartial.remainingLotSize, 1e-6)
        assertTrue(afterPartial.partialRealizedPnlUsd > 0.0)
        assertTrue(afterPartial.activeStopLoss >= afterBe.activeStopLoss)

        // Confirmed pivot low at 1990 (below BE) must NOT widen stop backwards!
        val lowPivot = ConfirmedPivot(1, baseTimeMs, 1990.0, false, 2)
        val afterLowerPivot = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
            afterPartial, bar(3, 2009.5, 2012.0, 2008.0, 2011.0), bar2,
            2010.0, 2007.0, 2008.0, 2005.0, lowPivot, null, cfg, contract
        )
        assertTrue(afterLowerPivot.activeStopLoss >= afterPartial.activeStopLoss)

        // Confirmed pivot low at 2006 (above BE) MUST tighten trailing stop up to 2006.0
        val higherPivot = ConfirmedPivot(3, baseTimeMs, 2006.0, false, 4)
        val afterHigherPivot = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
            afterLowerPivot, bar(4, 2011.0, 2014.0, 2010.0, 2013.0), bar(3, 2009.5, 2012.0, 2008.0, 2011.0),
            2012.0, 2009.0, 2010.0, 2007.0, higherPivot, null, cfg, contract
        )
        assertEquals(2006.0, afterHigherPivot.activeStopLoss, 1e-6)
    }

    @Test
    fun emaCrossTrail_closesRunnerOnCrossunder() {
        val contract = InstrumentContractSpec.forSymbol("XAUUSD")
        val cfg = EmaTrendlineConfig(trailingMode = TrailingStopMode.EMA_9_20, emaTrailReference = EmaTrailReference.EMA_9_20_CROSS)
        val trade = EmaTrendlineTrade(
            id = "T2", setupKey = "K2", symbol = "XAUUSD", timeframe = "15m",
            direction = "BUY", mode = EmaTrendlineExecutionMode.PAPER, status = "OPEN",
            openedAtMs = baseTimeMs, entryPrice = 2000.0, initialLotSize = 0.10, remainingLotSize = 0.10,
            initialHardStopLoss = 1995.0, activeStopLoss = 2000.2, firstTakeProfit = 2030.0,
            breakevenMoved = true
        )
        val closed = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
            trade = trade,
            bar = bar(5, 2012.0, 2013.0, 2009.0, 2010.0),
            prevBar = bar(4, 2013.0, 2014.0, 2011.0, 2012.0),
            ema9 = 2009.0, ema20 = 2010.0,
            prevEma9 = 2011.0, prevEma20 = 2010.5,
            latestConfirmedPivotLow = null, latestConfirmedPivotHigh = null,
            config = cfg, contract = contract
        )
        assertEquals("CLOSED", closed.status)
        assertTrue(closed.exitReason.contains("crossunder"))
        assertTrue(closed.realizedPnlUsd > 0.0)
    }

    @Test
    fun dailyRiskLocks_blockNewEntries() {
        val cfg = EmaTrendlineConfig(emaTrendPeriod = 200, maxDailyLossPercent = 3.0, maxConsecutiveLosses = 3, maxDailyTrades = 5)
        val candles = List(230) { i ->
            val p = 1900.0 + i * 1.5
            bar(i, p - 0.5, p + 1.5, p - 1.5, p + 0.5)
        }
        val series = EmaTrendlineBreakoutEngine.computeSeries(candles, cfg)
        val contract = InstrumentContractSpec.forSymbol("XAUUSD")

        val lossLocked = EmaTrendlineBreakoutEngine.evaluateBar(
            candles, series, candles.lastIndex, cfg, contract, 10_000.0, 0, emptySet(),
            DailyRiskStats(dayKeyUtc = "2026-12-19", realizedPnlUsd = -350.0)
        )
        assertTrue(lossLocked.reason.contains("daily loss limit"))

        val consecLocked = EmaTrendlineBreakoutEngine.evaluateBar(
            candles, series, candles.lastIndex, cfg, contract, 10_000.0, 0, emptySet(),
            DailyRiskStats(dayKeyUtc = "2026-12-19", consecutiveLosses = 3)
        )
        assertTrue(consecLocked.reason.contains("consecutive losses"))
    }

    @Test
    fun backtester_runsDeterministicallyAndValidatesWarmup() {
        val cfg = EmaTrendlineConfig(emaTrendPeriod = 200)
        val tooShort = List(50) { i -> bar(i, 2000.0, 2002.0, 1998.0, 2001.0) }
        val errReport = EmaTrendlineBacktester.run(tooShort, cfg, BacktestParams())
        assertNotNull(errReport.errorMessage)

        val series = List(320) { i ->
            val trend = 1900.0 + i * 0.8
            val wave = kotlin.math.sin(i * 0.25) * 6.0
            val c = trend + wave
            bar(i, c - 1.0, c + 2.5, c - 2.5, c)
        }
        val run1 = EmaTrendlineBacktester.run(series, cfg, BacktestParams(startingEquityUsd = 10_000.0))
        val run2 = EmaTrendlineBacktester.run(series, cfg, BacktestParams(startingEquityUsd = 10_000.0))
        assertNull(run1.errorMessage)
        assertEquals(run1.endingEquityUsd, run2.endingEquityUsd, 1e-6)
        assertEquals(run1.stats.totalTrades, run2.stats.totalTrades)
        assertTrue(abs(run1.stats.maxDrawdownPercent) >= 0.0)
        assertTrue(run1.equityCurve.isNotEmpty())
    }
}
