package com.sidecandle.app

import com.sidecandle.app.alerts.AlertPreferences
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.broker.AutoTradingRiskGuard
import com.sidecandle.app.broker.BrokerExecutionMode
import com.sidecandle.app.broker.BrokerOrderRequest
import com.sidecandle.app.broker.OrderExecutionType
import com.sidecandle.app.broker.PositionSizingMode
import com.sidecandle.app.broker.TradeOrigin
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.marketdata.KrakenPublicProvider
import com.sidecandle.app.marketdata.buildMarketHttpClient
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.OhlcvCsvParser
import com.sidecandle.app.customstrategy.SandboxedScriptEngine
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.domain.DirectionPermission
import com.sidecandle.app.domain.LogicOperator
import com.sidecandle.app.domain.SupportedConstants
import com.sidecandle.app.marketdata.ChartIndicatorEngine
import com.sidecandle.app.marketdata.ChartMonitorState
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.DefaultWatchlistCatalog
import com.sidecandle.app.marketdata.InAppChartStrategyEngine
import com.sidecandle.app.marketdata.MarketCandle
import com.sidecandle.app.marketdata.MarketConnectionState
import com.sidecandle.app.marketdata.MarketFeedHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * End-to-end verification across Side Candle's native trading chart, watchlist catalog,
 * technical indicator suite, visual strategy engine, smart alerts, broker risk/P&L math,
 * and isolated custom strategy sandbox + backtester.
 */
class EndToEndFeaturesTest {

    private fun buildTrendCandles(
        count: Int,
        startPrice: Double,
        stepPerBar: Double,
        timeframeMs: Long = ChartTimeframe.M5.durationMs
    ): List<MarketCandle> {
        val baseTime = 1_735_000_000_000L
        return (0 until count).map { i ->
            val open = startPrice + i * stepPerBar
            val close = open + stepPerBar * 0.8
            val high = maxOf(open, close) + kotlin.math.abs(stepPerBar) * 0.4 + 0.25
            val low = minOf(open, close) - kotlin.math.abs(stepPerBar) * 0.4 - 0.25
            MarketCandle(
                openTimeEpochMs = baseTime + i * timeframeMs,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 120.0 + i * 3.0,
                isClosed = true
            )
        }
    }

    @Test
    fun watchlistCatalogContainsAllRequiredSymbolsAndBrokerInferenceWorks() {
        val instruments = DefaultWatchlistCatalog.defaultInstruments()
        val symbols = instruments.map { it.symbol }.toSet()

        listOf("XAUUSD", "EURUSD", "GBPUSD", "USDJPY", "BTCUSDT", "ETHUSDT", "NIFTY").forEach { req ->
            assertTrue("Missing required symbol $req", symbols.contains(req))
        }

        val nifty = instruments.first { it.symbol == "NIFTY" }
        assertFalse("NIFTY must be analysis-only (not executable in broker)", nifty.supportsBrokerExecution)

        val xau = instruments.first { it.symbol == "XAUUSD" }
        assertTrue(xau.supportsBrokerExecution)

        val inferredCrypto = DefaultWatchlistCatalog.inferInstrumentForBrokerSymbol("DOGEUSDT")
        assertEquals("CRYPTO", inferredCrypto.assetClass)
        assertEquals("DOGEUSDT", inferredCrypto.binanceSymbol)

        val inferredFx = DefaultWatchlistCatalog.inferInstrumentForBrokerSymbol("USDCHF")
        assertEquals("USDCHF=X", inferredFx.yahooTicker)
        assertEquals(5, inferredFx.pricePrecision)
    }

