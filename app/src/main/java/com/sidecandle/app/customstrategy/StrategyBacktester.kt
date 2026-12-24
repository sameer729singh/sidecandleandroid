package com.sidecandle.app.customstrategy

import com.sidecandle.app.alerts.SmartAlertEngine
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure-JVM deterministic historical backtesting engine.
 * Evaluates user-coded strategies bar-by-bar inside [SandboxedScriptEngine] with strict
 * instruction and timeout limits, computing BUY/SELL signal history, win rate, total trades,
 * net P/L, profit factor, max drawdown, and equity curve.
 */
object StrategyBacktester {

    private const val INITIAL_EQUITY = 10_000.0
    private const val MAX_BACKTEST_BARS = 1_500

    private data class OpenSimPosition(
        val barIndex: Int,
        val entryTimeMs: Long,
        val direction: String,
        val entryPrice: Double,
        val stopLoss: Double?,
        val takeProfit: Double?,
        val reason: String
    )

    fun runBacktest(
        strategyName: String,
        code: String,
        language: StrategyLanguage,
        symbol: String,
        timeframe: String,
        datasetLabel: String,
        candles: List<OhlcvCandle>,
        stopLossPoints: Double = 250.0,
        takeProfitPoints: Double = 500.0,
        lotSize: Double = 0.01,
        limits: SandboxExecutionLimits = SandboxExecutionLimits(
            maxInstructions = 40_000,
            timeoutMs = 1_200L
        )
    ): BacktestResult {
        if (candles.size < 5) {
            return BacktestResult(
                strategyName = strategyName,
                symbol = symbol,
                timeframe = timeframe,
                datasetLabel = datasetLabel,
                barsEvaluated = candles.size,
                totalTrades = 0,
                winningTrades = 0,
                losingTrades = 0,
                winRatePercent = 0.0,
                netProfitLoss = 0.0,
                maxDrawdownPercent = 0.0,
                profitFactor = 0.0,
                trades = emptyList(),
                equityCurve = listOf(INITIAL_EQUITY),
                errorMessage = "At least 5 historical OHLCV candles are required to run a backtest (found ${candles.size})."
            )
        }

        if (language == StrategyLanguage.PYTHON_MT5_BOT) {
            return runMt5BotBacktest(
                strategyName = strategyName,
                code = code,
                symbol = symbol,
                timeframe = timeframe,
                datasetLabel = datasetLabel,
                candles = candles,
                stopLossPoints = stopLossPoints,
                takeProfitPoints = takeProfitPoints,
                defaultLotSize = lotSize,
                limits = limits
            )
        }

        val (validation, compiledProgram) = SandboxedScriptEngine.compileProgram(code, language)
        if (!validation.isValid || compiledProgram == null) {
            return BacktestResult(
                strategyName = strategyName,
                symbol = symbol,
                timeframe = timeframe,
                datasetLabel = datasetLabel,
                barsEvaluated = 0,
                totalTrades = 0,
                winningTrades = 0,
                losingTrades = 0,
                winRatePercent = 0.0,
                netProfitLoss = 0.0,
                maxDrawdownPercent = 0.0,
                profitFactor = 0.0,
                trades = emptyList(),
                equityCurve = listOf(INITIAL_EQUITY),
                errorMessage = "Compilation failed: ${validation.summary}"
            )
        }

        val warnings = validation.diagnostics
            .filter { it.severity == DiagnosticSeverity.WARNING }
            .map { "Line ${it.line}: ${it.message}" }
            .toMutableList()

        val workingCandles = if (candles.size > MAX_BACKTEST_BARS) {
            warnings += "Trimmed dataset to latest $MAX_BACKTEST_BARS bars to stay within mobile sandbox budget."
            candles.takeLast(MAX_BACKTEST_BARS)
        } else {
            candles
        }

        val trades = mutableListOf<BacktestTradeRecord>()
        val equityCurve = mutableListOf(INITIAL_EQUITY)
        var equity = INITIAL_EQUITY
        var peakEquity = INITIAL_EQUITY
        var maxDrawdownPct = 0.0
        var openPos: OpenSimPosition? = null

        val pointSize = SmartAlertEngine.inferPointSize(symbol, workingCandles.first().close)
        val unitMultiplier = computePnlMultiplier(symbol, lotSize)
        val warmupBars = minOf(20, (workingCandles.size / 4).coerceAtLeast(3))

        for (i in warmupBars until workingCandles.size) {
            val bar = workingCandles[i]

            // 1. Check SL / TP hit on current bar for open position
            openPos?.let { pos ->
                val hitResult = checkSlTpHit(pos, bar)
                if (hitResult != null) {
                    val (exitPrice, exitReason) = hitResult
                    val pnl = computeTradePnl(pos.direction, pos.entryPrice, exitPrice, unitMultiplier)
                    equity += pnl
                    peakEquity = max(peakEquity, equity)
                    val dd = if (peakEquity > 0.0) ((peakEquity - equity) / peakEquity) * 100.0 else 0.0
                    maxDrawdownPct = max(maxDrawdownPct, dd)
                    trades += BacktestTradeRecord(
                        barIndex = pos.barIndex,
                        entryTimeMs = pos.entryTimeMs,
                        exitTimeMs = bar.timestampMs,
                        direction = pos.direction,
                        entryPrice = pos.entryPrice,
                        exitPrice = exitPrice,
                        profitLoss = pnl,
                        reason = pos.reason,
                        exitReason = exitReason
                    )
                    equityCurve += equity
                    openPos = null
                }
            }

            // 2. Evaluate strategy on candles[0..i]
            val slice = workingCandles.subList(0, i + 1)
            val exec = SandboxedScriptEngine.executeCompiledProgram(
                program = compiledProgram,
                symbol = symbol,
                timeframe = timeframe,
                candles = slice,
                limits = limits
            )
            if (!exec.success || exec.output == null) {
                return BacktestResult(
                    strategyName = strategyName,
                    symbol = symbol,
                    timeframe = timeframe,
                    datasetLabel = datasetLabel,
                    barsEvaluated = i - warmupBars + 1,
                    totalTrades = trades.size,
                    winningTrades = trades.count { it.profitLoss > 0.0 },
                    losingTrades = trades.count { it.profitLoss <= 0.0 },
                    winRatePercent = if (trades.isEmpty()) 0.0 else (trades.count { it.profitLoss > 0.0 } * 100.0 / trades.size),
                    netProfitLoss = equity - INITIAL_EQUITY,
                    maxDrawdownPercent = maxDrawdownPct,
                    profitFactor = computeProfitFactor(trades),
                    trades = trades,
                    equityCurve = equityCurve,
                    warnings = warnings,
                    errorMessage = "Backtest aborted on bar #$i: ${exec.errorMessage ?: "Sandbox execution error"}"
                )
            }

            val signal = exec.output.signal
            if (signal == "BUY" || signal == "SELL") {
                // Close opposite open trade first
                openPos?.let { existing ->
                    if (existing.direction != signal) {
                        val pnl = computeTradePnl(existing.direction, existing.entryPrice, bar.close, unitMultiplier)
                        equity += pnl
                        peakEquity = max(peakEquity, equity)
                        val dd = if (peakEquity > 0.0) ((peakEquity - equity) / peakEquity) * 100.0 else 0.0
                        maxDrawdownPct = max(maxDrawdownPct, dd)
                        trades += BacktestTradeRecord(
                            barIndex = existing.barIndex,
                            entryTimeMs = existing.entryTimeMs,
                            exitTimeMs = bar.timestampMs,
                            direction = existing.direction,
                            entryPrice = existing.entryPrice,
                            exitPrice = bar.close,
                            profitLoss = pnl,
                            reason = existing.reason,
                            exitReason = "Opposite $signal signal"
                        )
                        equityCurve += equity
                        openPos = null
                    }
                }

                // Open new position if flat
                if (openPos == null) {
                    val (cfgSl, cfgTp) = SmartAlertEngine.calculateConfiguredLevels(
                        symbol = symbol,
                        direction = signal,
                        entryPrice = bar.close,
                        stopLossPoints = stopLossPoints,
                        takeProfitPoints = takeProfitPoints
                    )
                    val sl = exec.output.suggestedStopLoss ?: cfgSl ?: computeDefaultSl(signal, bar.close, pointSize)
                    val tp = exec.output.suggestedTakeProfit ?: cfgTp ?: computeDefaultTp(signal, bar.close, pointSize)
                    openPos = OpenSimPosition(
                        barIndex = i,
                        entryTimeMs = bar.timestampMs,
                        direction = signal,
                        entryPrice = bar.close,
                        stopLoss = sl,
                        takeProfit = tp,
                        reason = exec.output.reason
                    )
                }
            }
        }

        // Close any still-open simulated trade at final bar close for complete P/L accounting
        openPos?.let { pos ->
            val lastBar = workingCandles.last()
            val pnl = computeTradePnl(pos.direction, pos.entryPrice, lastBar.close, unitMultiplier)
            equity += pnl
            peakEquity = max(peakEquity, equity)
            val dd = if (peakEquity > 0.0) ((peakEquity - equity) / peakEquity) * 100.0 else 0.0
            maxDrawdownPct = max(maxDrawdownPct, dd)
            trades += BacktestTradeRecord(
                barIndex = pos.barIndex,
                entryTimeMs = pos.entryTimeMs,
                exitTimeMs = lastBar.timestampMs,
                direction = pos.direction,
                entryPrice = pos.entryPrice,
                exitPrice = lastBar.close,
                profitLoss = pnl,
                reason = pos.reason,
                exitReason = "End of dataset close"
            )
            equityCurve += equity
        }

        val wins = trades.count { it.profitLoss > 0.0 }
        val losses = trades.size - wins
        val winRate = if (trades.isEmpty()) 0.0 else (wins * 100.0) / trades.size

        return BacktestResult(
            strategyName = strategyName,
            symbol = symbol,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            barsEvaluated = (workingCandles.size - warmupBars).coerceAtLeast(0),
            totalTrades = trades.size,
            winningTrades = wins,
            losingTrades = losses,
            winRatePercent = winRate,
            netProfitLoss = equity - INITIAL_EQUITY,
            maxDrawdownPercent = maxDrawdownPct,
            profitFactor = computeProfitFactor(trades),
            trades = trades,
            equityCurve = equityCurve,
            warnings = warnings
        )
    }

