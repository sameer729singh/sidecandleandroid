package com.sidecandle.app.ui.autobotresult

import com.sidecandle.app.broker.BrokerInstrumentQuote
import com.sidecandle.app.customstrategy.BotParamInspector
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.PaperTradeEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Real paper-trading implementation of [BotRepository] backed by Side Candle's Room
 * custom strategies, live paper trades, and real-time mark-to-market quotes.
 * Every trade's floating and realized P/L here stays synchronized with Total Equity.
 */
class LiveBotRepository(
    private val repository: SideCandleRepository,
    private val quoteLookup: (String) -> BrokerInstrumentQuote?,
    private val onStartBot: (CustomStrategyEntity) -> Unit,
    private val onStopBot: (CustomStrategyEntity) -> Unit,
    scope: CoroutineScope,
    private val onBotUpdated: ((CustomStrategyEntity) -> Unit)? = null,
    private val onMessage: ((String) -> Unit)? = null
) : BotRepository {

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    private val refreshTick = MutableStateFlow(0L)
    private var latestEntitiesById: Map<String, CustomStrategyEntity> = emptyMap()

    override val bots: StateFlow<List<Bot>> = combine(
        repository.customStrategiesFlow,
        repository.paperTradesFlow,
        refreshTick
    ) { strategies, paperTrades, _ ->
        val tradesByStrategy = paperTrades.groupBy { it.strategyId }
        val entityMap = LinkedHashMap<String, CustomStrategyEntity>(strategies.size)
        val mapped = strategies.map { entity ->
            val key = "live_${entity.id}"
            entityMap[key] = entity
            val rawTrades = tradesByStrategy[entity.id].orEmpty()
                .sortedByDescending { it.closedAtEpochMs ?: it.openedAtEpochMs }
            Bot(
                id = key,
                name = entity.name,
                isRunning = entity.isEnabled && !entity.isPaused,
                lotSize = entity.lotSize,
                maxDailyLoss = entity.maxDailyLossUsd,
                trades = rawTrades.map { mapPaperTrade(it) },
                trailingStopPoints = entity.trailingStopPoints,
                breakevenTriggerPoints = entity.breakevenTriggerPoints,
                breakevenOffsetPoints = entity.breakevenOffsetPoints,
                notifyOnTradeFill = entity.notifyOnTradeFill
            )
        }
        latestEntitiesById = entityMap
        mapped
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    fun notifyPricesUpdated() {
        refreshTick.value = System.nanoTime()
    }

    override suspend fun loadBots() {
        notifyPricesUpdated()
    }

    override suspend fun setBotRunning(botId: String, running: Boolean) {
        val entity = latestEntitiesById[botId] ?: return
        if (running) {
            onStartBot(entity)
        } else {
            onStopBot(entity)
        }
    }

    override suspend fun updateBotSettings(botId: String, lotSize: Double, maxDailyLoss: Double) {
        val validationError = validateRiskInputs(lotSize, maxDailyLoss)
        if (validationError != null) {
            onMessage?.invoke(validationError)
            return
        }
        val entity = latestEntitiesById[botId] ?: return
        var updatedCode = BotParamInspector.updateParam(entity.code, "lots", lotSize.toString())
        updatedCode = BotParamInspector.updateParam(updatedCode, "lot_size", lotSize.toString())
        val updated = entity.copy(
            lotSize = lotSize,
            maxDailyLossUsd = maxDailyLoss,
            code = updatedCode,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.saveCustomStrategy(updated)
        onBotUpdated?.invoke(updated)
        onMessage?.invoke("Saved settings for '${updated.name}'.")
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
        val validationError = validateRiskInputs(lotSize, maxDailyLoss)
        if (validationError != null) {
            onMessage?.invoke(validationError)
            return
        }
        val entity = latestEntitiesById[botId] ?: return
        var updatedCode = BotParamInspector.updateParam(entity.code, "lots", lotSize.toString())
        updatedCode = BotParamInspector.updateParam(updatedCode, "lot_size", lotSize.toString())
        val updated = entity.copy(
            lotSize = lotSize,
            maxDailyLossUsd = maxDailyLoss,
            trailingStopPoints = trailingStopPoints.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
            breakevenTriggerPoints = breakevenTriggerPoints.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
            breakevenOffsetPoints = breakevenOffsetPoints.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
            notifyOnTradeFill = notifyOnTradeFill,
            code = updatedCode,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.saveCustomStrategy(updated)
        onBotUpdated?.invoke(updated)
        onMessage?.invoke("Saved risk settings for '${updated.name}'.")
    }

    companion object {
        internal fun validateRiskInputs(lotSize: Double, maxDailyLoss: Double): String? {
            if (!lotSize.isFinite() || lotSize <= 0.0 || lotSize > 100.0) {
                return "Lot size must be between 0.01 and 100.0."
            }
            if (!maxDailyLoss.isFinite() || maxDailyLoss < 0.0 || maxDailyLoss > 500_000.0) {
                return "Max daily loss must be 0 or greater."
            }
            return null
        }
    }

    private fun mapPaperTrade(trade: PaperTradeEntity): Trade {
        val isOpen = trade.status.equals("OPEN", ignoreCase = true)
        val pnl = if (isOpen) {
            val quote = quoteLookup(trade.symbol)
            val markPrice = when {
                quote != null && trade.direction.equals("BUY", ignoreCase = true) -> quote.bid
                quote != null -> quote.ask
                else -> trade.entryPrice
            }
            val mult = StrategyBacktester.computePnlMultiplier(trade.symbol, trade.lotSize)
            StrategyBacktester.computeTradePnl(trade.direction, trade.entryPrice, markPrice, mult)
        } else {
            trade.profitLossUsd ?: 0.0
        }
        val tsLabel = if (isOpen) {
            "LIVE • Open"
        } else {
            val ts = trade.closedAtEpochMs ?: trade.openedAtEpochMs
            timeFmt.format(Instant.ofEpochMilli(ts))
        }
        return Trade(
            id = "pt_${trade.id}",
            symbol = trade.symbol,
            side = if (trade.direction.equals("SELL", ignoreCase = true)) TradeSide.SELL else TradeSide.BUY,
            profitLossUsd = pnl,
            timestampLabel = tsLabel
        )
    }
}