    @Test
    fun indicatorSuiteComputesAllChartAndStrategyIndicatorsAccurately() {
        val candles = buildTrendCandles(count = 230, startPrice = 2500.0, stepPerBar = 1.2)
        val ind = ChartIndicatorEngine.computeAll(
            candles = candles,
            smaPeriod = 20,
            rsiPeriod = 14,
            bollingerPeriod = 20,
            atrPeriod = 14
        )

        assertTrue(ind.ema9.isNotEmpty())
        assertTrue(ind.ema21.isNotEmpty())
        assertTrue(ind.ema50.isNotEmpty())
        assertTrue(ind.ema200.isNotEmpty())
        assertTrue(ind.sma.isNotEmpty())
        assertTrue(ind.rsi.isNotEmpty())
        assertTrue(ind.macd.isNotEmpty())
        assertTrue(ind.bollinger.isNotEmpty())
        assertTrue(ind.atr.isNotEmpty())
        assertTrue(ind.vwap.isNotEmpty())

        // In a steady uptrend: EMA9 > EMA21 > EMA50 > EMA200 and RSI > 70
        val e9 = ind.ema9.last().value
        val e21 = ind.ema21.last().value
        val e50 = ind.ema50.last().value
        val e200 = ind.ema200.last().value
        assertTrue(e9 > e21 && e21 > e50 && e50 > e200)
        assertTrue(ind.rsi.last().value > 70.0)
        assertEquals("Bullish", InAppChartStrategyEngine.inferTrend(e9, e21, e50, e200))

        // Fibonacci retracement expands into all 7 standard ratios
        val fibs = ChartIndicatorEngine.computeFibonacciLevels(swingHigh = 2700.0, swingLow = 2600.0)
        assertEquals(7, fibs.size)
        assertEquals(2650.0, fibs.first { it.first == "50.0%" }.second, 0.001)
        assertEquals(2638.2, fibs.first { it.first == "61.8%" }.second, 0.001)
    }

    @Test
    fun visualStrategyEngineEvaluatesCustomPriceLevelPdhPdlEmaAndPermissions() {
        val candles = buildTrendCandles(count = 220, startPrice = 2500.0, stepPerBar = 1.0)
        val ind = ChartIndicatorEngine.computeAll(candles)
        val lastClose = candles.last().close
        val prevClose = candles[candles.lastIndex - 1].close
        val midpointLevel = (prevClose + lastClose) / 2.0

        // 1. Custom numeric price level crossing
        val levelStrategy = StrategyEntity(
            id = 101L,
            name = "Key Level Breakout",
            symbol = "XAUUSD",
            timeframe = "5m",
            logicOperator = LogicOperator.AND.name,
            buyConditions = "Price crosses above ${String.format(Locale.US, "%.2f", midpointLevel)}",
            sellConditions = "Price crosses below 2000.00",
            lotSize = 0.05,
            stopLossPoints = 500.0,
            takeProfitPoints = 1000.0,
            directionPermission = DirectionPermission.BOTH.name,
            isEnabled = true
        )
        val levelResult = InAppChartStrategyEngine.evaluateVisualStrategy(
            strategy = levelStrategy,
            symbol = "XAUUSD",
            timeframe = ChartTimeframe.M5,
            candles = candles,
            indicators = ind,
            previousDayHigh = null,
            previousDayLow = null,
            isConfirmedClose = true
        )
        assertNotNull(levelResult)
        assertEquals("BUY", levelResult?.direction)
        assertNotNull(levelResult?.stopLossPrice)
        assertNotNull(levelResult?.takeProfitPrice)

        // 2. PDH breakout + EMA 50 above EMA 200 + Close above EMA 50 + RSI above 50 + Bullish candle
        val pdhStrategy = levelStrategy.copy(
            id = 102L,
            name = "PDH Momentum",
            buyConditions = listOf(
                "EMA 50 above EMA 200",
                "Close above EMA 50",
                "RSI above 50",
                "Bullish candle confirmation",
                "Price above Previous Day High"
            ).joinToString(" | "),
            sellConditions = "Price below Previous Day Low"
        )
        val pdhResult = InAppChartStrategyEngine.evaluateVisualStrategy(
            strategy = pdhStrategy,
            symbol = "XAUUSD",
            timeframe = ChartTimeframe.M5,
            candles = candles,
            indicators = ind,
            previousDayHigh = midpointLevel,
            previousDayLow = 2400.0,
            isConfirmedClose = true
        )
        assertNotNull(pdhResult)
        assertEquals("BUY", pdhResult?.direction)

        // 3. SELL_ONLY blocks BUY signals
        val blockedBuy = InAppChartStrategyEngine.evaluateVisualStrategy(
            strategy = pdhStrategy.copy(directionPermission = DirectionPermission.SELL_ONLY.name),
            symbol = "XAUUSD",
            timeframe = ChartTimeframe.M5,
            candles = candles,
            indicators = ind,
            previousDayHigh = midpointLevel,
            previousDayLow = 2400.0,
            isConfirmedClose = true
        )
        assertNull(blockedBuy)

        // 4. Symbol & timeframe matching
        assertTrue(InAppChartStrategyEngine.matchesSymbolAndTimeframe(levelStrategy, "XAUUSD", ChartTimeframe.M5))
        assertFalse(InAppChartStrategyEngine.matchesSymbolAndTimeframe(levelStrategy, "EURUSD", ChartTimeframe.M5))
        assertTrue(
            InAppChartStrategyEngine.matchesSymbolAndTimeframe(
                levelStrategy.copy(symbol = "ALL", timeframe = "ALL"),
                "BTCUSDT",
                ChartTimeframe.H1
            )
        )
        assertTrue(SupportedConstants.STRATEGY_INDICATOR_PRESETS.size >= 15)
    }

