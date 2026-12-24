package com.sidecandle.app

import com.sidecandle.app.customstrategy.BotAccountSnapshot
import com.sidecandle.app.customstrategy.BotExecutionContext
import com.sidecandle.app.customstrategy.BotLifecycleEvent
import com.sidecandle.app.customstrategy.BotTickSnapshot
import com.sidecandle.app.customstrategy.CustomStrategyTemplates
import com.sidecandle.app.customstrategy.Mql5ToBotConverter
import com.sidecandle.app.customstrategy.Mt5BotSandboxEngine
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.customstrategy.StrategyLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class Mt5BotSandboxEngineTest {

    private fun buildSyntheticCandles(count: Int = 120): List<OhlcvCandle> {
        val baseTime = 1_700_000_000_000L
        var price = 2000.0
        return (0 until count).map { idx ->
            val wave = sin(idx / 6.0) * 14.0 + (idx * 0.08)
            val open = price
            val close = 2000.0 + wave
            val high = maxOf(open, close) + 3.5
            val low = minOf(open, close) - 3.5
            price = close
            OhlcvCandle(
                timestampMs = baseTime + idx * 300_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 120.0 + (idx % 25) * 10.0
            )
        }
    }

    @Test
    fun starterMt5BotTemplates_validateAndBacktestCleanly() {
        val mt5Templates = CustomStrategyTemplates.ALL.filter {
            it.language == StrategyLanguage.PYTHON_MT5_BOT
        }
        assertTrue("Expected at least 3 MT5 Bot templates", mt5Templates.size >= 3)

        val candles = buildSyntheticCandles(140)
        mt5Templates.forEach { tpl ->
            val validation = Mt5BotSandboxEngine.validate(tpl.code)
            assertTrue(
                "Template '${tpl.name}' failed validation: ${validation.summary}",
                validation.isValid
            )
            val report = StrategyBacktester.runBacktest(
                strategyName = tpl.name,
                code = tpl.code,
                language = StrategyLanguage.PYTHON_MT5_BOT,
                symbol = "XAUUSD",
                timeframe = "5m",
                datasetLabel = "UnitTest",
                candles = candles,
                lotSize = 0.05,
                stopLossPoints = 250.0,
                takeProfitPoints = 500.0
            )
            assertEquals("Backtest error for '${tpl.name}'", null, report.errorMessage)
            assertTrue("Equity curve should be populated for '${tpl.name}'", report.equityCurve.size >= 2)
        }
    }

    @Test
    fun sandbox_blocksDangerousImportsAndCalls_andAllowsMath() {
        val unsafeImport = """
            import os
            class BadBot(Bot):
                def on_bar(self, bar):
                    self.log("bad")
        """.trimIndent()
        val resImport = Mt5BotSandboxEngine.validate(unsafeImport)
        assertFalse("import os must be rejected", resImport.isValid)
        assertEquals(1, resImport.diagnostics.first().line)

        val unsafeOpen = """
            class BadOpenBot(Bot):
                def on_bar(self, bar):
                    f = open("/etc/passwd")
        """.trimIndent()
        val resOpen = Mt5BotSandboxEngine.validate(unsafeOpen)
        assertFalse("open() must be rejected", resOpen.isValid)
        assertEquals(3, resOpen.diagnostics.first().line)

        val safeMathBot = """
            import math
            class MathBot(Bot):
                def on_bar(self, bar):
                    val = math.sqrt(16)
                    self.log("sqrt=" + str(val))
        """.trimIndent()
        val resMath = Mt5BotSandboxEngine.validate(safeMathBot)
        assertTrue("import math should be allowed: ${resMath.summary}", resMath.isValid)

        val candles = buildSyntheticCandles(30)
        val lastCandle = candles.last()
        val exec = Mt5BotSandboxEngine.executeEvent(
            code = safeMathBot,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                tick = BotTickSnapshot(
                    symbol = "XAUUSD",
                    bid = lastCandle.close,
                    ask = lastCandle.close + 0.2,
                    last = lastCandle.close,
                    spreadPoints = 20.0,
                    timestampMs = lastCandle.timestampMs
                ),
                account = BotAccountSnapshot(
                    balance = 10_000.0,
                    equity = 10_000.0,
                    margin = 0.0,
                    freeMargin = 10_000.0,
                    floatingPnl = 0.0
                )
            )
        )
        assertTrue("Safe math bot should execute cleanly: ${exec.errorMessage}", exec.success)
        assertTrue(exec.logs.any { it.message.contains("sqrt=4") })
    }

    @Test
    fun sandbox_killsInfiniteLoopWithAutoStop() {
        val loopBot = """
            class LoopBot(Bot):
                def on_bar(self, bar):
                    while True:
                        x = 1 + 1
        """.trimIndent()
        val candles = buildSyntheticCandles(20)
        val exec = Mt5BotSandboxEngine.executeEvent(
            code = loopBot,
            event = BotLifecycleEvent.ON_BAR,
            context = BotExecutionContext(
                symbol = "XAUUSD",
                timeframe = "5m",
                candles = candles,
                tick = BotTickSnapshot(
                    symbol = "XAUUSD",
                    bid = 2000.0,
                    ask = 2000.2,
                    last = 2000.0,
                    spreadPoints = 20.0,
                    timestampMs = 1_700_000_000_000L
                ),
                account = BotAccountSnapshot()
            )
        )
        assertFalse("Infinite loop must fail", exec.success)
        assertTrue("Infinite loop must recommend auto-stop", exec.autoStopRecommended)
        assertTrue(
            "Error code should be INSTRUCTION_LIMIT or TIMEOUT_LIMIT, got ${exec.errorCode}: ${exec.errorMessage}",
            exec.errorCode == "INSTRUCTION_LIMIT" || exec.errorCode == "TIMEOUT_LIMIT"
        )
    }

    @Test
    fun mql5Converter_mapsCoreEaAndWarnsOnUnsupportedCalls() {
        val sampleMql5 = """
            input double LotSize = 0.05;
            input int FastPeriod = 20;
            input int SlowPeriod = 50;
            int OnInit() {
                Print("Init");
                return(INIT_SUCCEEDED);
            }
            void OnTick() {
                int ma = iMA(_Symbol, PERIOD_CURRENT, FastPeriod, 0, MODE_EMA, PRICE_CLOSE);
                WebRequest("GET", "https://example.com", "", 5000, post, res, headers);
                int f = FileOpen("log.txt", FILE_WRITE);
                trade.Buy(LotSize, _Symbol);
            }
            void OnDeinit(const int reason) {
                Print("Bye");
            }
        """.trimIndent()

        val result = Mql5ToBotConverter.convert(sampleMql5)
        assertTrue("Should warn about WebRequest", result.warnings.any { it.feature == "WebRequest" })
        assertTrue("Should warn about File I/O", result.warnings.any { it.feature == "File I/O" })
        assertTrue("Should map OnInit", result.mappedFeatures.any { it.contains("OnInit") })
        assertTrue("Should map OnTick", result.mappedFeatures.any { it.contains("OnTick") })

        val validation = Mt5BotSandboxEngine.validate(result.convertedCode)
        assertTrue("Converted MQL5 bot must compile cleanly: ${validation.summary}", validation.isValid)
    }
}
