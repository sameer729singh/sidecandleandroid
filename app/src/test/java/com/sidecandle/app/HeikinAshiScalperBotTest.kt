package com.sidecandle.app

import com.sidecandle.app.customstrategy.BotExecutionContext
import com.sidecandle.app.customstrategy.BotLifecycleEvent
import com.sidecandle.app.customstrategy.BotOrderActionType
import com.sidecandle.app.customstrategy.BotParamInspector
import com.sidecandle.app.customstrategy.BotParamType
import com.sidecandle.app.customstrategy.BotPositionSnapshot
import com.sidecandle.app.customstrategy.BotTickSnapshot
import com.sidecandle.app.customstrategy.CustomStrategyTemplates
import com.sidecandle.app.customstrategy.Mt5BotSandboxEngine
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.customstrategy.TechnicalIndicators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneOffset
import kotlin.math.sin

class HeikinAshiScalperBotTest {

    private val haTemplate = CustomStrategyTemplates.ALL.first {
        it.id == CustomStrategyTemplates.HEIKIN_ASHI_SCALPER_TEMPLATE_ID
    }

    @Test
    fun templateCompilesCleanlyAndExposesAllElevenMql5Parameters() {
        val validation = Mt5BotSandboxEngine.validate(haTemplate.code)
        assertTrue("Validation failed: ${validation.summary}", validation.isValid)
        assertTrue("Expected zero warnings/errors", validation.diagnostics.isEmpty())

        val params = BotParamInspector.extractParams(haTemplate.code)
        val byName = params.associateBy { it.name }
        assertEquals(11, params.size)
        assertEquals(BotParamType.DECIMAL, byName["lots"]?.type)
        assertEquals("0.01", byName["lots"]?.rawValue)
        assertEquals(BotParamType.INTEGER, byName["sl_points"]?.type)
        assertEquals("300", byName["sl_points"]?.rawValue)
        assertEquals("300", byName["tp_points"]?.rawValue)
        assertEquals(BotParamType.BOOLEAN, byName["no_wick"]?.type)
        assertEquals("True", byName["no_wick"]?.rawValue)
        assertEquals(BotParamType.BOOLEAN, byName["close_on_flip"]?.type)
        assertEquals("True", byName["close_on_flip"]?.rawValue)
        assertEquals(BotParamType.BOOLEAN, byName["use_ema"]?.type)
        assertEquals("True", byName["use_ema"]?.rawValue)
        assertEquals("50", byName["ema_period"]?.rawValue)
        assertEquals("30", byName["max_spread"]?.rawValue)
        assertEquals("0", byName["start_hour"]?.rawValue)
        assertEquals("24", byName["end_hour"]?.rawValue)
    }

    @Test
    fun quickParamUpdaterRewritesParamsInPlaceAndKeepsCodeValid() {
        var updated = BotParamInspector.updateParam(haTemplate.code, "lots", "0.05")
        updated = BotParamInspector.updateParam(updated, "no_wick", "False")
        updated = BotParamInspector.updateParam(updated, "ema_period", "21")
        updated = BotParamInspector.updateParam(updated, "sl_points", "0")

        val params = BotParamInspector.extractParams(updated).associateBy { it.name }
        assertEquals("0.05", params["lots"]?.rawValue)
        assertEquals("False", params["no_wick"]?.rawValue)
        assertEquals("21", params["ema_period"]?.rawValue)
        assertEquals("0", params["sl_points"]?.rawValue)

        val validation = Mt5BotSandboxEngine.validate(updated)
        assertTrue("Updated bot code must remain valid: ${validation.summary}", validation.isValid)
    }

    @Test
    fun buysOnFlatBullishHaFlipAboveEma50WithExactSlTpAndSpreadCheck() {
        val candles = buildBullishFlipCandlesAboveEma50(utcHour = 10)
        // Confirm our fixture indeed satisfies HA flip + flat bottom + close > EMA 50
        val ha = TechnicalIndicators.heikinAshi(candles)
        val ema50 = TechnicalIndicators.ema(candles.map { it.close }, 50)
        assertTrue(ha.close.last() > ha.open.last())
        assertTrue(ha.close[ha.close.size - 2] < ha.open[ha.open.size - 2])
        assertTrue(ha.open.last() - ha.low.last() <= 0.01)
        assertTrue(candles.last().close > ema50.last())

        val lastClose = candles.last().close
        val point = 0.01
        val ask = lastClose + 0.15 // 15 points spread <= 30

        val initRes = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_INIT,
            context = BotExecutionContext(symbol = "XAUUSD", timeframe = "5m", candles = candles)
        )
        assertTrue(initRes.success)