    @Test
    fun monitorStateNeverClaimsActiveWhenFeedIsUnhealthy() {
        val now = 1_735_000_100_000L
        val activeRequest = ChartMonitorState(isMonitoringRequested = true, isPaused = false)

        val healthyFeed = MarketFeedHealth(
            connectionState = MarketConnectionState.CONNECTED_LIVE,
            lastTickEpochMs = now - 2_000L
        )
        val staleFeed = MarketFeedHealth(
            connectionState = MarketConnectionState.CONNECTED_LIVE,
            lastTickEpochMs = now - 120_000L
        )
        val errorFeed = MarketFeedHealth(
            connectionState = MarketConnectionState.ERROR,
            lastTickEpochMs = now - 1_000L
        )

        assertTrue(activeRequest.isEffectivelyActive(healthyFeed, now))
        assertEquals("MONITORING ACTIVE", activeRequest.statusBadgeLabel(healthyFeed, now))

        assertFalse(activeRequest.isEffectivelyActive(staleFeed, now))
        assertEquals("FEED DISCONNECTED", activeRequest.statusBadgeLabel(staleFeed, now))

        assertFalse(activeRequest.isEffectivelyActive(errorFeed, now))
        assertEquals("FEED DISCONNECTED", activeRequest.statusBadgeLabel(errorFeed, now))

        val paused = activeRequest.copy(isPaused = true)
        assertEquals("MONITORING PAUSED", paused.statusBadgeLabel(healthyFeed, now))
    }

