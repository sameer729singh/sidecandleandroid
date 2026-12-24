package com.sidecandle.app.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chart_configs")
data class ChartConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val marketCategory: String, // MarketCategory.name
    val timeframe: String,
    val strategyName: String,
    val buyConditionsSummary: String,
    val sellConditionsSummary: String,
    val directionPermission: String, // DirectionPermission.name
    val lotSize: Double,
    val stopLossPoints: Double,
    val takeProfitPoints: Double,
    val terminal: String, // TradingTerminal.name
    val queuePriority: Int,
    val isEnabled: Boolean,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "strategies")
data class StrategyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val symbol: String,
    val timeframe: String,
    val logicOperator: String, // LogicOperator.name ("AND" or "OR")
    val buyConditions: String, // Pipe-separated structured rules
    val sellConditions: String, // Pipe-separated structured rules
    val lotSize: Double,
    val stopLossPoints: Double,
    val takeProfitPoints: Double,
    val directionPermission: String,
    val isEnabled: Boolean,
    val isTemplate: Boolean = false,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "trade_history")
data class TradeHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val entryPrice: Double,
    val exitPrice: Double?,
    val lotSize: Double,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val strategyName: String,
    val terminal: String, // "SIDE_CANDLE"
    val accountMode: String, // "DEMO" or "REAL"
    val executedAtEpochMs: Long,
    val profitLossUsd: Double?,
    val status: String // "OPEN", "CLOSED", "BLOCKED", "CANCELLED"
)

@Entity(tableName = "automation_logs")
data class AutomationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val level: String, // LogLevel.name
    val category: String, // "ENGINE", "BROKER", "RISK"
    val message: String
)

@Entity(tableName = "live_activity_logs")
data class LiveActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val instrument: String = "--",
    val strategyName: String = "System",
    val eventType: String, // "MONITORING", "STRATEGY", "SIGNAL", "TRADE", "ERROR"
    val signalKind: String = "NONE", // "BUY", "SELL", "NONE"
    val status: String, // "SUCCESS", "WAITING", "WARNING", "FAILURE", "INFO"
    val message: String
)

@Entity(tableName = "trading_alerts")
data class TradingAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val alertType: String, // "BUY", "SELL", "WARNING", "INFORMATION"
    val priority: String, // "CRITICAL", "HIGH", "MEDIUM", "LOW"
    val category: String, // AlertCategory.name
    val instrument: String,
    val timeframe: String,
    val chartLabel: String,
    val strategyName: String,
    val detectedPrice: Double?,
    val detectionConfidence: Float,
    val reason: String,
    val marketCondition: String,
    val suggestedEntryPrice: Double?,
    val stopLossPrice: Double?,
    val takeProfitPrice: Double?,
    val source: String, // AlertSource.name
    val fingerprint: String,
    val spokenMessage: String,
    val triggeredAtEpochMs: Long = System.currentTimeMillis(),
    val status: String = "NEW", // "NEW", "ACKNOWLEDGED", "DISMISSED"
    val actionTakenAtEpochMs: Long? = null
)

