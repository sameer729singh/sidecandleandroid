package com.sidecandle.app.customstrategy

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * IPC client for communicating with [IsolatedStrategySandboxService] running in `:strategy_sandbox`.
 *
 * Guarantees:
 * - Never executes user strategy code inside the UI process.
 * - Enforces hard wall-clock watchdogs on every IPC call.
 * - Automatically detects sandbox disconnects/crashes and recommends auto-stopping offending strategies.
 */
class IsolatedSandboxClient(
    private val context: Context
) {
    private val bindMutex = Mutex()
    private val replyThread = HandlerThread("SideCandleSandboxReply").apply { start() }
    private val pendingReplies = ConcurrentHashMap<String, CompletableDeferred<Bundle>>()

    @Volatile
    private var serviceMessenger: Messenger? = null
    @Volatile
    private var connectionDeferred: CompletableDeferred<Messenger?>? = null

    private val replyMessenger = Messenger(
        object : Handler(replyThread.looper) {
            override fun handleMessage(msg: Message) {
                val bundle = msg.data ?: return
                val id = bundle.getString(IsolatedStrategySandboxService.KEY_REQUEST_ID) ?: return
                pendingReplies.remove(id)?.complete(bundle)
            }
        }
    )

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val m = Messenger(service)
            serviceMessenger = m
            connectionDeferred?.complete(m)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleSandboxLost("Isolated strategy sandbox process terminated unexpectedly. Strategy auto-stopped.")
        }

        override fun onBindingDied(name: ComponentName?) {
            handleSandboxLost("Isolated strategy sandbox binding died unexpectedly. Rebinding on next run.")
        }
    }

    private fun handleSandboxLost(reason: String) {
        serviceMessenger = null
        connectionDeferred?.complete(null)
        connectionDeferred = null
        val crashedIds = pendingReplies.keys.toList()
        crashedIds.forEach { key ->
            pendingReplies.remove(key)?.complete(
                Bundle().apply {
                    putString(IsolatedStrategySandboxService.KEY_REQUEST_ID, key)
                    putBoolean(IsolatedStrategySandboxService.KEY_SUCCESS, false)
                    putString(IsolatedStrategySandboxService.KEY_ERROR_CODE, "SANDBOX_DISCONNECTED")
                    putString(IsolatedStrategySandboxService.KEY_ERROR_MESSAGE, reason)
                    putBoolean(IsolatedStrategySandboxService.KEY_AUTO_STOP, true)
                }
            )
        }
    }

    private suspend fun ensureBound(): Messenger? = bindMutex.withLock {
        serviceMessenger?.let { return it }
        val deferred = CompletableDeferred<Messenger?>()
        connectionDeferred = deferred
        val intent = Intent(context, IsolatedStrategySandboxService::class.java)
        val bound = runCatching {
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            connectionDeferred = null
            return null
        }
        val result = withTimeoutOrNull(3_000L) { deferred.await() }
        if (result == null) {
            connectionDeferred = null
            runCatching { context.unbindService(serviceConnection) }
        }
        return result
    }

    suspend fun evaluateSingleBar(
        code: String,
        language: StrategyLanguage,
        symbol: String,
        timeframe: String,
        candles: List<OhlcvCandle>,
        limits: SandboxExecutionLimits = SandboxExecutionLimits()
    ): SandboxExecutionResult {
        val startMs = System.currentTimeMillis()
        val remote = ensureBound() ?: return SandboxExecutionResult(
            success = false,
            errorCode = "SANDBOX_UNAVAILABLE",
            errorMessage = "Could not bind to isolated :strategy_sandbox process. Strategy not executed in UI process.",
            durationMs = System.currentTimeMillis() - startMs,
            autoStopRecommended = true
        )

        val reqId = UUID.randomUUID().toString()
        val replyDeferred = CompletableDeferred<Bundle>()
        pendingReplies[reqId] = replyDeferred

        val msg = Message.obtain(null, IsolatedStrategySandboxService.MSG_EVAL_SINGLE).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putString(IsolatedStrategySandboxService.KEY_REQUEST_ID, reqId)
                putString(IsolatedStrategySandboxService.KEY_CODE, code)
                putString(IsolatedStrategySandboxService.KEY_LANGUAGE, language.name)
                putString(IsolatedStrategySandboxService.KEY_SYMBOL, symbol)
                putString(IsolatedStrategySandboxService.KEY_TIMEFRAME, timeframe)
                putString(IsolatedStrategySandboxService.KEY_CANDLES_CSV, OhlcvCsvParser.serializeCandles(candles.takeLast(600)))
                putInt(IsolatedStrategySandboxService.KEY_MAX_INSTRUCTIONS, limits.maxInstructions)
                putLong(IsolatedStrategySandboxService.KEY_TIMEOUT_MS, limits.timeoutMs)
            }
        }

        val sent = runCatching { remote.send(msg); true }.getOrDefault(false)
        if (!sent) {
            pendingReplies.remove(reqId)
            serviceMessenger = null
            return SandboxExecutionResult(
                success = false,
                errorCode = "IPC_SEND_FAILED",
                errorMessage = "Failed to dispatch strategy to isolated sandbox.",
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }

        val watchdogMs = (limits.timeoutMs + 1_200L).coerceAtLeast(2_000L)
        val bundle = withTimeoutOrNull(watchdogMs) { replyDeferred.await() }
        if (bundle == null) {
            pendingReplies.remove(reqId)
            resetSandboxConnection()
            return SandboxExecutionResult(
                success = false,
                errorCode = "WATCHDOG_TIMEOUT",
                errorMessage = "Strategy exceeded hard sandbox watchdog (${watchdogMs}ms). Isolated worker reset and strategy auto-stopped.",
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }

        val ok = bundle.getBoolean(IsolatedStrategySandboxService.KEY_SUCCESS, false)
        val instr = bundle.getInt(IsolatedStrategySandboxService.KEY_INSTRUCTIONS, 0)
        val dur = bundle.getLong(IsolatedStrategySandboxService.KEY_DURATION_MS, System.currentTimeMillis() - startMs)
        if (!ok) {
            return SandboxExecutionResult(
                success = false,
                errorCode = bundle.getString(IsolatedStrategySandboxService.KEY_ERROR_CODE, "SANDBOX_ERROR"),
                errorMessage = bundle.getString(IsolatedStrategySandboxService.KEY_ERROR_MESSAGE, "Strategy failed in sandbox."),
                instructionsExecuted = instr,
                durationMs = dur,
                autoStopRecommended = bundle.getBoolean(IsolatedStrategySandboxService.KEY_AUTO_STOP, true)
            )
        }

        val sl = if (bundle.containsKey(IsolatedStrategySandboxService.KEY_OUT_SL)) {
            bundle.getDouble(IsolatedStrategySandboxService.KEY_OUT_SL)
        } else null
        val tp = if (bundle.containsKey(IsolatedStrategySandboxService.KEY_OUT_TP)) {
            bundle.getDouble(IsolatedStrategySandboxService.KEY_OUT_TP)
        } else null

        return SandboxExecutionResult(
            success = true,
            output = StrategySignalOutput(
                signal = bundle.getString(IsolatedStrategySandboxService.KEY_OUT_SIGNAL, "WAIT"),
                reason = bundle.getString(IsolatedStrategySandboxService.KEY_OUT_REASON, ""),
                marketCondition = bundle.getString(IsolatedStrategySandboxService.KEY_OUT_MARKET_CONDITION, "Neutral"),
                checking = bundle.getString(IsolatedStrategySandboxService.KEY_OUT_CHECKING, ""),
                nextStep = bundle.getString(IsolatedStrategySandboxService.KEY_OUT_NEXT_STEP, ""),
                suggestedStopLoss = sl,
                suggestedTakeProfit = tp,
                instructionsExecuted = instr,
                durationMs = dur
            ),
            instructionsExecuted = instr,
            durationMs = dur
        )
    }

    suspend fun runBacktest(
        strategyName: String,
        code: String,
        language: StrategyLanguage,
        symbol: String,
        timeframe: String,
        datasetLabel: String,
        candles: List<OhlcvCandle>,
        stopLossPoints: Double,
        takeProfitPoints: Double,
        lotSize: Double
    ): BacktestResult {
        val remote = ensureBound() ?: return BacktestResult(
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
            equityCurve = listOf(10_000.0),
            errorMessage = "Could not bind to isolated :strategy_sandbox process for backtesting."
        )

        val reqId = UUID.randomUUID().toString()
        val replyDeferred = CompletableDeferred<Bundle>()
        pendingReplies[reqId] = replyDeferred

        val msg = Message.obtain(null, IsolatedStrategySandboxService.MSG_RUN_BACKTEST).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putString(IsolatedStrategySandboxService.KEY_REQUEST_ID, reqId)
                putString(IsolatedStrategySandboxService.KEY_STRATEGY_NAME, strategyName)
                putString(IsolatedStrategySandboxService.KEY_CODE, code)
                putString(IsolatedStrategySandboxService.KEY_LANGUAGE, language.name)
                putString(IsolatedStrategySandboxService.KEY_SYMBOL, symbol)
                putString(IsolatedStrategySandboxService.KEY_TIMEFRAME, timeframe)
                putString(IsolatedStrategySandboxService.KEY_DATASET_LABEL, datasetLabel)
                putString(IsolatedStrategySandboxService.KEY_CANDLES_CSV, OhlcvCsvParser.serializeCandles(candles.takeLast(1_500)))
                putDouble(IsolatedStrategySandboxService.KEY_SL_POINTS, stopLossPoints)
                putDouble(IsolatedStrategySandboxService.KEY_TP_POINTS, takeProfitPoints)
                putDouble(IsolatedStrategySandboxService.KEY_LOT_SIZE, lotSize)
            }
        }

        val sent = runCatching { remote.send(msg); true }.getOrDefault(false)
        if (!sent) {
            pendingReplies.remove(reqId)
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
                equityCurve = listOf(10_000.0),
                errorMessage = "Failed to send backtest job to isolated sandbox."
            )
        }

        val bundle = withTimeoutOrNull(25_000L) { replyDeferred.await() }
        if (bundle == null) {
            pendingReplies.remove(reqId)
            resetSandboxConnection()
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
                equityCurve = listOf(10_000.0),
                errorMessage = "Backtest exceeded 25s sandbox watchdog and was aborted safely."
            )
        }

        val tradesRaw = bundle.getString(IsolatedStrategySandboxService.KEY_BT_TRADES_SERIALIZED, "")
        val equityRaw = bundle.getString(IsolatedStrategySandboxService.KEY_BT_EQUITY_SERIALIZED, "")
        val warningsRaw = bundle.getString(IsolatedStrategySandboxService.KEY_BT_WARNINGS, "")
        return BacktestResult(
            strategyName = strategyName,
            symbol = symbol,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            barsEvaluated = bundle.getInt(IsolatedStrategySandboxService.KEY_BT_BARS, 0),
            totalTrades = bundle.getInt(IsolatedStrategySandboxService.KEY_BT_TOTAL_TRADES, 0),
            winningTrades = bundle.getInt(IsolatedStrategySandboxService.KEY_BT_WINS, 0),
            losingTrades = bundle.getInt(IsolatedStrategySandboxService.KEY_BT_LOSSES, 0),
            winRatePercent = bundle.getDouble(IsolatedStrategySandboxService.KEY_BT_WIN_RATE, 0.0),
            netProfitLoss = bundle.getDouble(IsolatedStrategySandboxService.KEY_BT_NET_PNL, 0.0),
            maxDrawdownPercent = bundle.getDouble(IsolatedStrategySandboxService.KEY_BT_MAX_DD, 0.0),
            profitFactor = bundle.getDouble(IsolatedStrategySandboxService.KEY_BT_PROFIT_FACTOR, 0.0),
            trades = OhlcvCsvParser.deserializeBacktestTrades(tradesRaw),
            equityCurve = OhlcvCsvParser.deserializeEquityCurve(equityRaw),
            warnings = warningsRaw.split("\n").filter { it.isNotBlank() },
            errorMessage = bundle.getString(IsolatedStrategySandboxService.KEY_ERROR_MESSAGE)
        )
    }

    suspend fun evaluateMt5BotEvent(
        code: String,
        event: BotLifecycleEvent,
        context: BotExecutionContext,
        limits: SandboxExecutionLimits = SandboxExecutionLimits()
    ): BotExecutionResult {
        val startMs = System.currentTimeMillis()
        val remote = ensureBound() ?: return BotExecutionResult(
            success = false,
            errorCode = "SANDBOX_UNAVAILABLE",
            errorMessage = "Could not bind to isolated :strategy_sandbox process. Bot was not executed in UI process.",
            durationMs = System.currentTimeMillis() - startMs,
            autoStopRecommended = true
        )

        val reqId = UUID.randomUUID().toString()
        val replyDeferred = CompletableDeferred<Bundle>()
        pendingReplies[reqId] = replyDeferred

        val msg = Message.obtain(null, IsolatedStrategySandboxService.MSG_EVAL_MT5_BOT).apply {
            replyTo = replyMessenger
            data = Bundle().apply {
                putString(IsolatedStrategySandboxService.KEY_REQUEST_ID, reqId)
                putString(IsolatedStrategySandboxService.KEY_CODE, code)
                putString(IsolatedStrategySandboxService.KEY_BOT_EVENT, event.name)
                putString(IsolatedStrategySandboxService.KEY_SYMBOL, context.symbol)
                putString(IsolatedStrategySandboxService.KEY_TIMEFRAME, context.timeframe)
                putString(IsolatedStrategySandboxService.KEY_CANDLES_CSV, OhlcvCsvParser.serializeCandles(context.candles.takeLast(500)))
                putString(IsolatedStrategySandboxService.KEY_BOT_POSITIONS, OhlcvCsvParser.serializePositions(context.positions))
                putString(IsolatedStrategySandboxService.KEY_BOT_ORDERS, OhlcvCsvParser.serializeOrders(context.orders))
                putString(IsolatedStrategySandboxService.KEY_BOT_STATE_MAP, OhlcvCsvParser.serializeStringMap(context.stateMap))
                putString(IsolatedStrategySandboxService.KEY_BOT_PARAMS_MAP, OhlcvCsvParser.serializeStringMap(context.paramsMap))
                putInt(IsolatedStrategySandboxService.KEY_MAX_INSTRUCTIONS, limits.maxInstructions)
                putLong(IsolatedStrategySandboxService.KEY_TIMEOUT_MS, limits.timeoutMs)
                context.tick?.let { t ->
                    putDouble(IsolatedStrategySandboxService.KEY_TICK_BID, t.bid)
                    putDouble(IsolatedStrategySandboxService.KEY_TICK_ASK, t.ask)
                    putDouble(IsolatedStrategySandboxService.KEY_TICK_LAST, t.last)
                    putDouble(IsolatedStrategySandboxService.KEY_TICK_SPREAD, t.spreadPoints)
                    putLong(IsolatedStrategySandboxService.KEY_TICK_TIME, t.timestampMs)
                }
                putDouble(IsolatedStrategySandboxService.KEY_ACC_BALANCE, context.account.balance)
                putDouble(IsolatedStrategySandboxService.KEY_ACC_EQUITY, context.account.equity)
                putDouble(IsolatedStrategySandboxService.KEY_ACC_MARGIN, context.account.margin)
                putDouble(IsolatedStrategySandboxService.KEY_ACC_FREE_MARGIN, context.account.freeMargin)
                putDouble(IsolatedStrategySandboxService.KEY_ACC_FLOATING, context.account.floatingPnl)
            }
        }

        val sent = runCatching { remote.send(msg); true }.getOrDefault(false)
        if (!sent) {
            pendingReplies.remove(reqId)
            serviceMessenger = null
            return BotExecutionResult(
                success = false,
                errorCode = "IPC_SEND_FAILED",
                errorMessage = "Failed to dispatch bot event to isolated sandbox.",
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }

        val watchdogMs = (limits.timeoutMs + 1_200L).coerceAtLeast(2_000L)
        val bundle = withTimeoutOrNull(watchdogMs) { replyDeferred.await() }
        if (bundle == null) {
            pendingReplies.remove(reqId)
            resetSandboxConnection()
            return BotExecutionResult(
                success = false,
                errorCode = "WATCHDOG_TIMEOUT",
                errorMessage = "Bot exceeded hard sandbox watchdog (${watchdogMs}ms). Isolated worker reset and bot auto-stopped.",
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }

        val errLine = bundle.getInt(IsolatedStrategySandboxService.KEY_ERROR_LINE, -1).takeIf { it > 0 }
        return BotExecutionResult(
            success = bundle.getBoolean(IsolatedStrategySandboxService.KEY_SUCCESS, false),
            actions = OhlcvCsvParser.deserializeBotActions(bundle.getString(IsolatedStrategySandboxService.KEY_BOT_ACTIONS, "")),
            logs = OhlcvCsvParser.deserializeBotLogs(bundle.getString(IsolatedStrategySandboxService.KEY_BOT_LOGS, "")),
            updatedStateMap = OhlcvCsvParser.deserializeStringMap(bundle.getString(IsolatedStrategySandboxService.KEY_BOT_STATE_MAP, "")),
            updatedParamsMap = OhlcvCsvParser.deserializeStringMap(bundle.getString(IsolatedStrategySandboxService.KEY_BOT_PARAMS_MAP, "")),
            errorCode = bundle.getString(IsolatedStrategySandboxService.KEY_ERROR_CODE),
            errorLine = errLine,
            errorMessage = bundle.getString(IsolatedStrategySandboxService.KEY_ERROR_MESSAGE),
            instructionsExecuted = bundle.getInt(IsolatedStrategySandboxService.KEY_INSTRUCTIONS, 0),
            durationMs = bundle.getLong(IsolatedStrategySandboxService.KEY_DURATION_MS, System.currentTimeMillis() - startMs),
            autoStopRecommended = bundle.getBoolean(IsolatedStrategySandboxService.KEY_AUTO_STOP, false)
        )
    }

    private fun resetSandboxConnection() {
        runCatching { context.unbindService(serviceConnection) }
        serviceMessenger = null
        connectionDeferred = null
    }
}