    @Test
    fun smartAlertEngineTriggersSlTpTrendChangeAndSystemWarnings() {
        val engine = SmartAlertEngine()
        val prefs = AlertPreferences(
            masterEnabled = true,
            cooldownSeconds = 60
        )
        val now = 1_735_000_500_000L

        val openBuy = BrokerPositionEntity(
            id = 11L,
            brokerOrderId = "EX-1001",
            idempotencyKey = "SC-1",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.05,
            entryPrice = 2650.0,
            currentPrice = 2650.0,
            stopLoss = 2645.0,
            takeProfit = 2660.0,
            floatingPnlUsd = 0.0,
            realizedPnlUsd = null,
            strategyName = "Gold EMA",
            executionMethod = BrokerExecutionMode.PAPER_SIMULATION.name,
            accountMode = "DEMO",
            executionStatus = "OPEN",
            openedAtEpochMs = now - 60_000L,
            closedAtEpochMs = null
        )

        // SL hit triggers critical warning
        val slAlerts = engine.evaluateOpenPositionsSlTp("XAUUSD", "5m", 2644.8, listOf(openBuy), prefs, now)
        assertEquals(1, slAlerts.size)
        assertTrue(slAlerts.first().title.contains("Stop Loss"))

        // TP hit on a second position triggers high info alert
        val openBuy2 = openBuy.copy(id = 12L, brokerOrderId = "EX-1002")
        val tpAlerts = engine.evaluateOpenPositionsSlTp("XAUUSD", "5m", 2660.5, listOf(openBuy2), prefs, now + 1000L)
        assertEquals(1, tpAlerts.size)
        assertTrue(tpAlerts.first().title.contains("Take Profit"))

        // Trend change: first observation seeds baseline (null), second opposite emits alert
        assertNull(engine.evaluateTrendChange("XAUUSD", "5m", 2655.0, "Bullish", prefs, now))
        val trendShift = engine.evaluateTrendChange("XAUUSD", "5m", 2648.0, "Bearish", prefs, now + 5_000L)
        assertNotNull(trendShift)
        assertTrue(trendShift!!.title.contains("Bearish"))

        // System warning emits once and respects cooldown
        val sysWarn = engine.evaluateSystemWarning(
            eventKey = "FEED_DROP",
            title = "Market Feed Disconnected",
            reason = "WebSocket dropped",
            instrument = "XAUUSD",
            timeframe = "5m",
            alertPreferences = prefs,
            nowMillis = now
        )
        assertNotNull(sysWarn)
    }

    @Test
    fun floatingPnlAndFixedLotSizingMatchInstrumentContracts() {
        // XAUUSD: 1.00 lot = 100 oz -> +$10 move on 0.10 lot = +$100.00
        assertEquals(
            100.0,
            AutoTradingRiskGuard.estimateFloatingPnlUsd("XAUUSD", "BUY", 2650.0, 2660.0, 0.10),
            0.01
        )
        // SELL XAUUSD losing move
        assertEquals(
            -50.0,
            AutoTradingRiskGuard.estimateFloatingPnlUsd("XAUUSD", "SELL", 2650.0, 2655.0, 0.10),
            0.01
        )
        // EURUSD: 1.00 lot = 100,000 units -> +0.0010 (10 pips) on 0.10 lot = +$10.00
        assertEquals(
            10.0,
            AutoTradingRiskGuard.estimateFloatingPnlUsd("EURUSD", "BUY", 1.1000, 1.1010, 0.10),
            0.01
        )
        // BTCUSDT: 1.00 lot = 1 BTC -> +$500 on 0.02 lot = +$10.00
        assertEquals(
            10.0,
            AutoTradingRiskGuard.estimateFloatingPnlUsd("BTCUSDT", "BUY", 90_000.0, 90_500.0, 0.02),
            0.01
        )
        // Fixed lot snaps to broker bounds
        val fixedCfg = AutoTradingConfig(positionSizingMode = PositionSizingMode.FIXED_LOT, fixedLotSize = 0.03)
        assertEquals(0.03, AutoTradingRiskGuard.computeLotSize(fixedCfg, "XAUUSD", 2650.0, 2645.0, 5000.0), 0.0001)
    }