    private fun checkSlTpHit(pos: OpenSimPosition, bar: OhlcvCandle): Pair<Double, String>? {
        return if (pos.direction == "BUY") {
            val slHit = pos.stopLoss != null && bar.low <= pos.stopLoss
            val tpHit = pos.takeProfit != null && bar.high >= pos.takeProfit
            when {
                slHit && pos.stopLoss != null -> pos.stopLoss to "Stop Loss hit"
                tpHit && pos.takeProfit != null -> pos.takeProfit to "Take Profit hit"
                else -> null
            }
        } else {
            val slHit = pos.stopLoss != null && bar.high >= pos.stopLoss
            val tpHit = pos.takeProfit != null && bar.low <= pos.takeProfit
            when {
                slHit && pos.stopLoss != null -> pos.stopLoss to "Stop Loss hit"
                tpHit && pos.takeProfit != null -> pos.takeProfit to "Take Profit hit"
                else -> null
            }
        }
    }

    private fun computeDefaultSl(direction: String, price: Double, pointSize: Double): Double {
        val dist = max(price * 0.004, pointSize * 100.0)
        return if (direction == "BUY") price - dist else price + dist
    }

    private fun computeDefaultTp(direction: String, price: Double, pointSize: Double): Double {
        val dist = max(price * 0.008, pointSize * 200.0)
        return if (direction == "BUY") price + dist else price - dist
    }