@Entity(tableName = "custom_strategies")
data class CustomStrategyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val language: String = "PYTHON_MT5_BOT", // "PYTHON_MT5_BOT", "PYTHON_API", or "PINE_COMPAT"
    val instrumentsCsv: String = "XAUUSD",
    val timeframe: String = "5m",
    val code: String,
    val executionMode: String = "PAPER_TRADING", // "PAPER_TRADING" (default), "ALERT_ONLY", "LIVE_TRADING"
    val isEnabled: Boolean = false,
    val liveModeConfirmed: Boolean = false,
    val lotSize: Double = 0.05,
    val stopLossPoints: Double = 250.0,
    val takeProfitPoints: Double = 500.0,
    val requireStopLoss: Boolean = false,
    val maxOpenTrades: Int = 3,
    val maxDailyLossUsd: Double = 250.0,
    val maxSpreadPoints: Double = 40.0,
    val trailingStopPoints: Double = 0.0,
    val breakevenTriggerPoints: Double = 0.0,
    val breakevenOffsetPoints: Double = 2.0,
    val notifyOnTradeFill: Boolean = true,
    val versionNumber: Int = 1,
    val isPaused: Boolean = false,
    val lastErrorLine: Int? = null,
    val paramsJson: String = "",
    val lastValidationPassed: Boolean = false,
    val lastValidationSummary: String = "Not validated yet",
    val lastSignal: String = "WAIT",
    val lastSignalReason: String = "Waiting for next verified market bar",
    val lastMarketCondition: String = "Neutral",
    val lastCheckingText: String = "Idle — press Start to run bot on live market data",
    val lastNextStepText: String = "Waiting for verified candle",
    val runtimeStatus: String = "IDLE", // "IDLE", "RUNNING", "PAUSED", "STOPPED", "AUTO_STOPPED", "ERROR"
    val lastExecutedAtEpochMs: Long? = null,
    val lastErrorReport: String? = null,
    val lastBacktestWinRate: Double? = null,
    val lastBacktestTotalTrades: Int? = null,
    val lastBacktestNetPnl: Double? = null,
    val lastBacktestMaxDrawdownPct: Double? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "bot_versions")
data class BotVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val strategyId: Long,
    val versionNumber: Int,
    val botName: String,
    val language: String,
    val code: String,
    val changeNote: String = "Saved snapshot",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "recorded_candles")
data class RecordedCandleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val timeframe: String,
    val openTimeEpochMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0,
    val source: String = "LIVE_SESSION", // "LIVE_SESSION" or "CSV_IMPORT"
    val datasetLabel: String = "Live Side Candle Chart"
)

@Entity(tableName = "backtest_reports")
data class BacktestReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val strategyId: Long,
    val strategyName: String,
    val symbol: String,
    val timeframe: String,
    val datasetLabel: String,
    val barsEvaluated: Int,
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val winRatePercent: Double,
    val netProfitLoss: Double,
    val maxDrawdownPercent: Double,
    val profitFactor: Double,
    val signalHistorySerialized: String,
    val equityCurveSerialized: String,
    val executedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "paper_trades")
data class PaperTradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val strategyId: Long,
    val strategyName: String,
    val symbol: String,
    val timeframe: String,
    val direction: String, // "BUY" or "SELL"
    val entryPrice: Double,
    val exitPrice: Double? = null,
    val lotSize: Double,
    val stopLossPrice: Double? = null,
    val takeProfitPrice: Double? = null,
    val reason: String,
    val profitLossUsd: Double? = null,
    val status: String = "OPEN", // "OPEN" or "CLOSED"
    val openedAtEpochMs: Long = System.currentTimeMillis(),
    val closedAtEpochMs: Long? = null
)

@Entity(tableName = "custom_strategy_logs")
data class CustomStrategyLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val strategyId: Long,
    val strategyName: String,
    val level: String, // "INFO", "SIGNAL", "WARN", "ERROR"
    val instrument: String,
    val timeframe: String,
    val signal: String,
    val message: String,
    val durationMs: Long = 0L,
    val instructionsExecuted: Int = 0,
    val timestampEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "broker_signals")
data class BrokerSignalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val idempotencyKey: String,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val timeframe: String,
    val strategyName: String,
    val reason: String,
    val aiVisionSummary: String = "",
    val detectedPrice: Double,
    val verifiedBrokerPrice: Double? = null,
    val entryPrice: Double,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val lotSize: Double,
    val confidencePercent: Int? = null, // Only populated when backed by measurable calculation
    val confidenceBreakdown: String = "",
    val approvalStatus: String = "DETECTED", // "DETECTED", "APPROVED", "EXECUTED", "REJECTED", "DISMISSED", "MANUAL_LAUNCHED"
    val executionMode: String = "MANUAL_APPROVAL",
    val brokerOrderId: String? = null,
    val brokerResponse: String = "",
    val triggeredAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "broker_positions")
