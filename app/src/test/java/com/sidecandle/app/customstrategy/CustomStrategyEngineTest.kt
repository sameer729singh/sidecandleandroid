package com.sidecandle.app.customstrategy

import com.sidecandle.app.db.CustomStrategyEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class CustomStrategyEngineTest {

    private fun buildTrendCandles(
        count: Int,
        startPrice: Double,
        stepPerBar: Double,
        baseTimeMs: Long = 1_700_000_000_000L
    ): List<OhlcvCandle> {
        return List(count) { idx ->
            val open = startPrice + idx * stepPerBar
            val close = open + stepPerBar
            val high = maxOf(open, close) + 1.5
            val low = minOf(open, close) - 1.5
            OhlcvCandle(
                timestampMs = baseTimeMs + idx * 300_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 100.0 + idx
            )
        }
    }

    private fun buildWaveCandles(
        count: Int,
        basePrice: Double = 2400.0,
        amplitude: Double = 35.0,
        baseTimeMs: Long = 1_700_000_000_000L
    ): List<OhlcvCandle> {
        val out = ArrayList<OhlcvCandle>(count)
        var prevClose = basePrice
        for (i in 0 until count) {
            val targetClose = basePrice + sin(i * 0.14) * amplitude + (i * 0.15)
            val open = prevClose
            val close = targetClose
            val high = maxOf(open, close) + 2.5
            val low = minOf(open, close) - 2.5
            out += OhlcvCandle(
                timestampMs = baseTimeMs + i * 300_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 250.0 + (i % 15) * 20.0
            )
            prevClose = close
        }
        return out
    }

    @Test
    fun promptExampleEmaCrossoverProducesBuySellAndWait() {
        val promptCode = """
def strategy(data):

    ema50 = EMA(data.close, 50)
    ema200 = EMA(data.close, 200)

    if ema50[-1] > ema200[-1]:
        return {
            "signal": "BUY",
            "reason": "EMA 50 crossed above EMA 200"
        }

    if ema50[-1] < ema200[-1]:
        return {
            "signal": "SELL",
            "reason": "EMA 50 crossed below EMA 200"
        }

    return {
        "signal": "WAIT",
        "reason": "No trading condition detected"
    }
        """.trimIndent()

        val validation = SandboxedScriptEngine.validate(promptCode, StrategyLanguage.PYTHON_API)
        assertTrue("Prompt example must compile cleanly: ${validation.summary}", validation.isValid)

        val uptrend = buildTrendCandles(count = 240, startPrice = 2000.0, stepPerBar = 1.2)
        val buyResult = SandboxedScriptEngine.executeSingleBar(
            code = promptCode,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            candles = uptrend
        )
        assertTrue("Uptrend execution should succeed: ${buyResult.errorMessage}", buyResult.success)
        assertEquals("BUY", buyResult.output?.signal)
        assertTrue(buyResult.output?.reason?.contains("EMA 50") == true)

        val downtrend = buildTrendCandles(count = 240, startPrice = 2600.0, stepPerBar = -1.2)
        val sellResult = SandboxedScriptEngine.executeSingleBar(
            code = promptCode,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            candles = downtrend
        )
        assertTrue("Downtrend execution should succeed: ${sellResult.errorMessage}", sellResult.success)
        assertEquals("SELL", sellResult.output?.signal)

        val flat = buildTrendCandles(count = 240, startPrice = 2350.0, stepPerBar = 0.0)
        val waitResult = SandboxedScriptEngine.executeSingleBar(
            code = promptCode,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            candles = flat
        )
        assertTrue("Flat execution should succeed: ${waitResult.errorMessage}", waitResult.success)
        assertEquals("WAIT", waitResult.output?.signal)
    }

    @Test
    fun allEightBuiltInTemplatesValidateAndExecuteCleanly() {
        assertEquals("Expected 12 ready-made templates (4 MT5 Bot + 8 Strategy API)", 12, CustomStrategyTemplates.ALL.size)
        val candles = buildWaveCandles(count = 260)

        for (template in CustomStrategyTemplates.ALL) {
            val validation = SandboxedScriptEngine.validate(template.code, template.language)
            assertTrue(
                "Template '${template.name}' failed validation: ${validation.summary} ${validation.diagnostics}",
                validation.isValid
            )
            if (template.language == StrategyLanguage.PYTHON_MT5_BOT) {
                val baseCtx = BotExecutionContext(
                    symbol = template.recommendedInstruments.firstOrNull() ?: "XAUUSD",
                    timeframe = template.recommendedTimeframe,
                    candles = candles
                )
                val initExec = Mt5BotSandboxEngine.executeEvent(
                    code = template.code,
                    event = BotLifecycleEvent.ON_INIT,
                    context = baseCtx
                )
                assertTrue(
                    "MT5 Bot template '${template.name}' failed on_init: ${initExec.errorMessage}",
                    initExec.success
                )
                val exec = Mt5BotSandboxEngine.executeEvent(
                    code = template.code,
                    event = BotLifecycleEvent.ON_BAR,
                    context = baseCtx.copy(
                        stateMap = initExec.updatedStateMap,
                        paramsMap = initExec.updatedParamsMap
                    )
                )
                assertTrue(
                    "MT5 Bot template '${template.name}' failed on_bar: ${exec.errorMessage}",
                    exec.success
                )
            } else {
                val exec = SandboxedScriptEngine.executeSingleBar(
                    code = template.code,
                    language = template.language,
                    symbol = template.recommendedInstruments.firstOrNull() ?: "XAUUSD",
                    timeframe = template.recommendedTimeframe,
                    candles = candles
                )
                assertTrue(
                    "Template '${template.name}' failed execution: ${exec.errorMessage}",
                    exec.success
                )
                val signal = exec.output?.signal
                assertTrue(
                    "Template '${template.name}' returned invalid signal: $signal",
                    signal in setOf("BUY", "SELL", "WAIT")
                )
                assertFalse(
                    "Template '${template.name}' must provide a human-readable reason",
                    exec.output?.reason.isNullOrBlank()
                )
            }
        }
    }

    @Test
    fun pineScriptValidSubsetTranslatesAndExecutes() {
        val pineCode = """
//@version=5
strategy("Pine EMA Cross", overlay=true)
fast = ta.ema(close, 9)
slow = ta.ema(close, 21)
longCondition = fast > slow
shortCondition = fast < slow
if (longCondition)
    strategy.entry("Long", strategy.long)
if (shortCondition)
    strategy.entry("Short", strategy.short)
        """.trimIndent()

        val validation = SandboxedScriptEngine.validate(pineCode, StrategyLanguage.PINE_COMPAT)
        assertTrue("Supported Pine v5 script must validate: ${validation.summary} ${validation.diagnostics}", validation.isValid)

        val uptrend = buildTrendCandles(count = 80, startPrice = 100.0, stepPerBar = 1.0)
        val exec = SandboxedScriptEngine.executeSingleBar(
            code = pineCode,
            language = StrategyLanguage.PINE_COMPAT,
            symbol = "EURUSD",
            timeframe = "15m",
            candles = uptrend
        )
        assertTrue("Pine execution should succeed: ${exec.errorMessage}", exec.success)
        assertEquals("BUY", exec.output?.signal)
    }

    @Test
    fun pineScriptUnsupportedFeaturesAreExplicitlyReportedNotSilentlyAltered() {
        val unsupportedPine = """
//@version=5
strategy("Unsupported Pine", overlay=true)
htfClose = request.security(syminfo.tickerid, "60", close)
varip int tickCounter = 0
m = matrix.new<float>(2, 2, 0.0)
if close > htfClose
    strategy.entry("Long", strategy.long)
        """.trimIndent()

        val validation = SandboxedScriptEngine.validate(unsupportedPine, StrategyLanguage.PINE_COMPAT)
        assertFalse("Unsupported Pine features must NOT validate silently", validation.isValid)
        val errorDiagnostics = validation.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }
        assertTrue("Expected at least 3 explicit Pine errors, got ${errorDiagnostics.size}", errorDiagnostics.size >= 3)
        assertTrue(errorDiagnostics.any { it.message.contains("request.security", ignoreCase = true) && it.line == 3 })
        assertTrue(errorDiagnostics.any { it.message.contains("varip", ignoreCase = true) && it.line == 4 })
        assertTrue(errorDiagnostics.any { it.message.contains("matrix", ignoreCase = true) && it.line == 5 })
    }

    @Test
    fun sandboxBlocksUnauthorizedSystemFileAndNetworkAccess() {
        val maliciousScripts = listOf(
            "import os\ndef strategy(data):\n    return {'signal': 'WAIT', 'reason': 'x'}",
            "def strategy(data):\n    f = open('/etc/passwd')\n    return {'signal': 'WAIT', 'reason': 'x'}",
            "def strategy(data):\n    x = java.lang.Runtime.getRuntime()\n    return {'signal': 'WAIT', 'reason': 'x'}"
        )

        for (script in maliciousScripts) {
            val validation = SandboxedScriptEngine.validate(script, StrategyLanguage.PYTHON_API)
            assertFalse("Malicious script must be rejected: $script", validation.isValid)
            assertTrue(
                "Expected SECURITY_BLOCK diagnostic",
                validation.diagnostics.any { it.code == "SECURITY_BLOCK" }
            )
        }
    }

    @Test
    fun sandboxAbortsInfiniteLoopsAndDeepRecursionWithAutoStop() {
        val infiniteLoop = """
def strategy(data):
    x = 0
    while True:
        x = x + 1
    return {"signal": "WAIT", "reason": "unreachable"}
        """.trimIndent()

        val candles = buildTrendCandles(count = 30, startPrice = 2400.0, stepPerBar = 0.5)
        val loopRes = SandboxedScriptEngine.executeSingleBar(
            code = infiniteLoop,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            candles = candles,
            limits = SandboxExecutionLimits(maxInstructions = 2_000, timeoutMs = 1_000L)
        )
        assertFalse("Infinite loop must fail cleanly", loopRes.success)
        assertTrue("Infinite loop should recommend auto-stop", loopRes.autoStopRecommended)
        assertEquals("INSTRUCTION_LIMIT", loopRes.errorCode)

        val deepRecursion = """
def boom(n):
    return boom(n + 1)

def strategy(data):
    boom(1)
    return {"signal": "WAIT", "reason": "unreachable"}
        """.trimIndent()

        val recRes = SandboxedScriptEngine.executeSingleBar(
            code = deepRecursion,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            candles = candles,
            limits = SandboxExecutionLimits(maxRecursionDepth = 8)
        )
        assertFalse("Deep recursion must fail cleanly", recRes.success)
        assertTrue("Deep recursion should recommend auto-stop", recRes.autoStopRecommended)
        assertEquals("RECURSION_LIMIT", recRes.errorCode)
    }

    @Test
    fun ohlcvCsvParserAndStrategyExportImportRoundTripWorkCorrectly() {
        val csv = """
            time,open,high,low,close,volume
            1700000000,2400.0,2405.0,2398.0,2403.5,120
            2025-01-15T10:05:00Z,2403.5,2410.0,2402.0,2409.0,185
            bad_row,not_a_num,x,y,z,0
            1700000600,2409.0,2412.0,2407.0,2411.5,210
        """.trimIndent()

        val parsed = OhlcvCsvParser.parseOhlcvCsv(
            csvContent = csv,
            symbol = "XAUUSD",
            timeframe = "5m",
            datasetLabel = "Gold Test CSV"
        )
        assertNull("Valid CSV should not return error", parsed.errorMessage)
        assertEquals(3, parsed.candles.size)
        assertEquals(1, parsed.skippedRows)
        assertEquals("XAUUSD", parsed.candles.first().symbol)
        assertEquals("CSV_IMPORT", parsed.candles.first().source)

        val strategy = CustomStrategyEntity(
            id = 42L,
            name = "Gold Momentum Pro",
            description = "Custom EMA + RSI filter",
            language = StrategyLanguage.PYTHON_API.name,
            instrumentsCsv = "XAUUSD,EURUSD",
            timeframe = "15m",
            code = "def strategy(data):\n    return {\"signal\": \"WAIT\", \"reason\": \"ok\"}"
        )
        val exported = OhlcvCsvParser.exportStrategyText(strategy)
        val reimported = OhlcvCsvParser.importStrategyText(exported, "fallback.scstrat")
        assertEquals("Gold Momentum Pro", reimported.name)
        assertEquals("Custom EMA + RSI filter", reimported.description)
        assertEquals(StrategyLanguage.PYTHON_API, reimported.language)
        assertEquals("XAUUSD,EURUSD", reimported.instrumentsCsv)
        assertEquals("15m", reimported.timeframe)
        assertEquals(strategy.code, reimported.code)
    }

    @Test
    fun historicalBacktesterComputesDeterministicTradesMetricsAndEquityCurve() {
        val fastCrossStrategy = """
def strategy(data):
    fast = EMA(data.close, 5)
    slow = EMA(data.close, 15)
    if CROSSOVER(fast, slow):
        return {"signal": "BUY", "reason": "Fast EMA crossed above Slow EMA"}
    if CROSSUNDER(fast, slow):
        return {"signal": "SELL", "reason": "Fast EMA crossed below Slow EMA"}
    return {"signal": "WAIT", "reason": "Holding"}
        """.trimIndent()

        val waveCandles = buildWaveCandles(count = 160, basePrice = 2400.0, amplitude = 40.0)
        val report = StrategyBacktester.runBacktest(
            strategyName = "Fast Wave Cross",
            code = fastCrossStrategy,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            datasetLabel = "Wave CSV",
            candles = waveCandles,
            stopLossPoints = 1500.0,
            takeProfitPoints = 3000.0,
            lotSize = 0.05
        )

        assertNull("Backtest should succeed without errors: ${report.errorMessage}", report.errorMessage)
        assertTrue("Expected at least 2 simulated trades on oscillating wave, got ${report.totalTrades}", report.totalTrades >= 2)
        assertEquals(report.totalTrades, report.winningTrades + report.losingTrades)
        assertTrue("Win rate should be in 0..100", report.winRatePercent in 0.0..100.0)
        assertTrue("Max drawdown should be >= 0", report.maxDrawdownPercent >= 0.0)
        assertTrue("Equity curve should have multiple points", report.equityCurve.size >= 2)
        assertNotNull(report.trades.firstOrNull()?.reason)
        assertTrue(report.trades.any { it.direction == "BUY" })
        assertTrue(report.trades.any { it.direction == "SELL" })
    }
}