    fun computeTradePnl(direction: String, entryPrice: Double, exitPrice: Double, multiplier: Double): Double {
        val delta = if (direction.equals("BUY", ignoreCase = true)) {
            exitPrice - entryPrice
        } else {
            entryPrice - exitPrice
        }
        return delta * multiplier
    }

    fun computePnlMultiplier(symbol: String, lotSize: Double): Double {
        val norm = symbol.uppercase().replace("/", "")
        val safeLot = lotSize.coerceIn(0.01, 100.0)
        return when {
            norm.startsWith("XAU") || norm.startsWith("GOLD") -> safeLot * 100.0 // 1 lot = 100 oz
            norm.startsWith("BTC") || norm.startsWith("ETH") -> safeLot * 1.0
            norm.endsWith("JPY") -> safeLot * 1_000.0
            else -> safeLot * 10_000.0 // standard FX mini scaling
        }
    }

    private fun computeProfitFactor(trades: List<BacktestTradeRecord>): Double {
        val grossProfit = trades.filter { it.profitLoss > 0.0 }.sumOf { it.profitLoss }
        val grossLoss = abs(trades.filter { it.profitLoss < 0.0 }.sumOf { it.profitLoss })
        return when {
            grossProfit == 0.0 -> 0.0
            grossLoss == 0.0 -> grossProfit
            else -> grossProfit / grossLoss
        }
    }