        // 1. Spread within InpMaxSpread (15 <= 30) -> executes BUY with SL/TP 300 pts from ask
        val barRes = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                tick = BotTickSnapshot("XAUUSD", bid = lastClose, ask = ask, last = lastClose, spreadPoints = 15.0, timestampMs = candles.last().timestampMs),
                stateMap = initRes.updatedStateMap,
                paramsMap = initRes.updatedParamsMap
            )
        )
        assertTrue("on_bar failed: ${barRes.errorMessage}", barRes.success)
        assertEquals(1, barRes.actions.size)
        val buy = barRes.actions.first()
        assertEquals(BotOrderActionType.BUY, buy.type)
        assertEquals(0.01, buy.lot, 1e-6)
        assertEquals(ask - 300.0 * point, buy.sl!!, 1e-4)
        assertEquals(ask + 300.0 * point, buy.tp!!, 1e-4)

        // 2. Spread above InpMaxSpread (35 > 30) -> entry skipped
        val wideSpreadRes = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                tick = BotTickSnapshot("XAUUSD", bid = lastClose, ask = lastClose + 0.35, last = lastClose, spreadPoints = 35.0, timestampMs = candles.last().timestampMs),
                stateMap = initRes.updatedStateMap,
                paramsMap = initRes.updatedParamsMap
            )
        )
        assertTrue(wideSpreadRes.success)
        assertTrue("Wide spread should block entry", wideSpreadRes.actions.isEmpty())

        // 3. When sl_points = 0, BUY emits null stopLoss (matching MQL5 0 = none)
        val zeroSlCode = BotParamInspector.updateParam(haTemplate.code, "sl_points", "0")
        val initZeroSl = Mt5BotSandboxEngine.executeEvent(
            code = zeroSlCode,
            event = BotLifecycleEvent.ON_INIT,
            context = BotExecutionContext(symbol = "XAUUSD", timeframe = "5m", candles = candles)
        )
        val zeroSlBar = Mt5BotSandboxEngine.executeEvent(
            code = zeroSlCode,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                tick = BotTickSnapshot("XAUUSD", bid = lastClose, ask = ask, last = lastClose, spreadPoints = 15.0, timestampMs = candles.last().timestampMs),
                stateMap = initZeroSl.updatedStateMap,
                paramsMap = initZeroSl.updatedParamsMap
            )
        )
        assertEquals(1, zeroSlBar.actions.size)
        assertNull("SL=0 should omit stop loss", zeroSlBar.actions.first().sl)
    }

    @Test
    fun closesOpenBuyPositionWhenHeikinAshiFlipsBearish() {
        val candles = buildBearishFlipCandles()
        val ha = TechnicalIndicators.heikinAshi(candles)
        assertTrue("Latest HA bar must be bearish", ha.close.last() < ha.open.last())

        val initRes = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_INIT,
            context = BotExecutionContext(symbol = "XAUUSD", timeframe = "5m", candles = candles)
        )

        val openBuy = BotPositionSnapshot(
            id = "pos_101",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.01,
            entryPrice = candles.last().close - 2.0,
            stopLoss = candles.last().close - 5.0,
            takeProfit = candles.last().close + 5.0,
            floatingPnl = 2.0
        )

        val barRes = Mt5BotSandboxEngine.executeEvent(
            code = haTemplate.code,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                positions = listOf(openBuy),
                stateMap = initRes.updatedStateMap,
                paramsMap = initRes.updatedParamsMap
            )
        )
        assertTrue("Flip close failed: ${barRes.errorMessage}", barRes.success)
        assertTrue(
            "Expected CLOSE action for pos_101 on bearish HA flip",
            barRes.actions.any { it.type == BotOrderActionType.CLOSE && it.positionId == "pos_101" }
        )
    }

    @Test
    fun sessionHourFilterRespectsOvernightWrapAroundWindow() {
        val candlesAtHour10 = buildBullishFlipCandlesAboveEma50(utcHour = 10)
        val candlesAtHour23 = buildBullishFlipCandlesAboveEma50(utcHour = 23)

        // Overnight session: 22:00 -> 06:00 UTC
        var nightCode = BotParamInspector.updateParam(haTemplate.code, "start_hour", "22")
        nightCode = BotParamInspector.updateParam(nightCode, "end_hour", "6")

        val initRes = Mt5BotSandboxEngine.executeEvent(
            code = nightCode,
            event = BotLifecycleEvent.ON_INIT,
            context = BotExecutionContext(symbol = "XAUUSD", timeframe = "5m", candles = candlesAtHour10)
        )

        val daytimeRes = Mt5BotSandboxEngine.executeEvent(
            code = nightCode,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candlesAtHour10,
                stateMap = initRes.updatedStateMap,
                paramsMap = initRes.updatedParamsMap
            )
        )
        assertTrue("Hour 10 is outside 22..6 session", daytimeRes.actions.isEmpty())

        val nightRes = Mt5BotSandboxEngine.executeEvent(
            code = nightCode,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candlesAtHour23,
                stateMap = initRes.updatedStateMap,
                paramsMap = initRes.updatedParamsMap
            )
        )
        assertEquals("Hour 23 is inside 22..6 session", 1, nightRes.actions.size)
        assertEquals(BotOrderActionType.BUY, nightRes.actions.first().type)
    }

    @Test
    fun backtesterExecutesHeikinAshiScalperEndToEndWithoutErrors() {
        val candles = buildBullishFlipCandlesAboveEma50(utcHour = 10).toMutableList()
        // Append follow-through bullish bars then a bearish HA flip so the backtester opens and closes a trade
        val lastBar = candles.last()
        var cursor = lastBar.close
        for (i in 1..6) {
            val nextClose = cursor + 1.2
            candles += OhlcvCandle(
                timestampMs = lastBar.timestampMs + i * 300_000L,
                open = cursor,
                high = nextClose + 0.3,
                low = cursor - 0.1,
                close = nextClose,
                volume = 120.0
            )
            cursor = nextClose
        }
        for (i in 7..12) {
            val nextClose = cursor - 3.5
            candles += OhlcvCandle(
                timestampMs = lastBar.timestampMs + i * 300_000L,
                open = cursor,
                high = cursor + 0.1,
                low = nextClose - 0.3,
                close = nextClose,
                volume = 140.0
            )
            cursor = nextClose
        }

        val result = StrategyBacktester.runBacktest(
            strategyName = "HeikinAshiScalper",
            code = haTemplate.code,
            language = StrategyLanguage.PYTHON_MT5_BOT,
            symbol = "XAUUSD",
            timeframe = "5m",
            datasetLabel = "XAUUSD 5m Test",
            candles = candles,
            stopLossPoints = 300.0,
            takeProfitPoints = 300.0,
            lotSize = 0.01
        )
        assertNull("Backtest should succeed without errors: ${result.errorMessage}", result.errorMessage)
        assertTrue("Backtest should evaluate bars", result.barsEvaluated >= 40)
        assertTrue("Expected at least 1 closed trade on HA flip", result.totalTrades >= 1)
        assertTrue("Equity curve should be populated", result.equityCurve.size >= 2)
    }

    private fun buildBullishFlipCandlesAboveEma50(utcHour: Int): List<OhlcvCandle> {
        val lastBarTime = ZonedDateTime.of(2026, 5, 1, utcHour, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val total = 70
        val candles = ArrayList<OhlcvCandle>(total)
        // Steady uptrend so EMA 50 sits well below recent closes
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
        // Two pullback bearish bars so ha[p] (index -2) is clearly bearish while staying above EMA 50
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
        // Final bar: strong bullish bar with low >= haOpen so haOpen - haLow == 0 (flat bottom!)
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

    private fun buildBearishFlipCandles(): List<OhlcvCandle> {
        val lastBarTime = ZonedDateTime.of(2026, 5, 1, 14, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val total = 65
        val candles = ArrayList<OhlcvCandle>(total)
        for (i in 0 until total - 1) {
            val base = 2320.0 + i * 0.8
            candles += OhlcvCandle(
                timestampMs = lastBarTime - (total - 1 - i) * 300_000L,
                open = base,
                high = base + 1.2,
                low = base - 0.2,
                close = base + 0.9,
                volume = 100.0
            )
        }
        val prevClose = candles.last().close
        candles += OhlcvCandle(
            timestampMs = lastBarTime,
            open = prevClose,
            high = prevClose + 0.1,
            low = prevClose - 8.0,
            close = prevClose - 7.5,
            volume = 180.0
        )
        return candles
    }
}
