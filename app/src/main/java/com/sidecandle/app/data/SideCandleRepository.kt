package com.sidecandle.app.data

import com.sidecandle.app.db.AutomationLogDao
import com.sidecandle.app.db.AutomationLogEntity
import com.sidecandle.app.db.BacktestReportDao
import com.sidecandle.app.db.BacktestReportEntity
import com.sidecandle.app.db.BotVersionDao
import com.sidecandle.app.db.BotVersionEntity
import com.sidecandle.app.db.BrokerPositionDao
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.BrokerSignalDao
import com.sidecandle.app.db.BrokerSignalEntity
import com.sidecandle.app.db.CachedCandleDao
import com.sidecandle.app.db.CachedCandleEntity
import com.sidecandle.app.db.ChartConfigDao
import com.sidecandle.app.db.ChartConfigEntity
import com.sidecandle.app.db.ChartDrawingDao
import com.sidecandle.app.db.ChartDrawingEntity
import com.sidecandle.app.db.CustomStrategyDao
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.CustomStrategyLogDao
import com.sidecandle.app.db.CustomStrategyLogEntity
import com.sidecandle.app.db.HedgeBasketDao
import com.sidecandle.app.db.HedgeBasketEntity
import com.sidecandle.app.db.LiveActivityLogDao
import com.sidecandle.app.db.LiveActivityLogEntity
import com.sidecandle.app.db.MarketInstrumentDao
import com.sidecandle.app.db.MarketInstrumentEntity
import com.sidecandle.app.db.MonitoringDiagnosticLogDao
import com.sidecandle.app.db.MonitoringDiagnosticLogEntity
import com.sidecandle.app.db.PaperTradeDao
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.db.RecordedCandleDao
import com.sidecandle.app.db.RecordedCandleEntity
import com.sidecandle.app.db.StrategyDao
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.db.TradeHistoryDao
import com.sidecandle.app.db.TradeHistoryEntity
import com.sidecandle.app.db.TradeSnapshotDao
import com.sidecandle.app.db.TradeSnapshotEntity
import com.sidecandle.app.db.TradingAlertDao
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.domain.DirectionPermission
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.domain.LogicOperator
import com.sidecandle.app.domain.MarketCategory
import com.sidecandle.app.domain.TradingTerminal
import kotlinx.coroutines.flow.Flow