data class BrokerPositionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val brokerOrderId: String,
    val idempotencyKey: String,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val lotSize: Double,
    val entryPrice: Double,
    val currentPrice: Double,
    val exitPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val floatingPnlUsd: Double = 0.0,
    val realizedPnlUsd: Double? = null,
    val strategyName: String,
    val executionMethod: String, // BrokerExecutionMode.name
    val accountMode: String, // "DEMO" or "REAL"
    val executionStatus: String, // "PENDING", "OPEN", "MODIFIED", "CLOSED", "REJECTED"
    val brokerResponse: String = "",
    val openedAtEpochMs: Long = System.currentTimeMillis(),
    val closedAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val basketId: String? = null,
    val origin: String = "MANUAL", // "MANUAL" or "BOT"
    val magicNumber: Int = 0, // 0 for manual orders, editable bot magic (default 202602) for HedgeBot
    val swapUsd: Double = 0.0,
    val commissionUsd: Double = 0.0
)

@Entity(tableName = "hedge_baskets")
data class HedgeBasketEntity(
    @PrimaryKey val basketId: String,
    val symbol: String,
    val manualLegCount: Int,
    val botLegCount: Int,
    val leg1TicketId: String,
    val leg1Direction: String,
    val leg1EntryPrice: Double,
    val leg1LotSize: Double,
    val totalSpreadUsd: Double = 0.0,
    val totalSwapUsd: Double = 0.0,
    val totalCommissionUsd: Double = 0.0,
    val netPnlUsd: Double,
    val closeReason: String, // "TP", "MAX_LOSS", "EMERGENCY", "MANUAL_PAIR"
    val closeByUsed: Boolean = true,
    val legsSummaryJson: String = "[]",
    val openedAtEpochMs: Long,
    val closedAtEpochMs: Long,
    val journalKey: String = ""
)

@Entity(tableName = "market_instruments")
data class MarketInstrumentEntity(
    @PrimaryKey val symbol: String,
    val displayName: String,
    val assetClass: String, // "METALS", "FOREX", "CRYPTO", "INDICES", "ENERGY", "BROKER"
    val providerId: String, // "BINANCE_VISION", "KRAKEN_PUBLIC", "YAHOO_FINANCE"
    val yahooTicker: String = "",
    val binanceSymbol: String = "",
    val pricePrecision: Int = 2,
    val isFavorite: Boolean = false,
    val supportsBrokerExecution: Boolean = true,
    val lastPrice: Double? = null,
    val changePercent24h: Double? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "cached_candles",
    primaryKeys = ["symbol", "timeframe", "openTimeEpochMs"]
)
data class CachedCandleEntity(
    val symbol: String,
    val timeframe: String,
    val openTimeEpochMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0,
    val isClosed: Boolean = true,
    val providerId: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "chart_drawings")
data class ChartDrawingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val timeframe: String,
    val drawingType: String, // "HORIZONTAL_LINE", "TRENDLINE", "SUPPORT_ZONE", "RESISTANCE_ZONE", "RECTANGLE", "FIB_RETRACEMENT"
    val label: String,
    val startPrice: Double,
    val endPrice: Double? = null,
    val startTimeEpochSec: Long? = null,
    val endTimeEpochSec: Long? = null,
    val colorHex: String = "#38BDF8",
    val isVisible: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "monitoring_diagnostic_logs")
data class MonitoringDiagnosticLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val category: String, // "FEED", "GAP_RECOVERY", "VALIDATION", "STRATEGY", "BROKER"
    val severity: String, // "INFO", "WARN", "ERROR"
    val symbol: String = "--",
    val timeframe: String = "--",
    val providerId: String = "",
    val message: String
)

@Entity(tableName = "trade_snapshots")
data class TradeSnapshotEntity(
    @PrimaryKey val tradeKey: String,
    val symbol: String,
    val direction: String,
    val timeframe: String = "5m",
    val strategyName: String = "",
    val entryPrice: Double,
    val exitPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val entryCandlesJson: String = "[]",
    val exitCandlesJson: String = "[]",
    val openedAtEpochMs: Long = System.currentTimeMillis(),
    val closedAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)


