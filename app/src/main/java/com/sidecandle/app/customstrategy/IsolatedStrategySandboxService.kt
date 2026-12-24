package com.sidecandle.app.customstrategy

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger

/**
 * Isolated Android process (`android:process=":strategy_sandbox"`) dedicated exclusively
 * to compiling, validating, backtesting, and running user-coded strategies.
 *
 * Security & Stability Guarantees:
 * - User code NEVER executes inside the main UI process.
 * - Executes on a dedicated background HandlerThread inside `:strategy_sandbox`.
 * - Zero file, network, database, or Android hardware access.
 * - Strictly enforces instruction, recursion, memory, and timeout budgets.
 */
class IsolatedStrategySandboxService : Service() {

    private var workerThread: HandlerThread? = null
    private var messenger: Messenger? = null

    override fun onCreate() {
        super.onCreate()
        val thread = HandlerThread("SideCandleStrategySandboxWorker").apply { start() }
        workerThread = thread
        val handler = object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) {
                val replyTo = msg.replyTo ?: return
                val req = msg.data
                when (msg.what) {
                    MSG_EVAL_SINGLE -> handleSingleEval(req, replyTo)
                    MSG_RUN_BACKTEST -> handleBacktest(req, replyTo)
                    MSG_EVAL_MT5_BOT -> handleMt5BotEvent(req, replyTo)
                }
            }
        }
        messenger = Messenger(handler)
    }

    override fun onBind(intent: Intent?): IBinder? = messenger?.binder

    override fun onDestroy() {
        runCatching { workerThread?.quitSafely() }
        workerThread = null
        super.onDestroy()
    }

    private fun handleSingleEval(req: Bundle, replyTo: Messenger) {
        val requestId = req.getString(KEY_REQUEST_ID, "")
        val code = req.getString(KEY_CODE, "")
        val language = StrategyLanguage.fromRaw(req.getString(KEY_LANGUAGE, StrategyLanguage.PYTHON_API.name))
        val symbol = req.getString(KEY_SYMBOL, "XAUUSD")
        val timeframe = req.getString(KEY_TIMEFRAME, "5m")
        val candlesRaw = req.getString(KEY_CANDLES_CSV, "")
        val maxInstr = req.getInt(KEY_MAX_INSTRUCTIONS, 50_000)
        val timeoutMs = req.getLong(KEY_TIMEOUT_MS, 1_500L)

        val candles = OhlcvCsvParser.deserializeCandles(candlesRaw)
        val result = SandboxedScriptEngine.executeSingleBar(
            code = code,
            language = language,
            symbol = symbol,
            timeframe = timeframe,
            candles = candles,
            limits = SandboxExecutionLimits(
                maxInstructions = maxInstr,
                timeoutMs = timeoutMs
            )
        )

        val replyBundle = Bundle().apply {
            putString(KEY_REQUEST_ID, requestId)
            putBoolean(KEY_SUCCESS, result.success)
            putString(KEY_ERROR_CODE, result.errorCode)
            putString(KEY_ERROR_MESSAGE, result.errorMessage)
            putInt(KEY_INSTRUCTIONS, result.instructionsExecuted)
            putLong(KEY_DURATION_MS, result.durationMs)
            putBoolean(KEY_AUTO_STOP, result.autoStopRecommended)
            result.output?.let { out ->
                putString(KEY_OUT_SIGNAL, out.signal)
                putString(KEY_OUT_REASON, out.reason)
                putString(KEY_OUT_MARKET_CONDITION, out.marketCondition)
                putString(KEY_OUT_CHECKING, out.checking)
                putString(KEY_OUT_NEXT_STEP, out.nextStep)
                out.suggestedStopLoss?.let { putDouble(KEY_OUT_SL, it) }
                out.suggestedTakeProfit?.let { putDouble(KEY_OUT_TP, it) }
            }
        }
        val reply = Message.obtain(null, MSG_EVAL_SINGLE_RESULT).apply { data = replyBundle }
        runCatching { replyTo.send(reply) }
    }

    private fun handleBacktest(req: Bundle, replyTo: Messenger) {
        val requestId = req.getString(KEY_REQUEST_ID, "")
        val strategyName = req.getString(KEY_STRATEGY_NAME, "Custom Strategy")
        val code = req.getString(KEY_CODE, "")
        val language = StrategyLanguage.fromRaw(req.getString(KEY_LANGUAGE, StrategyLanguage.PYTHON_API.name))
        val symbol = req.getString(KEY_SYMBOL, "XAUUSD")
        val timeframe = req.getString(KEY_TIMEFRAME, "5m")
        val datasetLabel = req.getString(KEY_DATASET_LABEL, "Dataset")
        val candlesRaw = req.getString(KEY_CANDLES_CSV, "")
        val slPoints = req.getDouble(KEY_SL_POINTS, 250.0)
        val tpPoints = req.getDouble(KEY_TP_POINTS, 500.0)
        val lotSize = req.getDouble(KEY_LOT_SIZE, 0.01)

        val candles = OhlcvCsvParser.deserializeCandles(candlesRaw)
        val result = StrategyBacktester.runBacktest(
            strategyName = strategyName,
            code = code,
            language = language,
            symbol = symbol,
            timeframe = timeframe,
            datasetLabel = datasetLabel,
            candles = candles,
            stopLossPoints = slPoints,
            takeProfitPoints = tpPoints,
            lotSize = lotSize
        )

        val replyBundle = Bundle().apply {
            putString(KEY_REQUEST_ID, requestId)
            putInt(KEY_BT_BARS, result.barsEvaluated)
            putInt(KEY_BT_TOTAL_TRADES, result.totalTrades)
            putInt(KEY_BT_WINS, result.winningTrades)
            putInt(KEY_BT_LOSSES, result.losingTrades)
            putDouble(KEY_BT_WIN_RATE, result.winRatePercent)
            putDouble(KEY_BT_NET_PNL, result.netProfitLoss)
            putDouble(KEY_BT_MAX_DD, result.maxDrawdownPercent)
            putDouble(KEY_BT_PROFIT_FACTOR, result.profitFactor)
            putString(KEY_BT_TRADES_SERIALIZED, OhlcvCsvParser.serializeBacktestTrades(result.trades))
            putString(KEY_BT_EQUITY_SERIALIZED, OhlcvCsvParser.serializeEquityCurve(result.equityCurve))
            putString(KEY_BT_WARNINGS, result.warnings.joinToString("\n"))
            putString(KEY_ERROR_MESSAGE, result.errorMessage)
        }
        val reply = Message.obtain(null, MSG_RUN_BACKTEST_RESULT).apply { data = replyBundle }
        runCatching { replyTo.send(reply) }
    }

    private fun handleMt5BotEvent(req: Bundle, replyTo: Messenger) {
        val requestId = req.getString(KEY_REQUEST_ID, "")
        val code = req.getString(KEY_CODE, "")
        val event = BotLifecycleEvent.fromRaw(req.getString(KEY_BOT_EVENT, BotLifecycleEvent.ON_BAR.name))
        val symbol = req.getString(KEY_SYMBOL, "XAUUSD")
        val timeframe = req.getString(KEY_TIMEFRAME, "5m")
        val candles = OhlcvCsvParser.deserializeCandles(req.getString(KEY_CANDLES_CSV, ""))
        val positions = OhlcvCsvParser.deserializePositions(req.getString(KEY_BOT_POSITIONS, ""))
        val orders = OhlcvCsvParser.deserializeOrders(req.getString(KEY_BOT_ORDERS, ""))
        val stateMap = OhlcvCsvParser.deserializeStringMap(req.getString(KEY_BOT_STATE_MAP, ""))
        val paramsMap = OhlcvCsvParser.deserializeStringMap(req.getString(KEY_BOT_PARAMS_MAP, ""))
        val maxInstr = req.getInt(KEY_MAX_INSTRUCTIONS, 50_000)
        val timeoutMs = req.getLong(KEY_TIMEOUT_MS, 1_500L)

        val tick = if (req.containsKey(KEY_TICK_BID)) {
            BotTickSnapshot(
                symbol = symbol,
                bid = req.getDouble(KEY_TICK_BID, 0.0),
                ask = req.getDouble(KEY_TICK_ASK, 0.0),
                last = req.getDouble(KEY_TICK_LAST, 0.0),
                spreadPoints = req.getDouble(KEY_TICK_SPREAD, 12.0),
                timestampMs = req.getLong(KEY_TICK_TIME, System.currentTimeMillis())
            )
        } else null

        val account = BotAccountSnapshot(
            balance = req.getDouble(KEY_ACC_BALANCE, 10_000.0),
            equity = req.getDouble(KEY_ACC_EQUITY, 10_000.0),
            margin = req.getDouble(KEY_ACC_MARGIN, 0.0),
            freeMargin = req.getDouble(KEY_ACC_FREE_MARGIN, 10_000.0),
            floatingPnl = req.getDouble(KEY_ACC_FLOATING, 0.0)
        )

        val result = Mt5BotSandboxEngine.executeEvent(
            code = code,
            event = event,
            context = BotExecutionContext(
                symbol = symbol,
                timeframe = timeframe,
                candles = candles,
                tick = tick,
                account = account,
                positions = positions,
                orders = orders,
                stateMap = stateMap,
                paramsMap = paramsMap
            ),
            limits = SandboxExecutionLimits(
                maxInstructions = maxInstr,
                timeoutMs = timeoutMs
            )
        )

        val replyBundle = Bundle().apply {
            putString(KEY_REQUEST_ID, requestId)
            putBoolean(KEY_SUCCESS, result.success)
            putString(KEY_ERROR_CODE, result.errorCode)
            putInt(KEY_ERROR_LINE, result.errorLine ?: -1)
            putString(KEY_ERROR_MESSAGE, result.errorMessage)
            putInt(KEY_INSTRUCTIONS, result.instructionsExecuted)
            putLong(KEY_DURATION_MS, result.durationMs)
            putBoolean(KEY_AUTO_STOP, result.autoStopRecommended)
            putString(KEY_BOT_ACTIONS, OhlcvCsvParser.serializeBotActions(result.actions))
            putString(KEY_BOT_LOGS, OhlcvCsvParser.serializeBotLogs(result.logs))
            putString(KEY_BOT_STATE_MAP, OhlcvCsvParser.serializeStringMap(result.updatedStateMap))
            putString(KEY_BOT_PARAMS_MAP, OhlcvCsvParser.serializeStringMap(result.updatedParamsMap))
        }
        val reply = Message.obtain(null, MSG_EVAL_MT5_BOT_RESULT).apply { data = replyBundle }
        runCatching { replyTo.send(reply) }
    }

    companion object {
        const val MSG_EVAL_SINGLE = 101
        const val MSG_EVAL_SINGLE_RESULT = 102
        const val MSG_RUN_BACKTEST = 201
        const val MSG_RUN_BACKTEST_RESULT = 202
        const val MSG_EVAL_MT5_BOT = 301
        const val MSG_EVAL_MT5_BOT_RESULT = 302

        const val KEY_REQUEST_ID = "request_id"
        const val KEY_STRATEGY_NAME = "strategy_name"
        const val KEY_CODE = "code"
        const val KEY_LANGUAGE = "language"
        const val KEY_SYMBOL = "symbol"
        const val KEY_TIMEFRAME = "timeframe"
        const val KEY_DATASET_LABEL = "dataset_label"
        const val KEY_CANDLES_CSV = "candles_csv"
        const val KEY_MAX_INSTRUCTIONS = "max_instructions"
        const val KEY_TIMEOUT_MS = "timeout_ms"
        const val KEY_SL_POINTS = "sl_points"
        const val KEY_TP_POINTS = "tp_points"
        const val KEY_LOT_SIZE = "lot_size"

        const val KEY_SUCCESS = "success"
        const val KEY_ERROR_CODE = "error_code"
        const val KEY_ERROR_LINE = "error_line"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val KEY_INSTRUCTIONS = "instructions"
        const val KEY_DURATION_MS = "duration_ms"
        const val KEY_AUTO_STOP = "auto_stop"
        const val KEY_OUT_SIGNAL = "out_signal"
        const val KEY_OUT_REASON = "out_reason"
        const val KEY_OUT_MARKET_CONDITION = "out_market_condition"
        const val KEY_OUT_CHECKING = "out_checking"
        const val KEY_OUT_NEXT_STEP = "out_next_step"
        const val KEY_OUT_SL = "out_sl"
        const val KEY_OUT_TP = "out_tp"

        const val KEY_BT_BARS = "bt_bars"
        const val KEY_BT_TOTAL_TRADES = "bt_total_trades"
        const val KEY_BT_WINS = "bt_wins"
        const val KEY_BT_LOSSES = "bt_losses"
        const val KEY_BT_WIN_RATE = "bt_win_rate"
        const val KEY_BT_NET_PNL = "bt_net_pnl"
        const val KEY_BT_MAX_DD = "bt_max_dd"
        const val KEY_BT_PROFIT_FACTOR = "bt_profit_factor"
        const val KEY_BT_TRADES_SERIALIZED = "bt_trades_serialized"
        const val KEY_BT_EQUITY_SERIALIZED = "bt_equity_serialized"
        const val KEY_BT_WARNINGS = "bt_warnings"

        // MT5 Bot IPC keys
        const val KEY_BOT_EVENT = "bot_event"
        const val KEY_BOT_POSITIONS = "bot_positions"
        const val KEY_BOT_ORDERS = "bot_orders"
        const val KEY_BOT_STATE_MAP = "bot_state_map"
        const val KEY_BOT_PARAMS_MAP = "bot_params_map"
        const val KEY_BOT_ACTIONS = "bot_actions"
        const val KEY_BOT_LOGS = "bot_logs"
        const val KEY_TICK_BID = "tick_bid"
        const val KEY_TICK_ASK = "tick_ask"
        const val KEY_TICK_LAST = "tick_last"
        const val KEY_TICK_SPREAD = "tick_spread"
        const val KEY_TICK_TIME = "tick_time"
        const val KEY_ACC_BALANCE = "acc_balance"
        const val KEY_ACC_EQUITY = "acc_equity"
        const val KEY_ACC_MARGIN = "acc_margin"
        const val KEY_ACC_FREE_MARGIN = "acc_free_margin"
        const val KEY_ACC_FLOATING = "acc_floating"
    }
}
