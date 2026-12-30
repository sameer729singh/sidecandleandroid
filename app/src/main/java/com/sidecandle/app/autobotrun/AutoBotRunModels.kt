package com.sidecandle.app.autobotrun

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class AutoBotSource(val label: String) {
    CUSTOM("MT5 Bot"),
    BUILT_IN("Built-in"),
    EMA_200("EMA Bot"),
    HEDGE_BOT("HedgeBot")
}

enum class AutoBotRunStatus(val label: String) {
    RUNNING("Running"),
    PAUSED("Paused"),
    OFF("Off")
}

enum class AutoBotFilterTab(val label: String) {
    ALL("All"),
    RUNNING("Running"),
    PAUSED("Paused"),
    OFF("Not Running")
}

enum class AutoBotPauseDuration(
    val durationMs: Long,
    val shortLabel: String,
    val buttonLabel: String,
    val description: String
) {
    ONE_MINUTE(
        durationMs = 60_000L,
        shortLabel = "1m",
        buttonLabel = "Pause for 1 min",
        description = "Quick cooldown / candle wait"
    ),
    ONE_HOUR(
        durationMs = 3_600_000L,
        shortLabel = "1h",
        buttonLabel = "Pause for 1 hour",
        description = "Volatility / session break"
    )
}

data class BotPauseRecord(
    val pauseUntilUtcMs: Long,
    val durationLabel: String,
    val pausedAtUtcMs: Long
)

data class AutoBotRunItem(
    val botKey: String,
    val source: AutoBotSource,
    val name: String,
    val symbol: String,
    val timeframe: String,
    val maxLotSize: Double,
    val status: AutoBotRunStatus,
    val pauseUntilUtcMs: Long? = null,
    val pauseDurationLabel: String? = null,
    val lastActivityEpochMs: Long? = null,
    val todayPnlUsd: Double = 0.0,
    val customStrategyId: Long? = null,
    val builtInStrategyId: Long? = null,
    val isLiveExecution: Boolean = false,
    val sizingLabel: String? = null
)

object AutoBotRunKeys {
    fun custom(id: Long): String = "custom:$id"
    fun builtIn(id: Long): String = "builtin:$id"
    const val EMA_200: String = "ema:200"
    const val HEDGE_BOT: String = "hedgebot:main"
}