class SideCandleRepository(
    private val chartConfigDao: ChartConfigDao,
    private val strategyDao: StrategyDao,
    private val tradeHistoryDao: TradeHistoryDao,
    private val automationLogDao: AutomationLogDao,
    private val liveActivityLogDao: LiveActivityLogDao,
    private val tradingAlertDao: TradingAlertDao,
    private val customStrategyDao: CustomStrategyDao,
    private val recordedCandleDao: RecordedCandleDao,
    private val backtestReportDao: BacktestReportDao,
    private val paperTradeDao: PaperTradeDao,
    private val customStrategyLogDao: CustomStrategyLogDao,
    private val brokerSignalDao: BrokerSignalDao,
    private val brokerPositionDao: BrokerPositionDao,
    private val marketInstrumentDao: MarketInstrumentDao,
    private val cachedCandleDao: CachedCandleDao,
    private val chartDrawingDao: ChartDrawingDao,
    private val diagnosticLogDao: MonitoringDiagnosticLogDao,
    private val botVersionDao: BotVersionDao,
    private val tradeSnapshotDao: TradeSnapshotDao? = null,
    private val hedgeBasketDao: HedgeBasketDao? = null
) {
    val chartsFlow: Flow<List<ChartConfigEntity>> = chartConfigDao.observeAll()
    val closedHedgeBasketsFlow: Flow<List<HedgeBasketEntity>> =
        hedgeBasketDao?.observeClosedBaskets() ?: kotlinx.coroutines.flow.flowOf(emptyList())
    val strategiesFlow: Flow<List<StrategyEntity>> = strategyDao.observeAll()
    val tradeHistoryFlow: Flow<List<TradeHistoryEntity>> = tradeHistoryDao.observeAll()
    val recentLogsFlow: Flow<List<AutomationLogEntity>> = automationLogDao.observeRecent(80)
    val liveActivityLogsFlow: Flow<List<LiveActivityLogEntity>> = liveActivityLogDao.observeRecent(250)
    val tradingAlertsFlow: Flow<List<TradingAlertEntity>> = tradingAlertDao.observeAll()
    val customStrategiesFlow: Flow<List<CustomStrategyEntity>> = customStrategyDao.observeAll()
    val botVersionsFlow: Flow<List<BotVersionEntity>> = botVersionDao.observeAll()
    val recordedCandlesFlow: Flow<List<RecordedCandleEntity>> = recordedCandleDao.observeRecent()
    val backtestReportsFlow: Flow<List<BacktestReportEntity>> = backtestReportDao.observeAll()
    val paperTradesFlow: Flow<List<PaperTradeEntity>> = paperTradeDao.observeAll()
    val customStrategyLogsFlow: Flow<List<CustomStrategyLogEntity>> = customStrategyLogDao.observeRecent(200)
    val brokerSignalsFlow: Flow<List<BrokerSignalEntity>> = brokerSignalDao.observeAll()
    val allBrokerPositionsFlow: Flow<List<BrokerPositionEntity>> = brokerPositionDao.observeAll()
    val openBrokerPositionsFlow: Flow<List<BrokerPositionEntity>> = brokerPositionDao.observeOpen()
    val closedBrokerPositionsFlow: Flow<List<BrokerPositionEntity>> = brokerPositionDao.observeClosed()
    val marketInstrumentsFlow: Flow<List<MarketInstrumentEntity>> = marketInstrumentDao.observeAll()
    val chartDrawingsFlow: Flow<List<ChartDrawingEntity>> = chartDrawingDao.observeAll()
    val diagnosticLogsFlow: Flow<List<MonitoringDiagnosticLogEntity>> = diagnosticLogDao.observeRecent(200)
    val tradeSnapshotsFlow: Flow<List<TradeSnapshotEntity>> =
        tradeSnapshotDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun seedInitialTemplatesIfEmpty() {
        if (strategyDao.countAll() == 0) {
            strategyDao.upsert(
                StrategyEntity(
                    name = "EMA 9 / EMA 21 Crossover",
                    symbol = "XAUUSD",
                    timeframe = "5m",
                    logicOperator = LogicOperator.AND.name,
                    buyConditions = "EMA 9 crosses above EMA 21",
                    sellConditions = "EMA 9 crosses below EMA 21",
                    lotSize = 0.01,
                    stopLossPoints = 250.0,
                    takeProfitPoints = 500.0,
                    directionPermission = DirectionPermission.BOTH.name,
                    isEnabled = true,
                    isTemplate = true
                )
            )
            strategyDao.upsert(
                StrategyEntity(
                    name = "RSI 14 Oversold / Overbought",
                    symbol = "XAUUSD",
                    timeframe = "5m",
                    logicOperator = LogicOperator.AND.name,
                    buyConditions = "RSI oversold (< 30)",
                    sellConditions = "RSI overbought (> 70)",
                    lotSize = 0.01,
                    stopLossPoints = 200.0,
                    takeProfitPoints = 400.0,
                    directionPermission = DirectionPermission.BOTH.name,
                    isEnabled = true,
                    isTemplate = true
                )
            )
            strategyDao.upsert(
                StrategyEntity(
                    name = "PDH / PDL Breakout",
                    symbol = "XAUUSD",
                    timeframe = "15m",
                    logicOperator = LogicOperator.AND.name,
                    buyConditions = "Price above Previous Day High | Bullish candle confirmation",
                    sellConditions = "Price below Previous Day Low | Bearish candle confirmation",
                    lotSize = 0.01,
                    stopLossPoints = 300.0,
                    takeProfitPoints = 600.0,
                    directionPermission = DirectionPermission.BOTH.name,
                    isEnabled = true,
                    isTemplate = true
                )
            )
            strategyDao.upsert(
                StrategyEntity(
                    name = "Combined EMA 9/21 + RSI Momentum",
                    symbol = "BTCUSDT",
                    timeframe = "5m",
                    logicOperator = LogicOperator.AND.name,
                    buyConditions = "EMA 9 crosses above EMA 21 | RSI above 50 | Bullish candle confirmation",
                    sellConditions = "EMA 9 crosses below EMA 21 | RSI below 50 | Bearish candle confirmation",
                    lotSize = 0.01,
                    stopLossPoints = 250.0,
                    takeProfitPoints = 500.0,
                    directionPermission = DirectionPermission.BOTH.name,
                    isEnabled = true,
                    isTemplate = true
                )
            )
        }

        if (chartConfigDao.countAll() == 0) {
            chartConfigDao.upsert(
                ChartConfigEntity(
                    symbol = "XAUUSD",
                    marketCategory = MarketCategory.GOLD.name,
                    timeframe = "5m",
                    strategyName = "EMA 9 / EMA 21 Crossover",
                    buyConditionsSummary = "EMA 9 > EMA 21 + RSI > 50 + Bullish candle",
                    sellConditionsSummary = "EMA 9 < EMA 21 + RSI < 50 + Bearish candle",
                    directionPermission = DirectionPermission.BOTH.name,
                    lotSize = 0.01,
                    stopLossPoints = 250.0,
                    takeProfitPoints = 500.0,
                    terminal = TradingTerminal.SIDE_CANDLE.name,
                    queuePriority = 1,
                    isEnabled = true
                )
            )
            chartConfigDao.upsert(
                ChartConfigEntity(
                    symbol = "EURUSD",
                    marketCategory = MarketCategory.FOREX.name,
                    timeframe = "15m",
                    strategyName = "EMA 9 / EMA 21 Crossover",
                    buyConditionsSummary = "EMA 9 > EMA 21 + RSI > 50",
                    sellConditionsSummary = "EMA 9 < EMA 21 + RSI < 50",
                    directionPermission = DirectionPermission.BOTH.name,
                    lotSize = 0.01,
                    stopLossPoints = 150.0,
                    takeProfitPoints = 300.0,
                    terminal = TradingTerminal.SIDE_CANDLE.name,
                    queuePriority = 2,
                    isEnabled = true
                )
            )
            chartConfigDao.upsert(
                ChartConfigEntity(
                    symbol = "NIFTY",
                    marketCategory = MarketCategory.NSE.name,
                    timeframe = "15m",
                    strategyName = "PDH / PDL Breakout",
                    buyConditionsSummary = "Native chart monitoring (NSE analysis only)",
                    sellConditionsSummary = "Native chart monitoring (NSE analysis only)",
                    directionPermission = DirectionPermission.BOTH.name,
                    lotSize = 0.01,
                    stopLossPoints = 0.0,
                    takeProfitPoints = 0.0,
                    terminal = TradingTerminal.SIDE_CANDLE.name,
                    queuePriority = 3,
                    isEnabled = false
                )
            )
        }

        val existingCustomBots = customStrategyDao.getAllSnapshot()
        val hasHeikinAshiScalper = existingCustomBots.any {
            it.name.equals("HeikinAshiScalper", ignoreCase = true) ||
                it.code.contains("class HeikinAshiScalperBot")
        }
        if (!hasHeikinAshiScalper) {
            val haTemplate = com.sidecandle.app.customstrategy.CustomStrategyTemplates.ALL
                .first { it.id == com.sidecandle.app.customstrategy.CustomStrategyTemplates.HEIKIN_ASHI_SCALPER_TEMPLATE_ID }
            val now = System.currentTimeMillis()
            val seededId = customStrategyDao.upsert(
                CustomStrategyEntity(
                    name = "HeikinAshiScalper",
                    description = "Ported from HeikinAshiScalper.mq5 — Heikin Ashi flip scalper with flat-candle no-wick, EMA 50 trend filter, flip exit, session hours, and 30-pt spread cap.",
                    language = haTemplate.language.name,
                    instrumentsCsv = "XAUUSD",
                    timeframe = "5m",
                    code = haTemplate.code,
                    executionMode = com.sidecandle.app.customstrategy.StrategyExecutionMode.ALERT_ONLY.name,
                    isEnabled = false,
                    liveModeConfirmed = false,
                    lotSize = 0.01,
                    stopLossPoints = 300.0,
                    takeProfitPoints = 300.0,
                    requireStopLoss = true,
                    maxOpenTrades = 1,
                    maxDailyLossUsd = 250.0,
                    maxSpreadPoints = 30.0,
                    versionNumber = 1,
                    isPaused = false,
                    lastValidationPassed = true,
                    lastValidationSummary = "Compiled 'HeikinAshiScalperBot(Bot)' cleanly. Ready to backtest or run.",
                    lastSignal = "WAIT",
                    lastSignalReason = "Ready on XAUUSD 5m (Alert Only · Connect Exness for Auto-Trade)",
                    lastMarketCondition = "Heikin Ashi + EMA 50",
                    lastCheckingText = "Idle — tap Start or Monitor & Backtest to run HeikinAshiScalper",
                    lastNextStepText = "Wait for flat Heikin Ashi color flip aligned with EMA 50",
                    runtimeStatus = "IDLE",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
            botVersionDao.insert(
                BotVersionEntity(
                    strategyId = seededId,
                    versionNumber = 1,
                    botName = "HeikinAshiScalper",
                    language = haTemplate.language.name,
                    code = haTemplate.code,
                    changeNote = "Imported from HeikinAshiScalper.mq5",
                    createdAtEpochMs = now
                )
            )
        }

        if (automationLogDao.countAll() == 0) {
            appendLog(
                level = LogLevel.INFO,
                category = "ENGINE",
                message = "Side Candle Native Chart & Strategy Engine initialized. Real-time market feed ready; DEMO/Paper mode enforced by default."
            )
        }
    }

    suspend fun getChartsSnapshot(): List<ChartConfigEntity> = chartConfigDao.getAllSnapshot()

    suspend fun getStrategiesSnapshot(): List<StrategyEntity> = strategyDao.getAllSnapshot()

    suspend fun saveChart(chart: ChartConfigEntity): Long = chartConfigDao.upsert(chart)

    suspend fun setChartEnabled(id: Long, enabled: Boolean) = chartConfigDao.setEnabled(id, enabled)

    suspend fun deleteChart(id: Long) = chartConfigDao.deleteById(id)

    suspend fun saveStrategy(strategy: StrategyEntity): Long = strategyDao.upsert(strategy)

    suspend fun duplicateStrategy(source: StrategyEntity): Long {
        return strategyDao.upsert(
            source.copy(
                id = 0L,
                name = "${source.name} (Copy)",
                isEnabled = false,
                isTemplate = false,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun setStrategyEnabled(id: Long, enabled: Boolean) = strategyDao.setEnabled(id, enabled)

    suspend fun deleteStrategy(id: Long) = strategyDao.deleteById(id)

    suspend fun getTradeHistorySnapshot(): List<TradeHistoryEntity> = tradeHistoryDao.getAllSnapshot()

    suspend fun appendLog(level: LogLevel, category: String, message: String) {
        automationLogDao.insert(
            AutomationLogEntity(
                timestampEpochMs = System.currentTimeMillis(),
                level = level.name,
                category = category,
                message = message
            )
        )
    }

    suspend fun clearLogs() = automationLogDao.clearAll()

    suspend fun appendLiveActivity(
        instrument: String = "--",
        strategyName: String = "System",
        eventType: String,
        signalKind: String = "NONE",
        status: String,
        message: String,
        timestampEpochMs: Long = System.currentTimeMillis()
    ) {
        liveActivityLogDao.insert(
            LiveActivityLogEntity(
                timestampEpochMs = timestampEpochMs,
                instrument = instrument.ifBlank { "--" },
                strategyName = strategyName.ifBlank { "System" },
                eventType = eventType,
                signalKind = signalKind,
                status = status,
                message = message
            )
        )
        liveActivityLogDao.trimOld(500)
    }

    suspend fun clearLiveActivityLogs() = liveActivityLogDao.clearAll()

    // --- Trading Alerts CRUD ---

    suspend fun insertTradingAlert(alert: TradingAlertEntity): Long = tradingAlertDao.insert(alert)

    suspend fun getTradingAlertById(id: Long): TradingAlertEntity? = tradingAlertDao.getById(id)

    suspend fun updateTradingAlertStatus(id: Long, status: String, actionTime: Long = System.currentTimeMillis()) {
        tradingAlertDao.updateStatus(id, status, actionTime)
    }

    suspend fun deleteTradingAlert(id: Long) = tradingAlertDao.deleteById(id)

    suspend fun clearAllTradingAlerts() = tradingAlertDao.clearAll()

    // --- Custom Coded Strategies CRUD ---

    suspend fun getCustomStrategiesSnapshot(): List<CustomStrategyEntity> = customStrategyDao.getAllSnapshot()

    suspend fun getCustomStrategyById(id: Long): CustomStrategyEntity? = customStrategyDao.getById(id)

    suspend fun saveCustomStrategy(strategy: CustomStrategyEntity): Long = customStrategyDao.upsert(
        strategy.copy(updatedAtEpochMs = System.currentTimeMillis())
    )

    suspend fun duplicateCustomStrategy(source: CustomStrategyEntity): Long {
        val now = System.currentTimeMillis()
        return customStrategyDao.upsert(
            source.copy(
                id = 0L,
                name = "${source.name} (Copy)",
                executionMode = "ALERT_ONLY",
                isEnabled = false,
                isPaused = false,
                liveModeConfirmed = false,
                versionNumber = 1,
                runtimeStatus = "IDLE",
                lastSignal = "WAIT",
                lastErrorReport = null,
                lastErrorLine = null,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
    }

    suspend fun setCustomStrategyEnabled(id: Long, enabled: Boolean) {
        customStrategyDao.setEnabled(
            id = id,
            enabled = enabled,
            runtimeStatus = if (enabled) "RUNNING" else "STOPPED"
        )
    }

    suspend fun setBotLifecycleState(
        id: Long,
        enabled: Boolean,
        isPaused: Boolean,
        runtimeStatus: String,
        errorLine: Int? = null,
        errorReport: String? = null
    ) {
        customStrategyDao.setLifecycleState(
            id = id,
            enabled = enabled,
            isPaused = isPaused,
            runtimeStatus = runtimeStatus,
            errorLine = errorLine,
            errorReport = errorReport
        )
    }

    suspend fun renameCustomStrategy(id: Long, newName: String) {
        val cleaned = newName.trim().take(100)
        if (cleaned.isNotEmpty()) {
            customStrategyDao.rename(id, cleaned)
        }
    }

    suspend fun recordBotVersionSnapshot(
        strategyId: Long,
        botName: String,
        language: String,
        code: String,
        changeNote: String
    ): BotVersionEntity {
        val nextVer = botVersionDao.getLatestVersionNumber(strategyId) + 1
        val snapshot = BotVersionEntity(
            strategyId = strategyId,
            versionNumber = nextVer,
            botName = botName,
            language = language,
            code = code,
            changeNote = changeNote.take(240),
            createdAtEpochMs = System.currentTimeMillis()
        )
        val insertedId = botVersionDao.insert(snapshot)
        return snapshot.copy(id = insertedId)
    }

    suspend fun updateCustomStrategyTelemetry(
        id: Long,
        signal: String,
        reason: String,
        marketCondition: String,
        checkingText: String,
        nextStepText: String,
        runtimeStatus: String,
        executedAt: Long,
        errorReport: String?,
        isEnabled: Boolean,
        errorLine: Int? = null,
        isPaused: Boolean = false
    ) {
        customStrategyDao.updateRuntimeTelemetry(
            id = id,
            signal = signal,
            reason = reason,
            marketCondition = marketCondition,
            checkingText = checkingText,
            nextStepText = nextStepText,
            runtimeStatus = runtimeStatus,
            executedAt = executedAt,
            errorReport = errorReport,
            isEnabled = isEnabled,
            errorLine = errorLine,
            isPaused = isPaused
        )
    }

    suspend fun updateCustomStrategyBacktestSummary(
        id: Long,
        winRate: Double,
        totalTrades: Int,
        netPnl: Double,
        maxDrawdownPct: Double
    ) {
        customStrategyDao.updateBacktestSummary(
            id = id,
            winRate = winRate,
            totalTrades = totalTrades,
            netPnl = netPnl,
            maxDrawdownPct = maxDrawdownPct
        )
    }

    suspend fun deleteCustomStrategy(id: Long) {
        customStrategyDao.deleteById(id)
        botVersionDao.deleteForStrategy(id)
        backtestReportDao.deleteForStrategy(id)
        paperTradeDao.clearForStrategy(id)
        customStrategyLogDao.clearForStrategy(id)
    }

    // --- Recorded Candles & CSV Datasets ---

    suspend fun upsertLiveCandle(candle: RecordedCandleEntity): Long {
        val existing = recordedCandleDao.findByBucket(candle.symbol, candle.timeframe, candle.openTimeEpochMs)
        return if (existing == null) {
            recordedCandleDao.upsert(candle)
        } else {
            recordedCandleDao.upsert(
                existing.copy(
                    high = maxOf(existing.high, candle.high),
                    low = minOf(existing.low, candle.low),
                    close = candle.close,
                    volume = existing.volume + candle.volume
                )
            )
        }
    }

    suspend fun importCandlesDataset(datasetLabel: String, candles: List<RecordedCandleEntity>) {
        recordedCandleDao.deleteByDataset(datasetLabel)
        recordedCandleDao.insertAll(candles)
    }

    suspend fun getCandlesForSymbolAndTimeframe(symbol: String, timeframe: String): List<RecordedCandleEntity> =
        recordedCandleDao.getCandlesForSymbolAndTimeframe(symbol, timeframe)

    suspend fun getCandlesByDataset(datasetLabel: String): List<RecordedCandleEntity> =
        recordedCandleDao.getCandlesByDataset(datasetLabel)

    suspend fun deleteCandlesDataset(datasetLabel: String) =
        recordedCandleDao.deleteByDataset(datasetLabel)

    // --- Backtest Reports, Paper Trades & Execution Logs ---

    suspend fun saveBacktestReport(report: BacktestReportEntity): Long = backtestReportDao.insert(report)

    suspend fun getOpenPaperTradesForStrategy(strategyId: Long): List<PaperTradeEntity> =
        paperTradeDao.getOpenForStrategy(strategyId)

    suspend fun getAllOpenPaperTrades(): List<PaperTradeEntity> =
        paperTradeDao.getAllOpen()

    suspend fun getClosedPaperTradesSince(strategyId: Long, sinceEpochMs: Long): List<PaperTradeEntity> =
        paperTradeDao.getClosedForStrategySince(strategyId, sinceEpochMs)

    suspend fun savePaperTrade(trade: PaperTradeEntity): Long = paperTradeDao.upsert(trade)

    suspend fun clearPaperTradesForStrategy(strategyId: Long) = paperTradeDao.clearForStrategy(strategyId)

    suspend fun appendCustomStrategyLog(log: CustomStrategyLogEntity) {
        customStrategyLogDao.insert(log)
        customStrategyLogDao.trimOld(400)
    }

    suspend fun clearCustomStrategyLogs(strategyId: Long) = customStrategyLogDao.clearForStrategy(strategyId)

    // --- Broker Signals & Live Positions CRUD ---

    suspend fun upsertBrokerSignal(signal: BrokerSignalEntity): Long = brokerSignalDao.upsert(signal)

    suspend fun insertBrokerSignal(signal: BrokerSignalEntity): Long = brokerSignalDao.upsert(signal)

    suspend fun updateBrokerSignal(signal: BrokerSignalEntity) {
        brokerSignalDao.upsert(signal)
    }

    suspend fun getBrokerSignalById(id: Long): BrokerSignalEntity? = brokerSignalDao.getById(id)

    suspend fun getLatestDetectedBrokerSignal(): BrokerSignalEntity? = brokerSignalDao.getLatestDetected()

    suspend fun findBrokerSignalByIdempotency(key: String): BrokerSignalEntity? =
        brokerSignalDao.findByIdempotencyKey(key)

    /**
     * Returns true ONLY if an actual broker position/order has already been opened with [key].
     * Never treats a pending DETECTED/REJECTED row in `broker_signals` as an executed order.
     */
    suspend fun hasOrderWithIdempotencyKey(key: String): Boolean =
        brokerPositionDao.findByIdempotencyKey(key) != null

    suspend fun updateBrokerSignalOutcome(
        id: Long,
        status: String,
        brokerOrderId: String?,
        brokerResponse: String,
        verifiedPrice: Double?
    ) = brokerSignalDao.updateExecutionOutcome(id, status, brokerOrderId, brokerResponse, verifiedPrice)

    suspend fun deleteBrokerSignal(id: Long) = brokerSignalDao.deleteById(id)

    suspend fun clearBrokerSignals() = brokerSignalDao.clearAll()

    suspend fun getOpenBrokerPositionsSnapshot(): List<BrokerPositionEntity> =
        brokerPositionDao.getOpenSnapshot()

    suspend fun getClosedBrokerPositionsSnapshot(): List<BrokerPositionEntity> =
        brokerPositionDao.getClosedSnapshot()

    suspend fun findBrokerPositionByIdempotency(key: String): BrokerPositionEntity? =
        brokerPositionDao.findByIdempotencyKey(key)

    suspend fun findBrokerPositionByOrderId(orderId: String): BrokerPositionEntity? =
        brokerPositionDao.findByBrokerOrderId(orderId)

    suspend fun getBrokerPositionById(id: Long): BrokerPositionEntity? =
        brokerPositionDao.getById(id)

    suspend fun upsertBrokerPosition(position: BrokerPositionEntity): Long =
        brokerPositionDao.upsert(position)

    suspend fun insertBrokerPosition(position: BrokerPositionEntity): Long =
        brokerPositionDao.upsert(position)

    suspend fun updateBrokerPosition(position: BrokerPositionEntity) {
        brokerPositionDao.upsert(position)
    }

    suspend fun updateBrokerPositionSlTp(
        id: Long,
        stopLoss: Double?,
        takeProfit: Double?,
        brokerResponse: String
    ) = brokerPositionDao.updateSlTp(id, stopLoss, takeProfit, brokerResponse)

    suspend fun updateBrokerPositionMark(
        id: Long,
        currentPrice: Double,
        floatingPnlUsd: Double
    ) = brokerPositionDao.updateMarketMark(id, currentPrice, floatingPnlUsd)

    suspend fun markBrokerPositionClosed(
        id: Long,
        exitPrice: Double,
        realizedPnlUsd: Double,
        brokerResponse: String
    ) = brokerPositionDao.markClosed(id, exitPrice, realizedPnlUsd, brokerResponse)

    suspend fun insertTrade(trade: TradeHistoryEntity): Long = tradeHistoryDao.insert(trade)

    suspend fun recordLegacyTradeHistory(trade: TradeHistoryEntity): Long = tradeHistoryDao.insert(trade)

    // --- Market Instruments, Cached Candles, Chart Drawings & Diagnostic Logs (Room v6) ---

    suspend fun getMarketInstrumentsSnapshot(): List<MarketInstrumentEntity> = marketInstrumentDao.getAllSnapshot()

    suspend fun upsertMarketInstruments(instruments: List<MarketInstrumentEntity>) =
        marketInstrumentDao.upsertAll(instruments)

    suspend fun upsertMarketInstrument(instrument: MarketInstrumentEntity) =
        marketInstrumentDao.upsert(instrument)

    suspend fun setInstrumentFavorite(symbol: String, favorite: Boolean) =
        marketInstrumentDao.setFavorite(symbol, favorite)

    suspend fun updateInstrumentQuote(symbol: String, lastPrice: Double, changePct: Double?) =
        marketInstrumentDao.updateQuote(symbol, lastPrice, changePct)

    suspend fun getCachedCandles(symbol: String, timeframe: String): List<CachedCandleEntity> =
        cachedCandleDao.getCandles(symbol, timeframe)

    suspend fun saveCachedCandles(symbol: String, timeframe: String, candles: List<CachedCandleEntity>) {
        if (candles.isEmpty()) return
        cachedCandleDao.upsertAll(candles)
        cachedCandleDao.trimOld(symbol, timeframe, 600)
    }

    suspend fun saveCachedCandle(candle: CachedCandleEntity) = cachedCandleDao.upsert(candle)

    fun observeDrawingsForSymbol(symbol: String): Flow<List<ChartDrawingEntity>> =
        chartDrawingDao.observeForSymbol(symbol)

    suspend fun getDrawingsForSymbol(symbol: String): List<ChartDrawingEntity> =
        chartDrawingDao.getForSymbolSnapshot(symbol)

    suspend fun saveChartDrawing(drawing: ChartDrawingEntity): Long = chartDrawingDao.upsert(drawing)

    suspend fun deleteChartDrawing(id: Long) = chartDrawingDao.deleteById(id)

    suspend fun clearDrawingsForSymbol(symbol: String) = chartDrawingDao.clearForSymbol(symbol)

    suspend fun appendDiagnosticLog(
        category: String,
        severity: String,
        symbol: String = "--",
        timeframe: String = "--",
        providerId: String = "",
        message: String
    ) {
        diagnosticLogDao.insert(
            MonitoringDiagnosticLogEntity(
                timestampEpochMs = System.currentTimeMillis(),
                category = category,
                severity = severity,
                symbol = symbol,
                timeframe = timeframe,
                providerId = providerId,
                message = message
            )
        )
        diagnosticLogDao.trimOld(400)
    }

    suspend fun clearDiagnosticLogs() = diagnosticLogDao.clearAll()

    suspend fun getTradeSnapshot(tradeKey: String): TradeSnapshotEntity? =
        tradeSnapshotDao?.getByKey(tradeKey)

    suspend fun upsertTradeSnapshot(snapshot: TradeSnapshotEntity) {
        tradeSnapshotDao?.upsert(snapshot)
    }

    suspend fun updateTradeExitSnapshot(
        tradeKey: String,
        exitPrice: Double,
        exitCandlesJson: String,
        closedAtEpochMs: Long
    ) {
        tradeSnapshotDao?.updateExitSnapshot(
            tradeKey = tradeKey,
            exitPrice = exitPrice,
            exitCandlesJson = exitCandlesJson,
            closedAtEpochMs = closedAtEpochMs
        )
    }

    suspend fun attachPositionToBasket(
        positionId: Long,
        basketId: String?,
        origin: String,
        magicNumber: Int
    ) {
        brokerPositionDao.attachToBasket(
            id = positionId,
            basketId = basketId,
            origin = origin,
            magicNumber = magicNumber
        )
    }

    suspend fun saveHedgeBasket(basket: HedgeBasketEntity) {
        hedgeBasketDao?.upsert(basket)
    }

    suspend fun getClosedHedgeBasketsSnapshot(): List<HedgeBasketEntity> =
        hedgeBasketDao?.getClosedBasketsSnapshot().orEmpty()
}