    private data class OpenBotSimPos(
        val id: String,
        val barIndex: Int,
        val entryTimeMs: Long,
        val direction: String,
        val lotSize: Double,
        val entryPrice: Double,
        val stopLoss: Double?,
        val takeProfit: Double?,
        val reason: String
    )

    private fun runMt5BotBacktest(
        strategyName: String,
        code: String,
        symbol: String,
        timeframe: String,
        datasetLabel: String,
        candles: List<OhlcvCandle>,
        stopLossPoints: Double,
        takeProfitPoints: Double,
        defaultLotSize: Double,
        limits: SandboxExecutionLimits
    ): BacktestResult {
        val validation = Mt5BotSandboxEngine.validate(code)
        if (!validation.isValid) {
            return BacktestResult(
                strategyName = strategyName,
                symbol = symbol,
                timeframe = timeframe,
                datasetLabel = datasetLabel,
                barsEvaluated = 0,
                totalTrades = 0,
                winningTrades = 0,
                losingTrades = 0,
                winRatePercent = 0.0,
                netProfitLoss = 0.0,
                maxDrawdownPercent = 0.0,
                profitFactor = 0.0,
                trades = emptyList(),
                equityCurve = listOf(INITIAL_EQUITY),
                errorMessage = "Compilation failed: ${validation.summary}"
            )
        }
        val compiled = Mt5BotSandboxEngine.compileOrThrow(code)
        val warnings = validation.diagnostics
            .filter { it.severity == DiagnosticSeverity.WARNING }
            .map { "Line ${it.line}: ${it.message}" }
            .toMutableList()

        val workingCandles = if (candles.size > MAX_BACKTEST_BARS) {
            warnings += "Trimmed dataset to latest $MAX_BACKTEST_BARS bars to stay within mobile sandbox budget."
            candles.takeLast(MAX_BACKTEST_BARS)
        } else {
            candles
        }

        val pointSize = SmartAlertEngine.inferPointSize(symbol, workingCandles.first().close)
        val trades = mutableListOf<BacktestTradeRecord>()
        val equityCurve = mutableListOf(INITIAL_EQUITY)
        val openPositions = mutableListOf<OpenBotSimPos>()
        var balance = INITIAL_EQUITY
        var peakEquity = INITIAL_EQUITY
        var maxDrawdownPct = 0.0
        var stateMap: Map<String, String> = emptyMap()
        var paramsMap: Map<String, String> = emptyMap()
        var nextPosId = 1

        fun closePos(pos: OpenBotSimPos, exitPrice: Double, exitTimeMs: Long, exitReason: String) {
            val mult = computePnlMultiplier(symbol, pos.lotSize)
            val pnl = computeTradePnl(pos.direction, pos.entryPrice, exitPrice, mult)
            balance += pnl
            peakEquity = max(peakEquity, balance)
            val dd = if (peakEquity > 0.0) ((peakEquity - balance) / peakEquity) * 100.0 else 0.0
            maxDrawdownPct = max(maxDrawdownPct, dd)
            trades += BacktestTradeRecord(
                barIndex = pos.barIndex,
                entryTimeMs = pos.entryTimeMs,
                exitTimeMs = exitTimeMs,
                direction = pos.direction,
                entryPrice = pos.entryPrice,
                exitPrice = exitPrice,
                profitLoss = pnl,
                reason = pos.reason,
                exitReason = exitReason
            )
            equityCurve += balance
        }

        fun buildContext(slice: List<OhlcvCandle>, bar: OhlcvCandle): BotExecutionContext {
            val posSnaps = openPositions.map { p ->
                val mult = computePnlMultiplier(symbol, p.lotSize)
                val fl = computeTradePnl(p.direction, p.entryPrice, bar.close, mult)
                BotPositionSnapshot(
                    id = p.id,
                    symbol = symbol,
                    direction = p.direction,
                    lotSize = p.lotSize,
                    entryPrice = p.entryPrice,
                    stopLoss = p.stopLoss,
                    takeProfit = p.takeProfit,
                    floatingPnl = fl
                )
            }
            val floating = posSnaps.sumOf { it.floatingPnl }
            val usedMargin = posSnaps.sumOf { it.lotSize * 200.0 }
            val eq = balance + floating
            return BotExecutionContext(
                symbol = symbol,
                timeframe = timeframe,
                candles = slice,
                tick = BotTickSnapshot(symbol, bar.close, bar.close + pointSize * 12.0, bar.close, 12.0, bar.timestampMs),
                account = BotAccountSnapshot(balance, eq, usedMargin, (eq - usedMargin).coerceAtLeast(0.0), floating),
                positions = posSnaps,
                orders = emptyList(),
                stateMap = stateMap,
                paramsMap = paramsMap
            )
        }

        fun applyActions(actions: List<BotOrderAction>, barIndex: Int, bar: OhlcvCandle) {
            for (action in actions) {
                when (action.type) {
                    BotOrderActionType.BUY, BotOrderActionType.SELL -> {
                        if (openPositions.size >= 10) continue
                        val dir = if (action.type == BotOrderActionType.BUY) "BUY" else "SELL"
                        val lot = action.lot.coerceIn(0.01, 5.0).takeIf { it > 0.0 } ?: defaultLotSize
                        val (cfgSl, cfgTp) = SmartAlertEngine.calculateConfiguredLevels(
                            symbol = symbol,
                            direction = dir,
                            entryPrice = bar.close,
                            stopLossPoints = stopLossPoints,
                            takeProfitPoints = takeProfitPoints
                        )
                        openPositions += OpenBotSimPos(
                            id = "bt_${nextPosId++}",
                            barIndex = barIndex,
                            entryTimeMs = bar.timestampMs,
                            direction = dir,
                            lotSize = lot,
                            entryPrice = bar.close,
                            stopLoss = action.sl ?: cfgSl,
                            takeProfit = action.tp ?: cfgTp,
                            reason = action.comment.ifBlank { "$strategyName $dir" }
                        )
                    }
                    BotOrderActionType.CLOSE -> {
                        val target = openPositions.firstOrNull { it.id == action.positionId } ?: continue
                        openPositions.remove(target)
                        closePos(target, bar.close, bar.timestampMs, "Closed by bot")
                    }
                    BotOrderActionType.CLOSE_ALL -> {
                        val toClose = openPositions.toList()
                        openPositions.clear()
                        toClose.forEach { closePos(it, bar.close, bar.timestampMs, "Bot close_all()") }
                    }
                }
            }
        }

        // Run on_init once
        val warmupBars = minOf(20, (workingCandles.size / 4).coerceAtLeast(3))
        val initRes = Mt5BotSandboxEngine.executeCompiledEvent(
            compiled = compiled,
            event = BotLifecycleEvent.ON_INIT,
            context = buildContext(workingCandles.subList(0, warmupBars), workingCandles[warmupBars - 1]),
            limits = limits
        )
        if (!initRes.success) {
            return BacktestResult(
                strategyName = strategyName,
                symbol = symbol,
                timeframe = timeframe,
                datasetLabel = datasetLabel,
                barsEvaluated = 0,
                totalTrades = 0,
                winningTrades = 0,
                losingTrades = 0,
                winRatePercent = 0.0,
                netProfitLoss = 0.0,
                maxDrawdownPercent = 0.0,
                profitFactor = 0.0,
                trades = emptyList(),
                equityCurve = listOf(INITIAL_EQUITY),
                warnings = warnings,
                errorMessage = "on_init() error: ${initRes.errorMessage}"
            )
        }
        stateMap = initRes.updatedStateMap
        paramsMap = initRes.updatedParamsMap

        val hasOnTick = compiled.botClass.methods.any { it.name == "on_tick" }
        val hasOnBar = compiled.botClass.methods.any { it.name == "on_bar" }

        for (i in warmupBars until workingCandles.size) {
            val bar = workingCandles[i]

            // 1. Check SL/TP hits across all open positions
            val iter = openPositions.iterator()
            while (iter.hasNext()) {
                val p = iter.next()
                val simPos = OpenSimPosition(p.barIndex, p.entryTimeMs, p.direction, p.entryPrice, p.stopLoss, p.takeProfit, p.reason)
                val hit = checkSlTpHit(simPos, bar)
                if (hit != null) {
                    iter.remove()
                    closePos(p, hit.first, bar.timestampMs, hit.second)
                }
            }

            val slice = workingCandles.subList(0, i + 1)

            // 2. Dispatch on_tick if implemented
            if (hasOnTick) {
                val tickRes = Mt5BotSandboxEngine.executeCompiledEvent(
                    compiled = compiled,
                    event = BotLifecycleEvent.ON_TICK,
                    context = buildContext(slice, bar),
                    limits = limits
                )
                if (!tickRes.success) {
                    return buildAbortedBacktest(
                        strategyName, symbol, timeframe, datasetLabel,
                        i - warmupBars + 1, trades, balance, maxDrawdownPct, equityCurve, warnings,
                        "on_tick() aborted on bar #$i: ${tickRes.errorMessage}"
                    )
                }
                stateMap = tickRes.updatedStateMap
                paramsMap = tickRes.updatedParamsMap
                applyActions(tickRes.actions, i, bar)
            }

            // 3. Dispatch on_bar if implemented
            if (hasOnBar) {
                val barRes = Mt5BotSandboxEngine.executeCompiledEvent(
                    compiled = compiled,
                    event = BotLifecycleEvent.ON_BAR,
                    context = buildContext(slice, bar),
                    limits = limits
                )
                if (!barRes.success) {
                    return buildAbortedBacktest(
                        strategyName, symbol, timeframe, datasetLabel,
                        i - warmupBars + 1, trades, balance, maxDrawdownPct, equityCurve, warnings,
                        "on_bar() aborted on bar #$i: ${barRes.errorMessage}"
                    )
                }
                stateMap = barRes.updatedStateMap
                paramsMap = barRes.updatedParamsMap
                applyActions(barRes.actions, i, bar)
            }
        }

        // Run on_stop
        val lastBar = workingCandles.last()
        Mt5BotSandboxEngine.executeCompiledEvent(
            compiled = compiled,
            event = BotLifecycleEvent.ON_STOP,
            context = buildContext(workingCandles, lastBar),
            limits = limits
        )

        // Close any still-open positions at final bar close
        openPositions.toList().forEach { p ->
            closePos(p, lastBar.close, lastBar.timestampMs, "End of dataset close")
        }
        openPositions.clear()
        if (equityCurve.size < 2) {
            equityCurve += balance
        }

        val wins = trades.count { it.profitLoss > 0.0 }
        val losses = trades.size - wins
        val winRate = if (trades.isEmpty()) 0.0 else (wins * 100.0) / trades.size
        return BacktestResult(
            strategyName = strategyName,
            symbol = symbol,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            barsEvaluated = (workingCandles.size - warmupBars).coerceAtLeast(0),
            totalTrades = trades.size,
            winningTrades = wins,
            losingTrades = losses,
            winRatePercent = winRate,
            netProfitLoss = balance - INITIAL_EQUITY,
            maxDrawdownPercent = maxDrawdownPct,
            profitFactor = computeProfitFactor(trades),
            trades = trades,
            equityCurve = equityCurve,
            warnings = warnings
        )
    }

    private fun buildAbortedBacktest(
        strategyName: String,
        symbol: String,
        timeframe: String,
        datasetLabel: String,
        barsEvaluated: Int,
        trades: List<BacktestTradeRecord>,
        equity: Double,
        maxDrawdownPct: Double,
        equityCurve: List<Double>,
        warnings: List<String>,
        errorMessage: String
    ): BacktestResult {
        val wins = trades.count { it.profitLoss > 0.0 }
        return BacktestResult(
            strategyName = strategyName,
            symbol = symbol,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            barsEvaluated = barsEvaluated,
            totalTrades = trades.size,
            winningTrades = wins,
            losingTrades = trades.size - wins,
            winRatePercent = if (trades.isEmpty()) 0.0 else (wins * 100.0) / trades.size,
            netProfitLoss = equity - INITIAL_EQUITY,
            maxDrawdownPercent = maxDrawdownPct,
            profitFactor = computeProfitFactor(trades),
            trades = trades,
            equityCurve = equityCurve,
            warnings = warnings,
            errorMessage = errorMessage
        )
    }
}
