package com.sidecandle.app.customstrategy

import com.sidecandle.app.alerts.AlertPriority
import com.sidecandle.app.alerts.AlertRuntimeCoordinator
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.db.BacktestReportEntity
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.CustomStrategyLogEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.db.RecordedCandleEntity
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.marketdata.MarketCandle
import com.sidecandle.app.marketdata.MarketDataSnapshot
import com.sidecandle.app.risk.OrderActionType
import com.sidecandle.app.risk.OrderAuthorizationResult
import com.sidecandle.app.risk.RiskManager
import com.sidecandle.app.risk.TradingOrderRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates live sandboxed evaluation of user-coded custom strategies and MT5-style bots,
 * live candle recording, paper-trading virtual position tracking, engine-enforced risk firewall
 * (max lot, max open trades, max daily loss auto-stop, require SL, spread & margin checks),
 * Smart Alert dispatching, and isolated backtesting.
 */
class CustomStrategyRuntimeCoordinator(
    private val repository: SideCandleRepository,
    private val preferences: SideCandlePreferencesRepository,
    private val riskManager: RiskManager,
    private val alertCoordinator: AlertRuntimeCoordinator,
    private val sandboxClient: IsolatedSandboxClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Prevents duplicate custom alerts on consecutive identical ticks inside cooldown
    private val lastAlertSignatureMs = ConcurrentHashMap<String, Long>()
    // Per-bot persistent state & params across ticks/bars (isolated per strategyId)
    private val botStateCache = ConcurrentHashMap<Long, Map<String, String>>()
    private val botParamsCache = ConcurrentHashMap<Long, Map<String, String>>()
    // Tracks which bots have completed on_init() in the current process lifetime
    private val botInitializedIds = ConcurrentHashMap.newKeySet<Long>()
    // Atomic per-bot closed-candle dedup: "strategyId|SYMBOL|tf" -> last evaluated candle openTimeMs
    private val barDeduplicator = BotBarDeduplicator()
    // Per-(bot, symbol) on_tick throttle so live tick bursts never saturate IPC or starve secondary symbols
    private val lastTickDispatchMs = ConcurrentHashMap<String, Long>()
    private val latestPriceBySymbol = ConcurrentHashMap<String, Double>()
    private val latestSpreadBySymbol = ConcurrentHashMap<String, Double>()

    internal fun claimBarEvaluation(
        strategyId: Long,
        symbol: String,
        timeframe: String,
        barOpenTimeMs: Long
    ): Boolean = barDeduplicator.claim(strategyId, symbol, timeframe, barOpenTimeMs)

    internal fun clearBarDedupForBot(strategyId: Long) {
        barDeduplicator.clearForBot(strategyId)
    }

    // Hooks wired by SideCandleContainer to keep live broker account equity, open positions, and closes synced
    @Volatile
    var accountBalanceProvider: () -> Double = { 10_000.0 }
    @Volatile
    var openPositionsProvider: ((symbolFilter: String?) -> List<BotPositionSnapshot>)? = null
    @Volatile
    var onCloseBotPosition: (suspend (positionId: String, symbol: String) -> Result<String>)? = null
    @Volatile
    var onLiveBotSignal: ((strategyName: String, symbol: String, side: String, candleTsMs: Long, lotSize: Double?, sl: Double?, tp: Double?) -> Unit)? = null
    @Volatile
    var onBotPaperTradeClosed: (suspend (realizedPnlUsd: Double) -> Unit)? = null
    @Volatile
    var onBotPaperPortfolioChanged: (suspend () -> Unit)? = null

    /**
     * Called directly from [com.sidecandle.app.marketdata.InAppChartStrategyEngine] on every
     * verified candle close (or optional intrabar tick). Evaluates matching enabled custom
     * strategies strictly inside the isolated `:strategy_sandbox` process.
     */
    fun onLiveMarketCandles(
        symbol: String,
        timeframe: ChartTimeframe,
        marketCandles: List<MarketCandle>,
        latestPrice: Double,
        nowMillis: Long = System.currentTimeMillis(),
        onSignalEmitted: ((strategyName: String, direction: String, price: Double, reason: String) -> Unit)? = null
    ) {
        if (marketCandles.isEmpty() || !latestPrice.isFinite() || latestPrice <= 0.0) return
        val normSym = symbol.trim().uppercase(Locale.US)
        val tf = StrategyDefaults.normalizeTimeframe(timeframe.code)
        val displayTf = timeframe.label
        latestPriceBySymbol[normSym] = latestPrice

        scope.launch {
            runCatching {
                val last = marketCandles.last()
                repository.upsertLiveCandle(
                    RecordedCandleEntity(
                        symbol = normSym,
                        timeframe = tf,
                        openTimeEpochMs = last.openTimeEpochMs,
                        open = last.open,
                        high = last.high,
                        low = last.low,
                        close = last.close,
                        volume = last.volume,
                        source = "LIVE_SESSION",
                        datasetLabel = "Native Chart • $normSym ($displayTf)"
                    )
                )

                val enabledCustom = repository.getCustomStrategiesSnapshot().filter {
                    it.isEnabled && !it.isPaused && StrategyDefaults.matchesChart(it, normSym, tf)
                }
                if (enabledCustom.isEmpty()) return@launch

                val candles = marketCandles.map {
                    OhlcvCandle(
                        timestampMs = it.openTimeEpochMs,
                        open = it.open,
                        high = it.high,
                        low = it.low,
                        close = it.close,
                        volume = it.volume
                    )
                }

                val alertPrefs = preferences.getAlertPreferencesSnapshot()
                val enginePrefs = preferences.getEnginePreferencesSnapshot()
                val tradesSnapshot = repository.getTradeHistorySnapshot()

                for (strategy in enabledCustom) {
                    if (!claimBarEvaluation(strategy.id, normSym, tf, last.openTimeEpochMs)) {
                        continue
                    }
                    val lang = StrategyLanguage.fromRaw(strategy.language)
                    if (lang == StrategyLanguage.PYTHON_MT5_BOT) {
                        evaluateMt5BotEvent(
                            strategy = strategy,
                            event = BotLifecycleEvent.ON_BAR,
                            symbol = normSym,
                            timeframe = tf,
                            displayTimeframe = displayTf,
                            latestPrice = latestPrice,
                            spreadPoints = resolveSpreadPoints(normSym),
                            candles = candles,
                            enginePrefs = enginePrefs,
                            tradesSnapshot = tradesSnapshot,
                            nowMillis = nowMillis,
                            onSignalEmitted = onSignalEmitted
                        )
                    } else {
                        evaluateSingleCustomStrategy(
                            strategy = strategy,
                            symbol = normSym,
                            timeframe = tf,
                            displayTimeframe = displayTf,
                            latestPrice = latestPrice,
                            candles = candles,
                            cooldownSeconds = alertPrefs.cooldownSeconds,
                            enginePrefs = enginePrefs,
                            tradesSnapshot = tradesSnapshot,
                            nowMillis = nowMillis,
                            onSignalEmitted = onSignalEmitted
                        )
                    }
                }
            }
        }
    }

    /**
     * Immediately evaluates a freshly started or resumed bot on currently available closed candles
     * so the user gets immediate telemetry/logs instead of waiting for the next bar close.
     */
    suspend fun evaluateBotNow(
        strategyId: Long,
        symbol: String,
        timeframe: ChartTimeframe,
        marketCandles: List<MarketCandle>,
        latestPrice: Double,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (marketCandles.isEmpty() || !latestPrice.isFinite() || latestPrice <= 0.0) return
        val freshStrategy = repository.getCustomStrategyById(strategyId) ?: return
        if (!freshStrategy.isEnabled || freshStrategy.isPaused) return

        val normSym = symbol.trim().uppercase(Locale.US)
        val tf = StrategyDefaults.normalizeTimeframe(timeframe.code)
        if (!StrategyDefaults.matchesChart(freshStrategy, normSym, tf)) return

        val evalMarketCandles = marketCandles.filter { it.isClosed }.ifEmpty { marketCandles }
        if (evalMarketCandles.isEmpty()) return
        val lastBarMs = evalMarketCandles.last().openTimeEpochMs
        if (!claimBarEvaluation(freshStrategy.id, normSym, tf, lastBarMs)) return

        latestPriceBySymbol[normSym] = latestPrice
        val candles = evalMarketCandles.map {
            OhlcvCandle(
                timestampMs = it.openTimeEpochMs,
                open = it.open,
                high = it.high,
                low = it.low,
                close = it.close,
                volume = it.volume
            )
        }
        val alertPrefs = preferences.getAlertPreferencesSnapshot()
        val enginePrefs = preferences.getEnginePreferencesSnapshot()
        val tradesSnapshot = repository.getTradeHistorySnapshot()
        val lang = StrategyLanguage.fromRaw(freshStrategy.language)
        if (lang == StrategyLanguage.PYTHON_MT5_BOT) {
            evaluateMt5BotEvent(
                strategy = freshStrategy,
                event = BotLifecycleEvent.ON_BAR,
                symbol = normSym,
                timeframe = tf,
                displayTimeframe = timeframe.label,
                latestPrice = latestPrice,
                spreadPoints = resolveSpreadPoints(normSym),
                candles = candles,
                enginePrefs = enginePrefs,
                tradesSnapshot = tradesSnapshot,
                nowMillis = nowMillis
            )
        } else {
            evaluateSingleCustomStrategy(
                strategy = freshStrategy,
                symbol = normSym,
                timeframe = tf,
                displayTimeframe = timeframe.label,
                latestPrice = latestPrice,
                candles = candles,
                cooldownSeconds = alertPrefs.cooldownSeconds,
                enginePrefs = enginePrefs,
                tradesSnapshot = tradesSnapshot,
                nowMillis = nowMillis
            )
        }
    }

    /**
     * Dispatches throttled live price ticks to running MT5 Bot classes implementing `on_tick(self, tick)`.
     */
    fun onLivePriceTick(
        symbol: String,
        tick: LiveQuoteTick,
        marketSnapshot: MarketDataSnapshot
    ) {
        val price = tick.lastPrice.takeIf { it.isFinite() && it > 0.0 } ?: return
        val normSym = symbol.trim().uppercase(Locale.US)
        latestPriceBySymbol[normSym] = price
        val pt = SmartAlertEngine.inferPointSize(normSym, price).coerceAtLeast(1e-6)
        val spreadPts = ((tick.ask - tick.bid).coerceAtLeast(0.0) / pt).coerceIn(0.0, 5000.0)
        latestSpreadBySymbol[normSym] = spreadPts

        scope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val bots = repository.getCustomStrategiesSnapshot().filter {
                    it.isEnabled &&
                        !it.isPaused &&
                        StrategyDefaults.parseInstruments(it.instrumentsCsv).any { inst ->
                            InstrumentSymbolResolver.isSameInstrument(inst, normSym)
                        }
                }
                if (bots.isEmpty()) return@launch

                val candles = marketSnapshot.candles.map {
                    OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
                }
                val enginePrefs = preferences.getEnginePreferencesSnapshot()
                val tradesSnapshot = repository.getTradeHistorySnapshot()

                for (bot in bots) {
                    val throttleKey = buildTickThrottleKey(bot.id, normSym)
                    val last = lastTickDispatchMs[throttleKey] ?: 0L
                    if (now - last < 1_200L) continue
                    lastTickDispatchMs[throttleKey] = now

                    // Paper SL/TP simulation removed — Exness server manages all SL/TP on real positions.

                    if (StrategyLanguage.fromRaw(bot.language) != StrategyLanguage.PYTHON_MT5_BOT) continue
                    if (!bot.code.contains("def on_tick")) continue

                    evaluateMt5BotEvent(
                        strategy = bot,
                        event = BotLifecycleEvent.ON_TICK,
                        symbol = normSym,
                        timeframe = StrategyDefaults.normalizeTimeframe(bot.timeframe),
                        displayTimeframe = bot.timeframe,
                        latestPrice = price,
                        spreadPoints = spreadPts,
                        candles = candles,
                        enginePrefs = enginePrefs,
                        tradesSnapshot = tradesSnapshot,
                        nowMillis = now
                    )
                }
            }
        }
    }

    suspend fun startBot(strategy: CustomStrategyEntity, candles: List<OhlcvCandle> = emptyList()): Result<String> {
        val lang = StrategyLanguage.fromRaw(strategy.language)
        val validation = SandboxedScriptEngine.validate(strategy.code, lang)
        if (!validation.isValid) {
            val firstErr = validation.diagnostics.firstOrNull { it.severity == DiagnosticSeverity.ERROR }
            repository.setBotLifecycleState(
                id = strategy.id,
                enabled = false,
                isPaused = false,
                runtimeStatus = CustomStrategyRuntimeStatus.ERROR.name,
                errorLine = firstErr?.line,
                errorReport = validation.summary
            )
            return Result.failure(IllegalStateException(validation.summary))
        }

        val now = System.currentTimeMillis()
        val primarySymbol = StrategyDefaults.parseInstruments(strategy.instrumentsCsv).firstOrNull() ?: "XAUUSD"
        val wasPaused = strategy.isPaused

        if (!wasPaused) {
            clearBarDedupForBot(strategy.id)
        }

        if (lang == StrategyLanguage.PYTHON_MT5_BOT && (!wasPaused || !botInitializedIds.contains(strategy.id))) {
            botStateCache.remove(strategy.id)
            botParamsCache.remove(strategy.id)
            botInitializedIds.remove(strategy.id)
            val initContext = buildBotContext(strategy, primarySymbol, strategy.timeframe, candles, latestPriceBySymbol[primarySymbol] ?: candles.lastOrNull()?.close ?: 0.0, latestSpreadBySymbol[primarySymbol] ?: 12.0, now)
            val initResult = sandboxClient.evaluateMt5BotEvent(
                code = strategy.code,
                event = BotLifecycleEvent.ON_INIT,
                context = initContext
            )
            if (!initResult.success) {
                val err = initResult.errorMessage ?: "on_init() failed in sandbox"
                repository.setBotLifecycleState(
                    id = strategy.id,
                    enabled = false,
                    isPaused = false,
                    runtimeStatus = CustomStrategyRuntimeStatus.ERROR.name,
                    errorLine = initResult.errorLine,
                    errorReport = err
                )
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "ERROR",
                        instrument = primarySymbol,
                        timeframe = strategy.timeframe,
                        signal = "ON_INIT",
                        message = err,
                        durationMs = initResult.durationMs,
                        instructionsExecuted = initResult.instructionsExecuted,
                        timestampEpochMs = now
                    )
                )
                return Result.failure(IllegalStateException(err))
            }
            botStateCache[strategy.id] = initResult.updatedStateMap
            botParamsCache[strategy.id] = initResult.updatedParamsMap
            botInitializedIds.add(strategy.id)
            persistBotLogs(strategy, primarySymbol, initResult.logs, initResult.durationMs, initResult.instructionsExecuted, now)
        }

        repository.setBotLifecycleState(
            id = strategy.id,
            enabled = true,
            isPaused = false,
            runtimeStatus = CustomStrategyRuntimeStatus.RUNNING.name,
            errorLine = null,
            errorReport = null
        )
        repository.appendCustomStrategyLog(
            CustomStrategyLogEntity(
                strategyId = strategy.id,
                strategyName = strategy.name,
                level = "INFO",
                instrument = primarySymbol,
                timeframe = strategy.timeframe,
                signal = if (wasPaused) "RESUME" else "START",
                message = if (wasPaused) "Bot resumed (${StrategyExecutionMode.fromRaw(strategy.executionMode).label})."
                else "Bot started in ${StrategyExecutionMode.fromRaw(strategy.executionMode).label} mode.",
                timestampEpochMs = now
            )
        )
        return Result.success(if (wasPaused) "Resumed '${strategy.name}'." else "Started '${strategy.name}'.")
    }

    suspend fun pauseBot(strategy: CustomStrategyEntity) {
        val now = System.currentTimeMillis()
        val sym = StrategyDefaults.parseInstruments(strategy.instrumentsCsv).firstOrNull() ?: "XAUUSD"
        repository.setBotLifecycleState(
            id = strategy.id,
            enabled = true,
            isPaused = true,
            runtimeStatus = CustomStrategyRuntimeStatus.PAUSED.name,
            errorLine = strategy.lastErrorLine,
            errorReport = strategy.lastErrorReport
        )
        repository.appendCustomStrategyLog(
            CustomStrategyLogEntity(
                strategyId = strategy.id,
                strategyName = strategy.name,
                level = "INFO",
                instrument = sym,
                timeframe = strategy.timeframe,
                signal = "PAUSE",
                message = "Bot paused by user (state preserved).",
                timestampEpochMs = now
            )
        )
    }

    suspend fun stopBot(strategy: CustomStrategyEntity, reason: String = "Stopped by user") {
        val now = System.currentTimeMillis()
        val sym = StrategyDefaults.parseInstruments(strategy.instrumentsCsv).firstOrNull() ?: "XAUUSD"
        if (StrategyLanguage.fromRaw(strategy.language) == StrategyLanguage.PYTHON_MT5_BOT) {
            val stopCtx = buildBotContext(strategy, sym, strategy.timeframe, emptyList(), latestPriceBySymbol[sym] ?: 0.0, latestSpreadBySymbol[sym] ?: 12.0, now)
            val stopRes = sandboxClient.evaluateMt5BotEvent(
                code = strategy.code,
                event = BotLifecycleEvent.ON_STOP,
                context = stopCtx
            )
            persistBotLogs(strategy, sym, stopRes.logs, stopRes.durationMs, stopRes.instructionsExecuted, now)
        }
        botStateCache.remove(strategy.id)
        botParamsCache.remove(strategy.id)
        botInitializedIds.remove(strategy.id)
        clearBarDedupForBot(strategy.id)
        repository.setBotLifecycleState(
            id = strategy.id,
            enabled = false,
            isPaused = false,
            runtimeStatus = CustomStrategyRuntimeStatus.STOPPED.name,
            errorLine = null,
            errorReport = null
        )
        repository.appendCustomStrategyLog(
            CustomStrategyLogEntity(
                strategyId = strategy.id,
                strategyName = strategy.name,
                level = "INFO",
                instrument = sym,
                timeframe = strategy.timeframe,
                signal = "STOP",
                message = reason,
                timestampEpochMs = now
            )
        )
    }

    suspend fun emergencyStopAllBots(closeAllPaperPositions: Boolean): Pair<Int, Int> {
        val now = System.currentTimeMillis()
        val allBots = repository.getCustomStrategiesSnapshot()
        var stoppedCount = 0
        for (bot in allBots) {
            if (bot.isEnabled || bot.isPaused || bot.runtimeStatus == CustomStrategyRuntimeStatus.RUNNING.name) {
                stopBot(bot, "Emergency Stop triggered by user")
                stoppedCount++
            }
        }
        var closedCount = 0
        var totalClosedPnl = 0.0
        if (closeAllPaperPositions) {
            val openTrades = repository.getAllOpenPaperTrades()
            for (t in openTrades) {
                val exit = latestPriceBySymbol[t.symbol.uppercase(Locale.US)] ?: t.entryPrice
                val mult = StrategyBacktester.computePnlMultiplier(t.symbol, t.lotSize)
                val pnl = StrategyBacktester.computeTradePnl(t.direction, t.entryPrice, exit, mult)
                repository.savePaperTrade(
                    t.copy(
                        exitPrice = exit,
                        profitLossUsd = pnl,
                        status = "CLOSED",
                        closedAtEpochMs = now
                    )
                )
                totalClosedPnl += pnl
                closedCount++
            }
            if (closedCount > 0) {
                onBotPaperTradeClosed?.invoke(totalClosedPnl)
            }
        }
        repository.appendLog(
            LogLevel.WARN,
            "BOT_RUNNER",
            "Emergency Stop executed: stopped $stoppedCount bot(s)" + if (closeAllPaperPositions) " and closed $closedCount paper position(s)." else "."
        )
        return stoppedCount to closedCount
    }

    private suspend fun evaluateMt5BotEvent(
        strategy: CustomStrategyEntity,
        event: BotLifecycleEvent,
        symbol: String,
        timeframe: String,
        displayTimeframe: String,
        latestPrice: Double,
        spreadPoints: Double,
        candles: List<OhlcvCandle>,
        enginePrefs: com.sidecandle.app.domain.EnginePreferences,
        tradesSnapshot: List<com.sidecandle.app.db.TradeHistoryEntity>,
        nowMillis: Long,
        onSignalEmitted: ((strategyName: String, direction: String, price: Double, reason: String) -> Unit)? = null
    ) {
        val mode = StrategyExecutionMode.fromRaw(strategy.executionMode)

        // Auto-hydrate MT5 bot state via on_init() if memory cache was cleared (e.g. after app restart or phone reboot)
        if (event != BotLifecycleEvent.ON_INIT &&
            event != BotLifecycleEvent.ON_STOP &&
            !botInitializedIds.contains(strategy.id)
        ) {
            val initCtx = buildBotContext(strategy, symbol, timeframe, candles, latestPrice, spreadPoints, nowMillis)
            val initRes = sandboxClient.evaluateMt5BotEvent(
                code = strategy.code,
                event = BotLifecycleEvent.ON_INIT,
                context = initCtx
            )
            if (!initRes.success) {
                val errMsg = initRes.errorMessage ?: "on_init() recovery failed (${initRes.errorCode ?: "ERROR"})"
                repository.updateCustomStrategyTelemetry(
                    id = strategy.id,
                    signal = "ERROR",
                    reason = errMsg,
                    marketCondition = "Auto-Init Recovery Failed",
                    checkingText = "Halted during background state restore",
                    nextStepText = "Inspect on_init() at line ${initRes.errorLine ?: 1} in Bot Editor",
                    runtimeStatus = CustomStrategyRuntimeStatus.ERROR.name,
                    executedAt = nowMillis,
                    errorReport = errMsg,
                    isEnabled = false,
                    errorLine = initRes.errorLine,
                    isPaused = false
                )
                return
            }
            botStateCache[strategy.id] = initRes.updatedStateMap
            botParamsCache[strategy.id] = initRes.updatedParamsMap
            botInitializedIds.add(strategy.id)
            persistBotLogs(strategy, symbol, initRes.logs, initRes.durationMs, initRes.instructionsExecuted, nowMillis)
        }

        val ctx = buildBotContext(strategy, symbol, timeframe, candles, latestPrice, spreadPoints, nowMillis)
        val exec = sandboxClient.evaluateMt5BotEvent(
            code = strategy.code,
            event = event,
            context = ctx
        )

        persistBotLogs(strategy, symbol, exec.logs, exec.durationMs, exec.instructionsExecuted, nowMillis)

        if (!exec.success) {
            val errMsg = exec.errorMessage ?: "Bot runtime error (${exec.errorCode ?: "ERROR"})"
            val shouldStop = exec.autoStopRecommended
            repository.updateCustomStrategyTelemetry(
                id = strategy.id,
                signal = "ERROR",
                reason = errMsg,
                marketCondition = "Sandbox Protection Triggered",
                checkingText = "Halted by isolated sandbox guard",
                nextStepText = "Inspect error at line ${exec.errorLine ?: 1} in Bot Editor",
                runtimeStatus = if (shouldStop) CustomStrategyRuntimeStatus.AUTO_STOPPED.name else CustomStrategyRuntimeStatus.ERROR.name,
                executedAt = nowMillis,
                errorReport = errMsg,
                isEnabled = !shouldStop,
                errorLine = exec.errorLine,
                isPaused = false
            )
            repository.appendCustomStrategyLog(
                CustomStrategyLogEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    level = "ERROR",
                    instrument = symbol,
                    timeframe = timeframe,
                    signal = event.name,
                    message = errMsg,
                    durationMs = exec.durationMs,
                    instructionsExecuted = exec.instructionsExecuted,
                    timestampEpochMs = nowMillis
                )
            )
            alertCoordinator.onSystemWarning(
                eventKey = "BOT_AUTO_STOP_${strategy.id}",
                title = "Bot Auto-Stopped: ${strategy.name}",
                reason = errMsg,
                instrument = symbol,
                timeframe = displayTimeframe,
                priority = AlertPriority.HIGH
            )
            return
        }

        botStateCache[strategy.id] = exec.updatedStateMap
        botParamsCache[strategy.id] = exec.updatedParamsMap

        // Process emitted order actions through Engine Risk Firewall
        var lastActionSignal = strategy.lastSignal
        var lastActionReason = exec.logs.lastOrNull()?.message ?: "Evaluated ${event.name.lowercase(Locale.US)} cleanly"

        for (action in exec.actions) {
            val actionSym = action.symbol.trim().uppercase(Locale.US).ifBlank { symbol }
            val actionPrice = resolveSymbolOrderPrice(actionSym, symbol, latestPriceBySymbol, latestPrice)
            if (actionPrice == null && (action.type == BotOrderActionType.BUY || action.type == BotOrderActionType.SELL)) {
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "WARN",
                        instrument = actionSym,
                        timeframe = timeframe,
                        signal = "NO_QUOTE",
                        message = "Skipped ${action.type.name} on $actionSym: live quote for $actionSym is not available yet.",
                        timestampEpochMs = nowMillis
                    )
                )
                continue
            }
            when (action.type) {
                BotOrderActionType.BUY, BotOrderActionType.SELL -> {
                    val fillPrice = actionPrice ?: continue
                    val dir = if (action.type == BotOrderActionType.BUY) "BUY" else "SELL"
                    val riskCheck = enforceEngineRiskFirewall(
                        strategy = strategy,
                        action = action,
                        symbol = actionSym,
                        spreadPoints = resolveSpreadPoints(actionSym, fallback = spreadPoints),
                        account = ctx.account,
                        enginePrefs = enginePrefs,
                        nowMillis = nowMillis,
                        enforceMarginCheck = shouldEnforceMarginCheck(mode, ctx.account.balance)
                    )
                    if (riskCheck.rejectedReason != null) {
                        repository.appendCustomStrategyLog(
                            CustomStrategyLogEntity(
                                strategyId = strategy.id,
                                strategyName = strategy.name,
                                level = "WARN",
                                instrument = actionSym,
                                timeframe = timeframe,
                                signal = "RISK_BLOCK",
                                message = riskCheck.rejectedReason,
                                timestampEpochMs = nowMillis
                            )
                        )
                        if (riskCheck.autoStopBot) {
                            repository.setBotLifecycleState(
                                id = strategy.id,
                                enabled = false,
                                isPaused = false,
                                runtimeStatus = CustomStrategyRuntimeStatus.AUTO_STOPPED.name,
                                errorLine = null,
                                errorReport = riskCheck.rejectedReason
                            )
                            alertCoordinator.onSystemWarning(
                                eventKey = "BOT_MAX_DAILY_LOSS_${strategy.id}",
                                title = "Bot Auto-Stopped (Risk Limit): ${strategy.name}",
                                reason = riskCheck.rejectedReason,
                                instrument = actionSym,
                                timeframe = displayTimeframe,
                                priority = AlertPriority.HIGH
                            )
                            return
                        }
                        continue
                    }

                    lastActionSignal = dir
                    lastActionReason = action.comment.ifBlank { "$dir ${action.lot} lot @ ${SmartAlertEngine.formatPrice(fillPrice)}" }
                    onSignalEmitted?.invoke(strategy.name, dir, fillPrice, lastActionReason)

                    when (mode) {
                        StrategyExecutionMode.ALERT_ONLY -> {
                            alertCoordinator.onCustomStrategySignal(
                                strategyId = strategy.id,
                                strategyName = strategy.name,
                                signal = dir,
                                reason = lastActionReason,
                                marketCondition = "MT5 Bot Signal",
                                instrument = actionSym,
                                timeframe = displayTimeframe,
                                detectedPrice = fillPrice,
                                stopLossPrice = action.sl,
                                takeProfitPrice = action.tp,
                                executionModeLabel = mode.label
                            )
                        }
                        StrategyExecutionMode.LIVE_TRADING -> {
                            val authorized = handleLiveRiskGateCheck(
                                strategy = strategy,
                                symbol = actionSym,
                                timeframe = timeframe,
                                signal = dir,
                                sl = action.sl,
                                tp = action.tp,
                                enginePrefs = enginePrefs,
                                tradesSnapshot = tradesSnapshot,
                                nowMillis = nowMillis
                            )
                            if (authorized) {
                                runCatching {
                                    onLiveBotSignal?.invoke(
                                        strategy.name,
                                        actionSym,
                                        dir,
                                        nowMillis / 60_000L * 60_000L,
                                        action.lot,
                                        action.sl,
                                        action.tp
                                    )
                                }
                            }
                        }
                    }
                }
                BotOrderActionType.CLOSE -> {
                    if (mode == StrategyExecutionMode.LIVE_TRADING && onCloseBotPosition != null) {
                        val targetRaw = action.positionId.orEmpty().trim()
                        val livePos = openPositionsProvider?.invoke(null).orEmpty()
                            .firstOrNull { pos ->
                                pos.id == targetRaw &&
                                    StrategyDefaults.parseInstruments(strategy.instrumentsCsv).any { inst ->
                                        InstrumentSymbolResolver.isSameInstrument(inst, pos.symbol)
                                    }
                            }
                        if (livePos != null) {
                            val closeRes = onCloseBotPosition?.invoke(livePos.id, livePos.symbol)
                            val closeMsg = closeRes?.getOrNull()
                                ?: "Failed to close Exness #${livePos.id}: ${closeRes?.exceptionOrNull()?.message ?: "unknown error"}"
                            repository.appendCustomStrategyLog(
                                CustomStrategyLogEntity(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    level = if (closeRes?.isSuccess == true) "INFO" else "WARN",
                                    instrument = livePos.symbol,
                                    timeframe = timeframe,
                                    signal = "CLOSE",
                                    message = closeMsg,
                                    timestampEpochMs = nowMillis
                                )
                            )
                            if (closeRes?.isSuccess == true && strategy.notifyOnTradeFill) {
                                alertCoordinator.onBotTradeEvent(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    eventKind = "CLOSED",
                                    symbol = livePos.symbol,
                                    timeframe = displayTimeframe,
                                    direction = livePos.direction,
                                    price = actionPrice ?: livePos.entryPrice,
                                    detail = closeMsg,
                                    priority = AlertPriority.MEDIUM
                                )
                            }
                        }
                    } else {
                        val targetId = action.positionId?.toLongOrNull()
                        val open = repository.getOpenPaperTradesForStrategy(strategy.id)
                        val match = open.firstOrNull { it.id == targetId || it.id.toString() == action.positionId }
                        if (match != null) {
                            val exit = resolveSymbolOrderPrice(match.symbol.uppercase(Locale.US), actionSym, latestPriceBySymbol, actionPrice ?: 0.0)
                                ?: match.entryPrice
                            val mult = StrategyBacktester.computePnlMultiplier(match.symbol, match.lotSize)
                            val pnl = StrategyBacktester.computeTradePnl(match.direction, match.entryPrice, exit, mult)
                            repository.savePaperTrade(
                                match.copy(exitPrice = exit, profitLossUsd = pnl, status = "CLOSED", closedAtEpochMs = nowMillis)
                            )
                            onBotPaperTradeClosed?.invoke(pnl)
                            val closeMsg = "Closed ${match.direction} #${match.id} @ ${SmartAlertEngine.formatPrice(exit)} (${String.format(Locale.US, "%+.2f", pnl)} USD)"
                            repository.appendCustomStrategyLog(
                                CustomStrategyLogEntity(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    level = "INFO",
                                    instrument = match.symbol,
                                    timeframe = timeframe,
                                    signal = "CLOSE",
                                    message = closeMsg,
                                    timestampEpochMs = nowMillis
                                )
                            )
                            if (strategy.notifyOnTradeFill) {
                                alertCoordinator.onBotTradeEvent(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    eventKind = "CLOSED",
                                    symbol = match.symbol,
                                    timeframe = displayTimeframe,
                                    direction = match.direction,
                                    price = exit,
                                    detail = closeMsg,
                                    priority = AlertPriority.MEDIUM
                                )
                            }
                        }
                    }
                }
                BotOrderActionType.CLOSE_ALL -> {
                    val filterSym = action.symbol.trim().uppercase(Locale.US)
                    if (mode == StrategyExecutionMode.LIVE_TRADING && onCloseBotPosition != null) {
                        val allowedSyms = StrategyDefaults.parseInstruments(strategy.instrumentsCsv)
                        val liveOpen = openPositionsProvider?.invoke(filterSym.ifBlank { null }).orEmpty()
                            .filter { pos ->
                                filterSym.isNotEmpty() ||
                                    allowedSyms.any { inst -> InstrumentSymbolResolver.isSameInstrument(inst, pos.symbol) }
                            }
                        var closedLive = 0
                        for (pos in liveOpen) {
                            val res = onCloseBotPosition?.invoke(pos.id, pos.symbol)
                            if (res?.isSuccess == true) closedLive++
                        }
                        if (liveOpen.isNotEmpty()) {
                            val msg = "Bot requested close for ${liveOpen.size} Exness position(s); closed $closedLive."
                            repository.appendCustomStrategyLog(
                                CustomStrategyLogEntity(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    level = if (closedLive == liveOpen.size) "INFO" else "WARN",
                                    instrument = filterSym.ifBlank { symbol },
                                    timeframe = timeframe,
                                    signal = "CLOSE_ALL",
                                    message = msg,
                                    timestampEpochMs = nowMillis
                                )
                            )
                            if (closedLive > 0 && strategy.notifyOnTradeFill) {
                                alertCoordinator.onBotTradeEvent(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    eventKind = "CLOSED",
                                    symbol = filterSym.ifBlank { symbol },
                                    timeframe = displayTimeframe,
                                    direction = liveOpen.first().direction,
                                    price = actionPrice ?: latestPrice,
                                    detail = msg,
                                    priority = AlertPriority.MEDIUM
                                )
                            }
                        }
                    } else {
                        val open = repository.getOpenPaperTradesForStrategy(strategy.id)
                            .filter { filterSym.isEmpty() || InstrumentSymbolResolver.isSameInstrument(it.symbol, filterSym) }
                        var totalClosedPnl = 0.0
                        open.forEach { t ->
                            val exit = resolveSymbolOrderPrice(t.symbol.uppercase(Locale.US), actionSym, latestPriceBySymbol, actionPrice ?: 0.0)
                                ?: t.entryPrice
                            val mult = StrategyBacktester.computePnlMultiplier(t.symbol, t.lotSize)
                            val pnl = StrategyBacktester.computeTradePnl(t.direction, t.entryPrice, exit, mult)
                            repository.savePaperTrade(
                                t.copy(exitPrice = exit, profitLossUsd = pnl, status = "CLOSED", closedAtEpochMs = nowMillis)
                            )
                            totalClosedPnl += pnl
                        }
                        if (open.isNotEmpty()) {
                            onBotPaperTradeClosed?.invoke(totalClosedPnl)
                            val msg = "Bot closed ${open.size} open paper position(s) (${String.format(Locale.US, "%+.2f", totalClosedPnl)} USD)."
                            repository.appendCustomStrategyLog(
                                CustomStrategyLogEntity(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    level = "INFO",
                                    instrument = symbol,
                                    timeframe = timeframe,
                                    signal = "CLOSE_ALL",
                                    message = msg,
                                    timestampEpochMs = nowMillis
                                )
                            )
                            if (strategy.notifyOnTradeFill) {
                                val eventPrice = actionPrice ?: latestPrice
                                alertCoordinator.onBotTradeEvent(
                                    strategyId = strategy.id,
                                    strategyName = strategy.name,
                                    eventKind = "CLOSED",
                                    symbol = symbol,
                                    timeframe = displayTimeframe,
                                    direction = open.first().direction,
                                    price = eventPrice,
                                    detail = msg,
                                    priority = AlertPriority.MEDIUM
                                )
                            }
                        }
                    }
                }
            }
        }

        val latestStrategy = repository.getCustomStrategyById(strategy.id)
        val keepEnabled = latestStrategy?.isEnabled ?: false
        val keepPaused = latestStrategy?.isPaused ?: false
        val effectiveStatus = when {
            !keepEnabled -> CustomStrategyRuntimeStatus.STOPPED.name
            keepPaused -> CustomStrategyRuntimeStatus.PAUSED.name
            else -> CustomStrategyRuntimeStatus.RUNNING.name
        }
        repository.updateCustomStrategyTelemetry(
            id = strategy.id,
            signal = lastActionSignal,
            reason = lastActionReason,
            marketCondition = "MT5 Bot Active (${event.name})",
            checkingText = "Executed ${exec.instructionsExecuted} ops in ${exec.durationMs}ms",
            nextStepText = "Monitoring live ticks & candle closes",
            runtimeStatus = effectiveStatus,
            executedAt = nowMillis,
            errorReport = null,
            isEnabled = keepEnabled,
            errorLine = null,
            isPaused = keepPaused
        )
    }

    private data class RiskFirewallVerdict(
        val rejectedReason: String? = null,
        val autoStopBot: Boolean = false
    )

    private suspend fun enforceEngineRiskFirewall(
        strategy: CustomStrategyEntity,
        action: BotOrderAction,
        symbol: String,
        spreadPoints: Double,
        account: BotAccountSnapshot,
        enginePrefs: com.sidecandle.app.domain.EnginePreferences,
        nowMillis: Long,
        enforceMarginCheck: Boolean = true
    ): RiskFirewallVerdict {
        // 1. Max Lot Size check (enforced by engine, not user code)
        val maxAllowedLot = minOf(enginePrefs.riskSettings.maxLotSize.coerceAtLeast(0.01), 10.0)
        if (action.lot > maxAllowedLot) {
            return RiskFirewallVerdict("Risk Firewall rejected order: requested ${action.lot} lot exceeds max lot limit ($maxAllowedLot).")
        }

        // 2. Require Stop Loss check
        if (strategy.requireStopLoss && (action.sl == null || action.sl <= 0.0)) {
            return RiskFirewallVerdict("Risk Firewall rejected ${action.type.name} on $symbol: Stop Loss is required by bot risk settings.")
        }

        // 3. Max Open Trades check
        val liveOpenCount = if (StrategyExecutionMode.fromRaw(strategy.executionMode) == StrategyExecutionMode.LIVE_TRADING && openPositionsProvider != null) {
            val allowedSyms = StrategyDefaults.parseInstruments(strategy.instrumentsCsv)
            openPositionsProvider?.invoke(null).orEmpty().count { pos ->
                allowedSyms.any { inst -> InstrumentSymbolResolver.isSameInstrument(inst, pos.symbol) }
            }
        } else {
            repository.getOpenPaperTradesForStrategy(strategy.id).size
        }
        if (liveOpenCount >= strategy.maxOpenTrades.coerceAtLeast(1)) {
            return RiskFirewallVerdict("Risk Firewall rejected order: max open trades (${strategy.maxOpenTrades}) reached.")
        }

        // 4. Max Daily Loss check -> auto-stop bot!
        if (strategy.maxDailyLossUsd > 0.0) {
            val startOfDayUtc = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            val closedToday = repository.getClosedPaperTradesSince(strategy.id, startOfDayUtc)
            val realizedLoss = closedToday.mapNotNull { it.profitLossUsd }.filter { it < 0.0 }.sumOf { -it }
            val floatingLoss = account.floatingPnl.takeIf { it < 0.0 }?.let { -it } ?: 0.0
            val totalDailyLoss = realizedLoss + floatingLoss
            if (totalDailyLoss >= strategy.maxDailyLossUsd) {
                return RiskFirewallVerdict(
                    rejectedReason = "Max Daily Loss limit breached (${String.format(Locale.US, "%.2f", totalDailyLoss)} / ${String.format(Locale.US, "%.2f", strategy.maxDailyLossUsd)} USD). Bot auto-stopped.",
                    autoStopBot = true
                )
            }
        }

        // 5. Spread check before every order
        if (strategy.maxSpreadPoints > 0.0 && spreadPoints > strategy.maxSpreadPoints) {
            return RiskFirewallVerdict(
                "Risk Firewall rejected order: live spread (${String.format(Locale.US, "%.1f", spreadPoints)} pts) exceeds max spread (${String.format(Locale.US, "%.1f", strategy.maxSpreadPoints)} pts)."
            )
        }

        // 6. Margin check before every order (skipped for Alert-Only signals when no broker balance is connected)
        if (enforceMarginCheck) {
            val requiredMargin = action.lot * 200.0
            if (requiredMargin > account.freeMargin) {
                return RiskFirewallVerdict(
                    "Risk Firewall rejected order: insufficient free margin (need $${String.format(Locale.US, "%.2f", requiredMargin)}, available $${String.format(Locale.US, "%.2f", account.freeMargin)})."
                )
            }
        }

        return RiskFirewallVerdict(null, false)
    }

    private suspend fun buildBotContext(
        strategy: CustomStrategyEntity,
        symbol: String,
        timeframe: String,
        candles: List<OhlcvCandle>,
        latestPrice: Double,
        spreadPoints: Double,
        nowMillis: Long
    ): BotExecutionContext {
        val isLiveMode = StrategyExecutionMode.fromRaw(strategy.executionMode) == StrategyExecutionMode.LIVE_TRADING
        val posSnapshots = if (isLiveMode && openPositionsProvider != null) {
            val allowedSyms = StrategyDefaults.parseInstruments(strategy.instrumentsCsv)
            openPositionsProvider?.invoke(null).orEmpty().filter { pos ->
                allowedSyms.any { inst -> InstrumentSymbolResolver.isSameInstrument(inst, pos.symbol) }
            }
        } else {
            val openPaper = repository.getOpenPaperTradesForStrategy(strategy.id)
            openPaper.map { t ->
                val curPrice = latestPriceBySymbol[t.symbol.uppercase(Locale.US)] ?: latestPrice.takeIf { it > 0.0 } ?: t.entryPrice
                val mult = StrategyBacktester.computePnlMultiplier(t.symbol, t.lotSize)
                val fl = StrategyBacktester.computeTradePnl(t.direction, t.entryPrice, curPrice, mult)
                BotPositionSnapshot(
                    id = t.id.toString(),
                    symbol = t.symbol,
                    direction = t.direction,
                    lotSize = t.lotSize,
                    entryPrice = t.entryPrice,
                    stopLoss = t.stopLossPrice,
                    takeProfit = t.takeProfitPrice,
                    floatingPnl = fl
                )
            }
        }
        val floating = posSnapshots.sumOf { it.floatingPnl }
        val usedMargin = posSnapshots.sumOf { it.lotSize * 200.0 }
        val baseBalance = accountBalanceProvider()
        val equity = (baseBalance + floating).coerceAtLeast(0.0)
        val pt = SmartAlertEngine.inferPointSize(symbol, latestPrice.coerceAtLeast(1.0))
        val tickSnap = BotTickSnapshot(
            symbol = symbol,
            bid = latestPrice,
            ask = latestPrice + spreadPoints * pt,
            last = latestPrice,
            spreadPoints = spreadPoints,
            timestampMs = nowMillis
        )
        return BotExecutionContext(
            symbol = symbol,
            timeframe = timeframe,
            candles = candles,
            tick = tickSnap,
            account = BotAccountSnapshot(
                balance = baseBalance,
                equity = equity,
                margin = usedMargin,
                freeMargin = (equity - usedMargin).coerceAtLeast(0.0),
                floatingPnl = floating
            ),
            positions = posSnapshots,
            orders = emptyList(),
            stateMap = botStateCache[strategy.id].orEmpty(),
            paramsMap = botParamsCache[strategy.id].orEmpty()
        )
    }

    private suspend fun persistBotLogs(
        strategy: CustomStrategyEntity,
        symbol: String,
        logs: List<BotLogLine>,
        durationMs: Long,
        instructions: Int,
        nowMillis: Long
    ) {
        logs.take(12).forEach { entry ->
            val prefix = entry.line?.let { "[L$it] " } ?: ""
            repository.appendCustomStrategyLog(
                CustomStrategyLogEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    level = entry.level,
                    instrument = symbol,
                    timeframe = strategy.timeframe,
                    signal = "LOG",
                    message = "$prefix${entry.message}",
                    durationMs = durationMs,
                    instructionsExecuted = instructions,
                    timestampEpochMs = nowMillis
                )
            )
        }
    }

    private suspend fun evaluateSingleCustomStrategy(
        strategy: CustomStrategyEntity,
        symbol: String,
        timeframe: String,
        displayTimeframe: String,
        latestPrice: Double,
        candles: List<OhlcvCandle>,
        cooldownSeconds: Int,
        enginePrefs: com.sidecandle.app.domain.EnginePreferences,
        tradesSnapshot: List<com.sidecandle.app.db.TradeHistoryEntity>,
        nowMillis: Long,
        onSignalEmitted: ((strategyName: String, direction: String, price: Double, reason: String) -> Unit)? = null
    ) {
        val mode = StrategyExecutionMode.fromRaw(strategy.executionMode)
        val language = StrategyLanguage.fromRaw(strategy.language)

        // Paper SL/TP simulation removed — Exness executes all SL/TP server-side.

        // Execute strictly inside isolated `:strategy_sandbox` service process
        val exec = sandboxClient.evaluateSingleBar(
            code = strategy.code,
            language = language,
            symbol = symbol,
            timeframe = timeframe,
            candles = candles
        )

        if (!exec.success || exec.output == null) {
            val errMsg = exec.errorMessage ?: "Sandbox execution failed (${exec.errorCode ?: "ERROR"})"
            val shouldStop = exec.autoStopRecommended
            repository.updateCustomStrategyTelemetry(
                id = strategy.id,
                signal = "ERROR",
                reason = errMsg,
                marketCondition = "Sandbox Protection Triggered",
                checkingText = "Execution halted by sandbox guard",
                nextStepText = "Inspect error report in Code Editor and re-validate before enabling",
                runtimeStatus = if (shouldStop) CustomStrategyRuntimeStatus.AUTO_STOPPED.name else CustomStrategyRuntimeStatus.ERROR.name,
                executedAt = nowMillis,
                errorReport = errMsg,
                isEnabled = !shouldStop
            )
            repository.appendCustomStrategyLog(
                CustomStrategyLogEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    level = "ERROR",
                    instrument = symbol,
                    timeframe = timeframe,
                    signal = "ERROR",
                    message = errMsg,
                    durationMs = exec.durationMs,
                    instructionsExecuted = exec.instructionsExecuted,
                    timestampEpochMs = nowMillis
                )
            )
            repository.appendLog(LogLevel.ERROR, "CUSTOM_STRATEGY", "[${strategy.name}] Auto-stopped: $errMsg")
            alertCoordinator.onSystemWarning(
                eventKey = "CUSTOM_AUTO_STOP_${strategy.id}",
                title = "Strategy Auto-Stopped: ${strategy.name}",
                reason = errMsg,
                instrument = symbol,
                timeframe = displayTimeframe,
                priority = AlertPriority.HIGH
            )
            return
        }

        val out = exec.output
        val latestStrategy = repository.getCustomStrategyById(strategy.id)
        val keepEnabled = latestStrategy?.isEnabled ?: false
        val keepPaused = latestStrategy?.isPaused ?: false
        val effectiveStatus = when {
            !keepEnabled -> CustomStrategyRuntimeStatus.STOPPED.name
            keepPaused -> CustomStrategyRuntimeStatus.PAUSED.name
            else -> CustomStrategyRuntimeStatus.RUNNING.name
        }
        repository.updateCustomStrategyTelemetry(
            id = strategy.id,
            signal = out.signal,
            reason = out.reason,
            marketCondition = out.marketCondition,
            checkingText = out.checking,
            nextStepText = out.nextStep,
            runtimeStatus = effectiveStatus,
            executedAt = nowMillis,
            errorReport = null,
            isEnabled = keepEnabled,
            isPaused = keepPaused
        )

        if (out.signal == "BUY" || out.signal == "SELL") {
            val (cfgSl, cfgTp) = SmartAlertEngine.calculateConfiguredLevels(
                symbol = symbol,
                direction = out.signal,
                entryPrice = latestPrice,
                stopLossPoints = strategy.stopLossPoints,
                takeProfitPoints = strategy.takeProfitPoints
            )
            val slPrice = out.suggestedStopLoss ?: cfgSl
            val tpPrice = out.suggestedTakeProfit ?: cfgTp

            val dedupKey = "${strategy.id}|$symbol|$timeframe|${out.signal}"
            val lastFired = lastAlertSignatureMs[dedupKey] ?: 0L
            val cooldownMs = cooldownSeconds.coerceAtLeast(5) * 1000L

            if (nowMillis - lastFired >= cooldownMs) {
                lastAlertSignatureMs[dedupKey] = nowMillis

                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "SIGNAL",
                        instrument = symbol,
                        timeframe = timeframe,
                        signal = out.signal,
                        message = "${out.signal} @ ${SmartAlertEngine.formatPrice(latestPrice)} — ${out.reason}",
                        durationMs = exec.durationMs,
                        instructionsExecuted = exec.instructionsExecuted,
                        timestampEpochMs = nowMillis
                    )
                )

                alertCoordinator.onCustomStrategySignal(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    signal = out.signal,
                    reason = out.reason,
                    marketCondition = out.marketCondition,
                    instrument = symbol,
                    timeframe = displayTimeframe,
                    detectedPrice = latestPrice,
                    stopLossPrice = slPrice,
                    takeProfitPrice = tpPrice,
                    executionModeLabel = mode.label
                )
                onSignalEmitted?.invoke(strategy.name, out.signal, latestPrice, out.reason)

                when (mode) {
                    StrategyExecutionMode.ALERT_ONLY -> Unit
                    StrategyExecutionMode.LIVE_TRADING -> {
                        val authorized = handleLiveRiskGateCheck(
                            strategy = strategy,
                            symbol = symbol,
                            timeframe = timeframe,
                            signal = out.signal,
                            sl = slPrice,
                            tp = tpPrice,
                            enginePrefs = enginePrefs,
                            tradesSnapshot = tradesSnapshot,
                            nowMillis = nowMillis
                        )
                        if (authorized) {
                            runCatching {
                                onLiveBotSignal?.invoke(
                                    strategy.name,
                                    symbol,
                                    out.signal,
                                    nowMillis / 60_000L * 60_000L,
                                    strategy.lotSize,
                                    slPrice,
                                    tpPrice
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun checkOpenPaperTrades(
        strategy: CustomStrategyEntity,
        symbol: String,
        latestPrice: Double,
        nowMillis: Long
    ) {
        val openTrades = repository.getOpenPaperTradesForStrategy(strategy.id)
            .filter { it.symbol.equals(symbol, ignoreCase = true) }
        for (rawTrade in openTrades) {
            // 1. Evaluate Move-to-Breakeven and one-way Trailing Stop ratchet before SL/TP hit check
            var trade = rawTrade
            val protection = BotTradeRiskEngine.evaluateProtection(
                trade = trade,
                currentPrice = latestPrice,
                trailingStopPoints = strategy.trailingStopPoints,
                breakevenTriggerPoints = strategy.breakevenTriggerPoints,
                breakevenOffsetPoints = strategy.breakevenOffsetPoints
            )
            if (protection != null) {
                trade = trade.copy(stopLossPrice = protection.newStopLoss)
                repository.savePaperTrade(trade)
                onBotPaperPortfolioChanged?.invoke()
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "INFO",
                        instrument = symbol,
                        timeframe = trade.timeframe,
                        signal = protection.kind.name,
                        message = protection.message,
                        timestampEpochMs = nowMillis
                    )
                )
                if (strategy.notifyOnTradeFill) {
                    alertCoordinator.onBotTradeEvent(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        eventKind = protection.kind.name,
                        symbol = symbol,
                        timeframe = trade.timeframe,
                        direction = trade.direction,
                        price = latestPrice,
                        detail = protection.message,
                        stopLossPrice = protection.newStopLoss,
                        takeProfitPrice = trade.takeProfitPrice,
                        priority = AlertPriority.MEDIUM
                    )
                }
            }

            // 2. Check Stop Loss / Take Profit hit
            val isBuy = trade.direction.equals("BUY", ignoreCase = true)
            val slHit = trade.stopLossPrice != null && ((isBuy && latestPrice <= trade.stopLossPrice) || (!isBuy && latestPrice >= trade.stopLossPrice))
            val tpHit = trade.takeProfitPrice != null && ((isBuy && latestPrice >= trade.takeProfitPrice) || (!isBuy && latestPrice <= trade.takeProfitPrice))
            if (slHit || tpHit) {
                val exitPrice = if (slHit) trade.stopLossPrice else trade.takeProfitPrice ?: latestPrice
                val mult = StrategyBacktester.computePnlMultiplier(symbol, trade.lotSize)
                val pnl = StrategyBacktester.computeTradePnl(trade.direction, trade.entryPrice, exitPrice, mult)
                repository.savePaperTrade(
                    trade.copy(
                        exitPrice = exitPrice,
                        profitLossUsd = pnl,
                        status = "CLOSED",
                        closedAtEpochMs = nowMillis
                    )
                )
                onBotPaperTradeClosed?.invoke(pnl)
                val exitOutcome = resolveGapExitOutcome(slHit = slHit, tpHit = tpHit)
                val closeMsg = "${exitOutcome.label} hit on ${trade.direction} #${trade.id} @ ${SmartAlertEngine.formatPrice(exitPrice)} (${String.format(Locale.US, "%+.2f", pnl)} USD)"
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = if (pnl >= 0.0) "SIGNAL" else "WARN",
                        instrument = symbol,
                        timeframe = trade.timeframe,
                        signal = exitOutcome.signal,
                        message = closeMsg,
                        timestampEpochMs = nowMillis
                    )
                )
                if (strategy.notifyOnTradeFill) {
                    alertCoordinator.onBotTradeEvent(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        eventKind = exitOutcome.eventKind,
                        symbol = symbol,
                        timeframe = trade.timeframe,
                        direction = trade.direction,
                        price = exitPrice,
                        detail = closeMsg,
                        priority = AlertPriority.HIGH
                    )
                }
            }
        }
    }

    private suspend fun handlePaperTradeSignal(
        strategy: CustomStrategyEntity,
        symbol: String,
        timeframe: String,
        displayTimeframe: String,
        signal: String,
        price: Double,
        sl: Double?,
        tp: Double?,
        reason: String,
        candles: List<OhlcvCandle>,
        spreadPoints: Double,
        enginePrefs: com.sidecandle.app.domain.EnginePreferences,
        nowMillis: Long
    ) {
        val openTrades = repository.getOpenPaperTradesForStrategy(strategy.id)
            .filter { it.symbol.equals(symbol, ignoreCase = true) }

        // Close opposite direction paper trades first
        var alreadySameDirection = false
        var closedPnlSum = 0.0
        var closedAny = false
        for (open in openTrades) {
            if (open.direction.equals(signal, ignoreCase = true)) {
                alreadySameDirection = true
            } else {
                val mult = StrategyBacktester.computePnlMultiplier(symbol, open.lotSize)
                val pnl = StrategyBacktester.computeTradePnl(open.direction, open.entryPrice, price, mult)
                repository.savePaperTrade(
                    open.copy(
                        exitPrice = price,
                        profitLossUsd = pnl,
                        status = "CLOSED",
                        closedAtEpochMs = nowMillis
                    )
                )
                closedPnlSum += pnl
                closedAny = true
                val closeMsg = "Closed ${open.direction} #${open.id} @ ${SmartAlertEngine.formatPrice(price)} (${String.format(Locale.US, "%+.2f", pnl)} USD)"
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "INFO",
                        instrument = symbol,
                        timeframe = timeframe,
                        signal = "CLOSE",
                        message = closeMsg,
                        timestampEpochMs = nowMillis
                    )
                )
                if (strategy.notifyOnTradeFill) {
                    alertCoordinator.onBotTradeEvent(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        eventKind = "CLOSED",
                        symbol = symbol,
                        timeframe = displayTimeframe,
                        direction = open.direction,
                        price = price,
                        detail = closeMsg,
                        priority = AlertPriority.MEDIUM
                    )
                }
            }
        }
        if (closedAny) {
            onBotPaperTradeClosed?.invoke(closedPnlSum)
        }

        if (!alreadySameDirection) {
            val actionType = if (signal.equals("BUY", ignoreCase = true)) BotOrderActionType.BUY else BotOrderActionType.SELL
            val ctx = buildBotContext(strategy, symbol, timeframe, candles, price, spreadPoints, nowMillis)
            val riskCheck = enforceEngineRiskFirewall(
                strategy = strategy,
                action = BotOrderAction(
                    type = actionType,
                    symbol = symbol,
                    lot = strategy.lotSize,
                    sl = sl,
                    tp = tp,
                    comment = reason
                ),
                symbol = symbol,
                spreadPoints = spreadPoints,
                account = ctx.account,
                enginePrefs = enginePrefs,
                nowMillis = nowMillis
            )
            if (riskCheck.rejectedReason != null) {
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "WARN",
                        instrument = symbol,
                        timeframe = timeframe,
                        signal = "RISK_BLOCK",
                        message = riskCheck.rejectedReason,
                        timestampEpochMs = nowMillis
                    )
                )
                if (riskCheck.autoStopBot) {
                    repository.setBotLifecycleState(
                        id = strategy.id,
                        enabled = false,
                        isPaused = false,
                        runtimeStatus = CustomStrategyRuntimeStatus.AUTO_STOPPED.name,
                        errorLine = null,
                        errorReport = riskCheck.rejectedReason
                    )
                    alertCoordinator.onSystemWarning(
                        eventKey = "BOT_MAX_DAILY_LOSS_${strategy.id}",
                        title = "Bot Auto-Stopped (Risk Limit): ${strategy.name}",
                        reason = riskCheck.rejectedReason,
                        instrument = symbol,
                        timeframe = displayTimeframe,
                        priority = AlertPriority.HIGH
                    )
                }
                return
            }

            repository.savePaperTrade(
                PaperTradeEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    symbol = symbol,
                    timeframe = timeframe,
                    direction = signal,
                    entryPrice = price,
                    lotSize = strategy.lotSize,
                    stopLossPrice = sl,
                    takeProfitPrice = tp,
                    reason = reason,
                    status = "OPEN",
                    openedAtEpochMs = nowMillis
                )
            )
            onBotPaperPortfolioChanged?.invoke()
            val openDetail = "PAPER $signal ${strategy.lotSize} lot @ ${SmartAlertEngine.formatPrice(price)}" +
                (sl?.let { " | SL ${SmartAlertEngine.formatPrice(it)}" } ?: "") +
                (tp?.let { " | TP ${SmartAlertEngine.formatPrice(it)}" } ?: "")
            repository.appendCustomStrategyLog(
                CustomStrategyLogEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    level = "SIGNAL",
                    instrument = symbol,
                    timeframe = timeframe,
                    signal = signal,
                    message = openDetail,
                    timestampEpochMs = nowMillis
                )
            )
            repository.appendLog(
                LogLevel.INFO,
                "PAPER_TRADE",
                "[${strategy.name}] Opened PAPER $signal on $symbol ($timeframe) @ ${SmartAlertEngine.formatPrice(price)} (${strategy.lotSize} lot)."
            )
            if (strategy.notifyOnTradeFill) {
                alertCoordinator.onBotTradeEvent(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    eventKind = "OPEN",
                    symbol = symbol,
                    timeframe = displayTimeframe,
                    direction = signal,
                    price = price,
                    detail = openDetail,
                    stopLossPrice = sl,
                    takeProfitPrice = tp,
                    priority = AlertPriority.HIGH
                )
            }
        }
    }

    private suspend fun handleLiveRiskGateCheck(
        strategy: CustomStrategyEntity,
        symbol: String,
        timeframe: String,
        signal: String,
        sl: Double?,
        tp: Double?,
        enginePrefs: com.sidecandle.app.domain.EnginePreferences,
        tradesSnapshot: List<com.sidecandle.app.db.TradeHistoryEntity>,
        nowMillis: Long
    ): Boolean {
        if (!strategy.liveModeConfirmed) {
            val msg = "Live execution blocked for '${strategy.name}': explicit Live Trading user confirmation is required."
            repository.appendLog(LogLevel.WARN, "RISK", msg)
            repository.appendCustomStrategyLog(
                CustomStrategyLogEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    level = "WARN",
                    instrument = symbol,
                    timeframe = timeframe,
                    signal = signal,
                    message = msg,
                    timestampEpochMs = nowMillis
                )
            )
            return false
        }

        val todayUtc = LocalDate.now(ZoneOffset.UTC)
        val todayTrades = tradesSnapshot.filter {
            Instant.ofEpochMilli(it.executedAtEpochMs).atOffset(ZoneOffset.UTC).toLocalDate() == todayUtc
        }
        val openCount = openPositionsProvider?.invoke(null)?.size
            ?: tradesSnapshot.count { it.status.equals("OPEN", ignoreCase = true) }
        val dailyLoss = todayTrades.mapNotNull { it.profitLossUsd }.filter { it < 0.0 }.sumOf { -it }

        // Enforce native RiskManager limits — custom code can NEVER bypass lot size, SL/TP, or trading locks
        val auth = riskManager.authorizeOrder(
            request = TradingOrderRequest(
                idempotencyKey = "custom_${strategy.id}_${symbol}_${nowMillis / 30_000L}_$signal",
                action = OrderActionType.OPEN,
                symbol = symbol,
                direction = signal,
                lotSize = strategy.lotSize.coerceAtMost(enginePrefs.riskSettings.maxLotSize),
                stopLoss = sl,
                takeProfit = tp,
                terminal = enginePrefs.selectedTerminal,
                accountMode = enginePrefs.accountMode
            ),
            riskSettings = enginePrefs.riskSettings,
            openPositionsCount = openCount,
            dailyTradesCount = todayTrades.size,
            dailyLossUsd = dailyLoss,
            realModeDoubleConfirmed = enginePrefs.realModeDoubleConfirmed
        )

        return when (auth) {
            is OrderAuthorizationResult.Allowed -> {
                val msg = "RiskManager authorized $signal intent for '${strategy.name}' on $symbol (${strategy.lotSize} lot, ${enginePrefs.selectedTerminal.displayName} ${enginePrefs.accountMode.label}). Ready for broker confirmation."
                repository.appendLog(LogLevel.INFO, "RISK", msg)
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "INFO",
                        instrument = symbol,
                        timeframe = timeframe,
                        signal = signal,
                        message = msg,
                        timestampEpochMs = nowMillis
                    )
                )
                true
            }
            is OrderAuthorizationResult.Rejected -> {
                repository.appendLog(LogLevel.WARN, "RISK", "[${strategy.name}] ${auth.reason}")
                repository.appendCustomStrategyLog(
                    CustomStrategyLogEntity(
                        strategyId = strategy.id,
                        strategyName = strategy.name,
                        level = "WARN",
                        instrument = symbol,
                        timeframe = timeframe,
                        signal = signal,
                        message = auth.reason,
                        timestampEpochMs = nowMillis
                    )
                )
                false
            }
        }
    }

    /**
     * Runs a historical backtest inside the isolated `:strategy_sandbox` process, saves the
     * [BacktestReportEntity] to Room, and updates summary performance metrics on the strategy.
     */
    suspend fun runIsolatedBacktest(
        strategy: CustomStrategyEntity,
        symbol: String,
        timeframe: String,
        datasetLabel: String,
        candles: List<OhlcvCandle>
    ): BacktestResult {
        val result = sandboxClient.runBacktest(
            strategyName = strategy.name,
            code = strategy.code,
            language = StrategyLanguage.fromRaw(strategy.language),
            symbol = symbol,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            candles = candles,
            stopLossPoints = strategy.stopLossPoints,
            takeProfitPoints = strategy.takeProfitPoints,
            lotSize = strategy.lotSize
        )

        if (result.errorMessage == null && strategy.id > 0L) {
            repository.saveBacktestReport(
                BacktestReportEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    symbol = symbol,
                    timeframe = timeframe,
                    datasetLabel = datasetLabel,
                    barsEvaluated = result.barsEvaluated,
                    totalTrades = result.totalTrades,
                    winningTrades = result.winningTrades,
                    losingTrades = result.losingTrades,
                    winRatePercent = result.winRatePercent,
                    netProfitLoss = result.netProfitLoss,
                    maxDrawdownPercent = result.maxDrawdownPercent,
                    profitFactor = result.profitFactor,
                    signalHistorySerialized = OhlcvCsvParser.serializeBacktestTrades(result.trades),
                    equityCurveSerialized = OhlcvCsvParser.serializeEquityCurve(result.equityCurve),
                    executedAtEpochMs = System.currentTimeMillis()
                )
            )
            repository.updateCustomStrategyBacktestSummary(
                id = strategy.id,
                winRate = result.winRatePercent,
                totalTrades = result.totalTrades,
                netPnl = result.netProfitLoss,
                maxDrawdownPct = result.maxDrawdownPercent
            )
            repository.appendCustomStrategyLog(
                CustomStrategyLogEntity(
                    strategyId = strategy.id,
                    strategyName = strategy.name,
                    level = "INFO",
                    instrument = symbol,
                    timeframe = timeframe,
                    signal = "BACKTEST",
                    message = "Backtest '$datasetLabel' (${result.barsEvaluated} bars): ${result.totalTrades} trades, ${String.format(Locale.US, "%.1f", result.winRatePercent)}% win rate, P/L ${String.format(Locale.US, "%+.2f", result.netProfitLoss)}."
                )
            )
        }
        return result
    }

    internal data class GapExitOutcome(
        val label: String,
        val signal: String,
        val eventKind: String
    )

    private fun resolveSpreadPoints(symbol: String, fallback: Double = 12.0): Double {
        val norm = symbol.trim().uppercase(Locale.US)
        latestSpreadBySymbol[norm]?.let { return it }
        latestSpreadBySymbol.entries.firstOrNull { (k, _) ->
            InstrumentSymbolResolver.isSameInstrument(k, norm)
        }?.value?.let { return it }
        return fallback
    }

    companion object {
        internal fun shouldEnforceMarginCheck(
            mode: StrategyExecutionMode,
            accountBalanceUsd: Double
        ): Boolean = mode == StrategyExecutionMode.LIVE_TRADING || accountBalanceUsd > 0.0

        internal fun buildTickThrottleKey(strategyId: Long, symbol: String): String {
            val clean = InstrumentSymbolResolver.toCanonicalChartSymbol(symbol)
            return "$strategyId|$clean"
        }

        internal fun resolveSymbolOrderPrice(
            actionSym: String,
            fallbackPrimarySym: String,
            priceMap: Map<String, Double>,
            fallbackPrimaryPrice: Double
        ): Double? {
            val normAction = actionSym.trim().uppercase(Locale.US)
            priceMap[normAction]?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
            priceMap.entries.firstOrNull { (k, v) ->
                InstrumentSymbolResolver.isSameInstrument(k, normAction) && v.isFinite() && v > 0.0
            }?.value?.let { return it }
            if (InstrumentSymbolResolver.isSameInstrument(normAction, fallbackPrimarySym) &&
                fallbackPrimaryPrice.isFinite() &&
                fallbackPrimaryPrice > 0.0
            ) {
                return fallbackPrimaryPrice
            }
            return null
        }

        /**
         * Conservative Stop-Loss priority on gap candles crossing both SL and TP simultaneously.
         */
        internal fun resolveGapExitOutcome(slHit: Boolean, tpHit: Boolean): GapExitOutcome =
            if (tpHit && !slHit) {
                GapExitOutcome(label = "Take Profit", signal = "TP_HIT", eventKind = "CLOSED_TP")
            } else {
                GapExitOutcome(label = "Stop Loss", signal = "SL_HIT", eventKind = "CLOSED_SL")
            }
    }
}