fun formatCountdownMmSs(remainingMs: Long): String {
    val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

object AutoBotRunMapper {

    fun buildUnifiedList(
        customStrategies: List<CustomStrategyEntity>,
        builtInStrategies: List<StrategyEntity>,
        emaTrendlineState: EmaTrendlineRuntimeState,
        pauseTimers: Map<String, BotPauseRecord>,
        paperTrades: List<PaperTradeEntity>,
        closedBrokerPositions: List<BrokerPositionEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        hedgeBotState: com.sidecandle.app.hedgebot.HedgeBotRuntimeState? = null
    ): List<AutoBotRunItem> {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()

        val pnlByName = mutableMapOf<String, Double>()
        val lastTradeByName = mutableMapOf<String, Long>()

        fun recordTrade(rawName: String, pnl: Double?, timestampMs: Long?, isClosedTodayCandidate: Boolean) {
            val key = rawName.trim().lowercase(Locale.US)
            if (key.isEmpty()) return
            if (timestampMs != null && timestampMs > 0L) {
                val prev = lastTradeByName[key] ?: 0L
                if (timestampMs > prev) lastTradeByName[key] = timestampMs
                if (isClosedTodayCandidate && pnl != null) {
                    val tradeDate = Instant.ofEpochMilli(timestampMs).atZone(zoneId).toLocalDate()
                    if (tradeDate == today) {
                        pnlByName[key] = (pnlByName[key] ?: 0.0) + pnl
                    }
                }
            }
        }

        paperTrades.forEach { trade ->
            val isClosed = trade.status.equals("CLOSED", ignoreCase = true)
            recordTrade(
                rawName = trade.strategyName,
                pnl = trade.profitLossUsd,
                timestampMs = if (isClosed) trade.closedAtEpochMs ?: trade.openedAtEpochMs else trade.openedAtEpochMs,
                isClosedTodayCandidate = isClosed
            )
        }

        closedBrokerPositions.forEach { pos ->
            recordTrade(
                rawName = pos.strategyName,
                pnl = pos.realizedPnlUsd,
                timestampMs = pos.closedAtEpochMs ?: pos.updatedAtEpochMs,
                isClosedTodayCandidate = true
            )
        }

        val items = mutableListOf<AutoBotRunItem>()

        // 1. Dedicated 200 EMA Trendline Breakout bot
        val emaPause = pauseTimers[AutoBotRunKeys.EMA_200]?.takeIf { it.pauseUntilUtcMs > nowEpochMs }
        val emaStatus = when {
            emaPause != null -> AutoBotRunStatus.PAUSED
            emaTrendlineState.isEnabled && emaTrendlineState.isPaused -> AutoBotRunStatus.PAUSED
            emaTrendlineState.isEnabled && !emaTrendlineState.isPaused && !emaTrendlineState.emergencyStopped -> AutoBotRunStatus.RUNNING
            else -> AutoBotRunStatus.OFF
        }
        val emaTodayPnl = emaTrendlineState.closedTrades
            .filter { tr ->
                val ts = tr.closedAtMs ?: tr.openedAtMs
                Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate() == today
            }
            .sumOf { it.realizedPnlUsd }
        val emaLastTs = emaTrendlineState.closedTrades.maxOfOrNull { it.closedAtMs ?: it.openedAtMs }
            ?: emaTrendlineState.lastEvaluatedAtMs.takeIf { it > 0L }
        items.add(
            AutoBotRunItem(
                botKey = AutoBotRunKeys.EMA_200,
                source = AutoBotSource.EMA_200,
                name = "200 EMA Trendline Breakout",
                symbol = emaTrendlineState.config.symbol.ifBlank { "XAUUSD" },
                timeframe = "15m",
                maxLotSize = emaTrendlineState.openTrades.firstOrNull()?.initialLotSize ?: 0.01,
                status = emaStatus,
                pauseUntilUtcMs = emaPause?.pauseUntilUtcMs,
                pauseDurationLabel = emaPause?.durationLabel,
                lastActivityEpochMs = emaLastTs,
                todayPnlUsd = emaTodayPnl,
                isLiveExecution = emaTrendlineState.config.executionMode.name == "LIVE",
                sizingLabel = "Risk ${String.format(Locale.US, "%.1f", emaTrendlineState.config.riskPercentPerTrade)}%"
            )
        )

        // 1b. Dedicated HedgeBot (Manual First Trade + Auto Hedge)
        if (hedgeBotState != null) {
            val hbCfg = hedgeBotState.config
            val hbStatus = when (hedgeBotState.status) {
                com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED -> AutoBotRunStatus.PAUSED
                com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING,
                com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING -> AutoBotRunStatus.RUNNING
                com.sidecandle.app.hedgebot.HedgeBotStatus.OFF -> AutoBotRunStatus.OFF
            }
            val hbLabel = when (hedgeBotState.status) {
                com.sidecandle.app.hedgebot.HedgeBotStatus.ACTIVE_MANAGING -> {
                    val basket = hedgeBotState.activeBasket
                    when {
                        hedgeBotState.activeBaskets.size > 1 ->
                            "${hedgeBotState.activeBaskets.size} GROUPS · ${hedgeBotState.allTrackedLegs.size} legs"
                        basket?.isHedged == true -> "HEDGED · ${basket.totalLegs}/${hbCfg.formatMaxLegsLabel()} legs"
                        else -> "ACTIVE & MANAGING"
                    }
                }
                com.sidecandle.app.hedgebot.HedgeBotStatus.WAITING -> "WAITING (Manual Leg 1)"
                com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED -> "PAUSED"
                com.sidecandle.app.hedgebot.HedgeBotStatus.OFF -> "Max ${hbCfg.formatMaxLegsLabel()} legs · ${hbCfg.formatTriggerLabel()}"
            }
            items.add(
                AutoBotRunItem(
                    botKey = AutoBotRunKeys.HEDGE_BOT,
                    source = AutoBotSource.HEDGE_BOT,
                    name = "HedgeBot · Manual First",
                    symbol = hbCfg.symbol,
                    timeframe = hbCfg.timeframe,
                    maxLotSize = hbCfg.maxTotalBasketLots,
                    status = hbStatus,
                    pauseUntilUtcMs = hbCfg.pauseUntilUtcMs,
                    pauseDurationLabel = hbCfg.pauseDurationLabel,
                    lastActivityEpochMs = hbCfg.lastUpdatedEpochMs.takeIf { it > 0L },
                    todayPnlUsd = hedgeBotState.activeBasket?.netBasketPnlUsd ?: 0.0,
                    isLiveExecution = false,
                    sizingLabel = hbLabel
                )
            )
        }

        // 2. Custom MT5 Bots
        customStrategies.forEach { strat ->
            val key = AutoBotRunKeys.custom(strat.id)
            val pause = pauseTimers[key]?.takeIf { it.pauseUntilUtcMs > nowEpochMs }
            val status = when {
                pause != null -> AutoBotRunStatus.PAUSED
                strat.isEnabled && strat.isPaused -> AutoBotRunStatus.PAUSED
                strat.isEnabled && !strat.isPaused -> AutoBotRunStatus.RUNNING
                else -> AutoBotRunStatus.OFF
            }
            val normName = strat.name.trim().lowercase(Locale.US)
            val primarySym = strat.instrumentsCsv
                .split(',', ';', ' ')
                .firstOrNull { it.isNotBlank() }
                ?.uppercase(Locale.US)
                ?: "XAUUSD"
            items.add(
                AutoBotRunItem(
                    botKey = key,
                    source = AutoBotSource.CUSTOM,
                    name = strat.name,
                    symbol = primarySym,
                    timeframe = strat.timeframe.ifBlank { "5m" },
                    maxLotSize = strat.lotSize,
                    status = status,
                    pauseUntilUtcMs = pause?.pauseUntilUtcMs,
                    pauseDurationLabel = pause?.durationLabel,
                    lastActivityEpochMs = lastTradeByName[normName] ?: strat.lastExecutedAtEpochMs,
                    todayPnlUsd = pnlByName[normName] ?: 0.0,
                    customStrategyId = strat.id,
                    isLiveExecution = strat.executionMode.equals("LIVE_TRADING", ignoreCase = true)
                )
            )
        }

        // 3. Built-in Strategies (excluding templates)
        builtInStrategies.filter { !it.isTemplate }.forEach { strat ->
            val key = AutoBotRunKeys.builtIn(strat.id)
            val pause = pauseTimers[key]?.takeIf { it.pauseUntilUtcMs > nowEpochMs }
            val status = when {
                pause != null -> AutoBotRunStatus.PAUSED
                strat.isEnabled -> AutoBotRunStatus.RUNNING
                else -> AutoBotRunStatus.OFF
            }
            val normName = strat.name.trim().lowercase(Locale.US)
            items.add(
                AutoBotRunItem(
                    botKey = key,
                    source = AutoBotSource.BUILT_IN,
                    name = strat.name,
                    symbol = strat.symbol.ifBlank { "XAUUSD" },
                    timeframe = strat.timeframe.ifBlank { "5m" },
                    maxLotSize = strat.lotSize,
                    status = status,
                    pauseUntilUtcMs = pause?.pauseUntilUtcMs,
                    pauseDurationLabel = pause?.durationLabel,
                    lastActivityEpochMs = lastTradeByName[normName],
                    todayPnlUsd = pnlByName[normName] ?: 0.0,
                    builtInStrategyId = strat.id,
                    isLiveExecution = false
                )
            )
        }

        return items.sortedWith(
            compareBy<AutoBotRunItem>(
                {
                    when (it.status) {
                        AutoBotRunStatus.RUNNING -> 0
                        AutoBotRunStatus.PAUSED -> 1
                        AutoBotRunStatus.OFF -> 2
                    }
                },
                { it.name.lowercase(Locale.US) }
            )
        )
    }
}