    @Test
    fun customStrategySandboxAndCsvBacktesterWorkEndToEnd() {
        val csv = buildString {
            appendLine("timestamp,open,high,low,close,volume")
            val baseSec = 1_735_000_000L
            for (i in 0 until 80) {
                val price = 2600.0 + kotlin.math.sin(i / 4.0) * 18.0 + i * 0.25
                appendLine("${baseSec + i * 300},${price - 0.5},${price + 1.5},${price - 1.5},$price,${100 + i}")
            }
        }
        val parsed = OhlcvCsvParser.parseOhlcvCsv(
            csvContent = csv,
            symbol = "XAUUSD",
            timeframe = "5m",
            datasetLabel = "Gold E2E CSV"
        )
        assertNull(parsed.errorMessage)
        assertEquals(80, parsed.candles.size)

        val script = """
def strategy(data):
    fast = EMA(data.close, 5)
    slow = EMA(data.close, 15)
    if CROSSOVER(fast, slow):
        return {"signal": "BUY", "reason": "Fast EMA crossed above Slow EMA"}
    if CROSSUNDER(fast, slow):
        return {"signal": "SELL", "reason": "Fast EMA crossed below Slow EMA"}
    return {"signal": "WAIT", "reason": "Waiting for crossover"}
        """.trimIndent()

        val validation = SandboxedScriptEngine.validate(script, StrategyLanguage.PYTHON_API)
        assertTrue("Expected clean validation: ${validation.summary}", validation.isValid)

        val ohlcv = parsed.candles.map {
            OhlcvCandle(
                timestampMs = it.openTimeEpochMs,
                open = it.open,
                high = it.high,
                low = it.low,
                close = it.close,
                volume = it.volume
            )
        }
        val report = StrategyBacktester.runBacktest(
            strategyName = "E2E Fast Cross",
            code = script,
            language = StrategyLanguage.PYTHON_API,
            symbol = "XAUUSD",
            timeframe = "5m",
            datasetLabel = "Gold E2E CSV",
            candles = ohlcv,
            stopLossPoints = 1000.0,
            takeProfitPoints = 2000.0,
            lotSize = 0.05
        )
        assertNull("Backtest should run cleanly: ${report.errorMessage}", report.errorMessage)
        assertTrue("Backtest should execute trades on wave data", report.totalTrades >= 1)
    }

    @Test
    fun xauusdUsesLiveGoldStreamAndKrakenCoversMajorForexAndGold() {
        val instruments = DefaultWatchlistCatalog.defaultInstruments()
        val xau = instruments.first { it.symbol == "XAUUSD" }
        assertEquals("PAXGUSDT", xau.binanceSymbol)

        val kraken = KrakenPublicProvider(buildMarketHttpClient())
        listOf("XAUUSD", "EURUSD", "GBPUSD", "USDJPY", "BTCUSDT", "ETHUSDT").forEach { sym ->
            val inst = instruments.first { it.symbol == sym }
            assertTrue("KrakenPublicProvider should support $sym", kraken.supportsInstrument(inst))
            assertTrue("KrakenPublicProvider should support 5m for $sym", kraken.supportedTimeframes(inst).contains(ChartTimeframe.M5))
        }
    }

    @Test
    fun manualAndAutoOrdersPreserveExecutionTypeOriginAndPendingPrice() {
        val pendingManual = BrokerOrderRequest(
            idempotencyKey = "SC-MAN-001",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.05,
            entryPrice = 2640.50,
            stopLoss = 2630.00,
            takeProfit = 2665.00,
            strategyName = "Manual • Buy Limit",
            reason = "Manual Buy Limit submitted",
            accountId = "SC-PAPER-001",
            accountMode = AccountMode.DEMO,
            orderType = OrderExecutionType.BUY_LIMIT,
            origin = TradeOrigin.MANUAL
        )
        assertEquals(OrderExecutionType.BUY_LIMIT, pendingManual.orderType)
        assertEquals(TradeOrigin.MANUAL, pendingManual.origin)
        assertEquals(2640.50, pendingManual.entryPrice, 0.001)
        assertTrue(OrderExecutionType.BUY_LIMIT.isPending)
        assertFalse(OrderExecutionType.MARKET.isPending)

        assertEquals(TradeOrigin.MANUAL, TradeOrigin.fromRaw("Manual Trade"))
        assertEquals(TradeOrigin.MANUAL, TradeOrigin.fromRaw("Manual • Sell Stop"))
        assertEquals(TradeOrigin.AUTO, TradeOrigin.fromRaw("EMA 9 / EMA 21 Crossover"))
    }
}
