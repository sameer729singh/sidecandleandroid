package com.sidecandle.app.ui.autobotresult

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

/**
 * Single demo trade executed by an automated bot.
 * Pure display/demo model — contains no broker credentials or real order keys.
 */
data class Trade(
    val id: String,
    val symbol: String,
    val side: TradeSide,
    val profitLossUsd: Double,
    val timestampLabel: String
)

enum class TradeSide(val label: String) {
    BUY("BUY"),
    SELL("SELL")
}

/**
 * Automated trading bot summary with its demo trade history and risk settings.
 */
data class Bot(
    val id: String,
    val name: String,
    val isRunning: Boolean,
    val lotSize: Double,
    val maxDailyLoss: Double,
    val trades: List<Trade>,
    val trailingStopPoints: Double = 0.0,
    val breakevenTriggerPoints: Double = 0.0,
    val breakevenOffsetPoints: Double = 2.0,
    val notifyOnTradeFill: Boolean = true
) {
    val totalProfitLoss: Double
        get() = trades.sumOf { it.profitLossUsd }

    val totalTrades: Int
        get() = trades.size

    val wins: Int
        get() = trades.count { it.profitLossUsd > 0.0 }

    val losses: Int
        get() = trades.count { it.profitLossUsd < 0.0 }

    val winRatePercent: Int
        get() = if (trades.isEmpty()) 0 else ((wins.toDouble() / trades.size) * 100.0).roundToInt()

    val isProfit: Boolean
        get() = totalProfitLoss >= 0.0

    val lastFiveTrades: List<Trade>
        get() = trades.take(5)
}

/**
 * Filter chips shown on the Auto Bot Result main list.
 */
enum class BotResultFilter(val label: String) {
    ALL("All"),
    PROFIT("Profit"),
    LOSS("Loss")
}

/**
 * Selects between the user's real live paper bots (synced with Total Equity)
 * and the isolated fake demo dataset.
 */
enum class BotResultSource(val label: String) {
    LIVE("Live Bots"),
    DEMO("Demo")
}

/**
 * Repository contract so a real backend or local DB can replace [FakeBotRepository] later
 * without changing the ViewModel or Compose UI.
 */
interface BotRepository {
    val bots: StateFlow<List<Bot>>
    suspend fun loadBots()
    suspend fun setBotRunning(botId: String, running: Boolean)
    suspend fun updateBotSettings(botId: String, lotSize: Double, maxDailyLoss: Double)
    suspend fun updateBotRiskSettings(
        botId: String,
        lotSize: Double,
        maxDailyLoss: Double,
        trailingStopPoints: Double,
        breakevenTriggerPoints: Double,
        breakevenOffsetPoints: Double,
        notifyOnTradeFill: Boolean
    ) {
        updateBotSettings(botId, lotSize, maxDailyLoss)
    }
}

/**
 * Lightweight in-memory demo repository returning 6 sample bots with fake trades.
 * Never connects to any real broker or real money.
 */
class FakeBotRepository : BotRepository {

    private val _bots = MutableStateFlow<List<Bot>>(emptyList())
    override val bots: StateFlow<List<Bot>> = _bots.asStateFlow()

    override suspend fun loadBots() {
        if (_bots.value.isNotEmpty()) return
        _bots.value = buildDemoBots()
    }

    override suspend fun setBotRunning(botId: String, running: Boolean) {
        _bots.update { list ->
            list.map { bot ->
                if (bot.id == botId) bot.copy(isRunning = running) else bot
            }
        }
    }

    override suspend fun updateBotSettings(botId: String, lotSize: Double, maxDailyLoss: Double) {
        _bots.update { list ->
            list.map { bot ->
                if (bot.id == botId) {
                    bot.copy(lotSize = lotSize, maxDailyLoss = maxDailyLoss)
                } else {
                    bot
                }
            }
        }
    }

    override suspend fun updateBotRiskSettings(
        botId: String,
        lotSize: Double,
        maxDailyLoss: Double,
        trailingStopPoints: Double,
        breakevenTriggerPoints: Double,
        breakevenOffsetPoints: Double,
        notifyOnTradeFill: Boolean
    ) {
        _bots.update { list ->
            list.map { bot ->
                if (bot.id == botId) {
                    bot.copy(
                        lotSize = lotSize,
                        maxDailyLoss = maxDailyLoss,
                        trailingStopPoints = trailingStopPoints,
                        breakevenTriggerPoints = breakevenTriggerPoints,
                        breakevenOffsetPoints = breakevenOffsetPoints,
                        notifyOnTradeFill = notifyOnTradeFill
                    )
                } else {
                    bot
                }
            }
        }
    }

    private fun buildDemoBots(): List<Bot> = listOf(
        Bot(
            id = "bot_gold_ema",
            name = "Gold EMA Crossover",
            isRunning = true,
            lotSize = 0.10,
            maxDailyLoss = 250.0,
            trades = listOf(
                Trade("t1", "XAUUSD", TradeSide.BUY, 148.50, "Today 14:20"),
                Trade("t2", "XAUUSD", TradeSide.SELL, 92.00, "Today 11:05"),
                Trade("t3", "XAUUSD", TradeSide.BUY, -41.20, "Today 08:40"),
                Trade("t4", "XAUUSD", TradeSide.BUY, 185.40, "Yesterday 19:15"),
                Trade("t5", "XAUUSD", TradeSide.SELL, 64.80, "Yesterday 15:30"),
                Trade("t6", "XAUUSD", TradeSide.BUY, -28.00, "Yesterday 10:10"),
                Trade("t7", "XAUUSD", TradeSide.SELL, 112.10, "Mon 16:45")
            )
        ),
        Bot(
            id = "bot_eur_rsi",
            name = "EURUSD RSI Reversion",
            isRunning = true,
            lotSize = 0.05,
            maxDailyLoss = 150.0,
            trades = listOf(
                Trade("t8", "EURUSD", TradeSide.SELL, 54.30, "Today 13:50"),
                Trade("t9", "EURUSD", TradeSide.BUY, 38.90, "Today 09:30"),
                Trade("t10", "EURUSD", TradeSide.SELL, -19.50, "Yesterday 20:10"),
                Trade("t11", "EURUSD", TradeSide.BUY, 71.20, "Yesterday 14:05"),
                Trade("t12", "EURUSD", TradeSide.BUY, 44.60, "Yesterday 07:45"),
                Trade("t13", "EURUSD", TradeSide.SELL, 29.00, "Mon 18:00")
            )
        ),
        Bot(
            id = "bot_btc_grid",
            name = "BTC Smart Grid",
            isRunning = false,
            lotSize = 0.02,
            maxDailyLoss = 300.0,
            trades = listOf(
                Trade("t14", "BTCUSD", TradeSide.BUY, -84.40, "Today 12:15"),
                Trade("t15", "BTCUSD", TradeSide.SELL, -62.10, "Today 07:55"),
                Trade("t16", "BTCUSD", TradeSide.BUY, 45.00, "Yesterday 22:30"),
                Trade("t17", "BTCUSD", TradeSide.SELL, -95.80, "Yesterday 17:10"),
                Trade("t18", "BTCUSD", TradeSide.BUY, 31.20, "Yesterday 11:40"),
                Trade("t19", "BTCUSD", TradeSide.SELL, -22.50, "Mon 21:05")
            )
        ),
        Bot(
            id = "bot_us30_breakout",
            name = "US30 NY Breakout",
            isRunning = true,
            lotSize = 0.05,
            maxDailyLoss = 400.0,
            trades = listOf(
                Trade("t20", "US30", TradeSide.BUY, 210.00, "Today 15:05"),
                Trade("t21", "US30", TradeSide.SELL, -75.00, "Today 13:40"),
                Trade("t22", "US30", TradeSide.BUY, 165.50, "Yesterday 15:10"),
                Trade("t23", "US30", TradeSide.BUY, 98.00, "Yesterday 14:00"),
                Trade("t24", "US30", TradeSide.SELL, -52.40, "Mon 15:25"),
                Trade("t25", "US30", TradeSide.BUY, 124.90, "Mon 14:15")
            )
        ),
        Bot(
            id = "bot_gbp_scalp",
            name = "GBPUSD London Scalp",
            isRunning = false,
            lotSize = 0.08,
            maxDailyLoss = 180.0,
            trades = listOf(
                Trade("t26", "GBPUSD", TradeSide.SELL, -48.60, "Today 10:15"),
                Trade("t27", "GBPUSD", TradeSide.BUY, -36.20, "Today 08:20"),
                Trade("t28", "GBPUSD", TradeSide.SELL, 27.40, "Yesterday 10:45"),
                Trade("t29", "GBPUSD", TradeSide.BUY, -55.10, "Yesterday 09:05"),
                Trade("t30", "GBPUSD", TradeSide.SELL, 19.80, "Mon 11:30"),
                Trade("t31", "GBPUSD", TradeSide.BUY, -31.00, "Mon 08:50")
            )
        ),
        Bot(
            id = "bot_usdjpy_trend",
            name = "USDJPY Trend Rider",
            isRunning = true,
            lotSize = 0.04,
            maxDailyLoss = 200.0,
            trades = listOf(
                Trade("t32", "USDJPY", TradeSide.BUY, 66.20, "Today 11:45"),
                Trade("t33", "USDJPY", TradeSide.BUY, 49.80, "Yesterday 18:20"),
                Trade("t34", "USDJPY", TradeSide.SELL, -24.00, "Yesterday 12:15"),
                Trade("t35", "USDJPY", TradeSide.BUY, 83.50, "Mon 16:00"),
                Trade("t36", "USDJPY", TradeSide.BUY, 34.10, "Mon 09:20")
            )
        )
    )
}
