package com.sidecandle.app.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChartConfigEntity::class,
        StrategyEntity::class,
        TradeHistoryEntity::class,
        AutomationLogEntity::class,
        LiveActivityLogEntity::class,
        TradingAlertEntity::class,
        CustomStrategyEntity::class,
        RecordedCandleEntity::class,
        BacktestReportEntity::class,
        PaperTradeEntity::class,
        CustomStrategyLogEntity::class,
        BrokerSignalEntity::class,
        BrokerPositionEntity::class,
        MarketInstrumentEntity::class,
        CachedCandleEntity::class,
        ChartDrawingEntity::class,
        MonitoringDiagnosticLogEntity::class,
        BotVersionEntity::class,
        TradeSnapshotEntity::class,
        HedgeBasketEntity::class,
        BrokerAccountEntity::class,
        CredentialsMetadataEntity::class,
        OpenPositionCacheEntity::class,
        PendingOrderCacheEntity::class,
        TradingSettingsEntity::class,
        ServerStatusEntity::class,
        ServiceEventEntity::class,
        ErrorLogEntity::class
    ],
    version = 12,
    exportSchema = false
)
abstract class SideCandleDatabase : RoomDatabase() {
    abstract fun chartConfigDao(): ChartConfigDao
    abstract fun strategyDao(): StrategyDao
    abstract fun tradeHistoryDao(): TradeHistoryDao
    abstract fun automationLogDao(): AutomationLogDao
    abstract fun liveActivityLogDao(): LiveActivityLogDao
    abstract fun tradingAlertDao(): TradingAlertDao
    abstract fun customStrategyDao(): CustomStrategyDao
    abstract fun recordedCandleDao(): RecordedCandleDao
    abstract fun backtestReportDao(): BacktestReportDao
    abstract fun paperTradeDao(): PaperTradeDao
    abstract fun customStrategyLogDao(): CustomStrategyLogDao
    abstract fun brokerSignalDao(): BrokerSignalDao
    abstract fun brokerPositionDao(): BrokerPositionDao
    abstract fun marketInstrumentDao(): MarketInstrumentDao
    abstract fun cachedCandleDao(): CachedCandleDao
    abstract fun chartDrawingDao(): ChartDrawingDao
    abstract fun monitoringDiagnosticLogDao(): MonitoringDiagnosticLogDao
    abstract fun botVersionDao(): BotVersionDao
    abstract fun tradeSnapshotDao(): TradeSnapshotDao
    abstract fun hedgeBasketDao(): HedgeBasketDao
    abstract fun embeddedBackendDao(): EmbeddedBackendDao

    companion object {
        @Volatile
        private var INSTANCE: SideCandleDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `live_activity_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `signalKind` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `message` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trading_alerts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `alertType` TEXT NOT NULL,
                        `priority` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `chartLabel` TEXT NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `detectedPrice` REAL,
                        `detectionConfidence` REAL NOT NULL,
                        `reason` TEXT NOT NULL,
                        `marketCondition` TEXT NOT NULL,
                        `suggestedEntryPrice` REAL,
                        `stopLossPrice` REAL,
                        `takeProfitPrice` REAL,
                        `source` TEXT NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `spokenMessage` TEXT NOT NULL,
                        `triggeredAtEpochMs` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `actionTakenAtEpochMs` INTEGER
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_strategies` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `language` TEXT NOT NULL,
                        `instrumentsCsv` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `code` TEXT NOT NULL,
                        `executionMode` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `liveModeConfirmed` INTEGER NOT NULL,
                        `lotSize` REAL NOT NULL,
                        `stopLossPoints` REAL NOT NULL,
                        `takeProfitPoints` REAL NOT NULL,
                        `lastValidationPassed` INTEGER NOT NULL,
                        `lastValidationSummary` TEXT NOT NULL,
                        `lastSignal` TEXT NOT NULL,
                        `lastSignalReason` TEXT NOT NULL,
                        `lastMarketCondition` TEXT NOT NULL,
                        `lastCheckingText` TEXT NOT NULL,
                        `lastNextStepText` TEXT NOT NULL,
                        `runtimeStatus` TEXT NOT NULL,
                        `lastExecutedAtEpochMs` INTEGER,
                        `lastErrorReport` TEXT,
                        `lastBacktestWinRate` REAL,
                        `lastBacktestTotalTrades` INTEGER,
                        `lastBacktestNetPnl` REAL,
                        `lastBacktestMaxDrawdownPct` REAL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recorded_candles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `openTimeEpochMs` INTEGER NOT NULL,
                        `open` REAL NOT NULL,
                        `high` REAL NOT NULL,
                        `low` REAL NOT NULL,
                        `close` REAL NOT NULL,
                        `volume` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `datasetLabel` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backtest_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `strategyId` INTEGER NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `datasetLabel` TEXT NOT NULL,
                        `barsEvaluated` INTEGER NOT NULL,
                        `totalTrades` INTEGER NOT NULL,
                        `winningTrades` INTEGER NOT NULL,
                        `losingTrades` INTEGER NOT NULL,
                        `winRatePercent` REAL NOT NULL,
                        `netProfitLoss` REAL NOT NULL,
                        `maxDrawdownPercent` REAL NOT NULL,
                        `profitFactor` REAL NOT NULL,
                        `signalHistorySerialized` TEXT NOT NULL,
                        `equityCurveSerialized` TEXT NOT NULL,
                        `executedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `paper_trades` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `strategyId` INTEGER NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `exitPrice` REAL,
                        `lotSize` REAL NOT NULL,
                        `stopLossPrice` REAL,
                        `takeProfitPrice` REAL,
                        `reason` TEXT NOT NULL,
                        `profitLossUsd` REAL,
                        `status` TEXT NOT NULL,
                        `openedAtEpochMs` INTEGER NOT NULL,
                        `closedAtEpochMs` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_strategy_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `strategyId` INTEGER NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `level` TEXT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `signal` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `instructionsExecuted` INTEGER NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `broker_signals` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `aiVisionSummary` TEXT NOT NULL,
                        `detectedPrice` REAL NOT NULL,
                        `verifiedBrokerPrice` REAL,
                        `entryPrice` REAL NOT NULL,
                        `stopLoss` REAL,
                        `takeProfit` REAL,
                        `lotSize` REAL NOT NULL,
                        `confidencePercent` INTEGER,
                        `confidenceBreakdown` TEXT NOT NULL,
                        `approvalStatus` TEXT NOT NULL,
                        `executionMode` TEXT NOT NULL,
                        `brokerOrderId` TEXT,
                        `brokerResponse` TEXT NOT NULL,
                        `triggeredAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `broker_positions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `brokerOrderId` TEXT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `lotSize` REAL NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `currentPrice` REAL NOT NULL,
                        `exitPrice` REAL,
                        `stopLoss` REAL,
                        `takeProfit` REAL,
                        `floatingPnlUsd` REAL NOT NULL,
                        `realizedPnlUsd` REAL,
                        `strategyName` TEXT NOT NULL,
                        `executionMethod` TEXT NOT NULL,
                        `accountMode` TEXT NOT NULL,
                        `executionStatus` TEXT NOT NULL,
                        `brokerResponse` TEXT NOT NULL,
                        `openedAtEpochMs` INTEGER NOT NULL,
                        `closedAtEpochMs` INTEGER,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `market_instruments` (
                        `symbol` TEXT NOT NULL PRIMARY KEY,
                        `displayName` TEXT NOT NULL,
                        `assetClass` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `yahooTicker` TEXT NOT NULL,
                        `binanceSymbol` TEXT NOT NULL,
                        `pricePrecision` INTEGER NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `supportsBrokerExecution` INTEGER NOT NULL,
                        `lastPrice` REAL,
                        `changePercent24h` REAL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_candles` (
                        `symbol` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `openTimeEpochMs` INTEGER NOT NULL,
                        `open` REAL NOT NULL,
                        `high` REAL NOT NULL,
                        `low` REAL NOT NULL,
                        `close` REAL NOT NULL,
                        `volume` REAL NOT NULL,
                        `isClosed` INTEGER NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`symbol`, `timeframe`, `openTimeEpochMs`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chart_drawings` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `drawingType` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `startPrice` REAL NOT NULL,
                        `endPrice` REAL,
                        `startTimeEpochSec` INTEGER,
                        `endTimeEpochSec` INTEGER,
                        `colorHex` TEXT NOT NULL,
                        `isVisible` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_diagnostic_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `severity` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `message` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `market_instruments`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `market_instruments` (
                        `symbol` TEXT NOT NULL PRIMARY KEY,
                        `displayName` TEXT NOT NULL,
                        `assetClass` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `yahooTicker` TEXT NOT NULL,
                        `binanceSymbol` TEXT NOT NULL,
                        `pricePrecision` INTEGER NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `supportsBrokerExecution` INTEGER NOT NULL,
                        `lastPrice` REAL,
                        `changePercent24h` REAL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `requireStopLoss` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `maxOpenTrades` INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `maxDailyLossUsd` REAL NOT NULL DEFAULT 250.0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `maxSpreadPoints` REAL NOT NULL DEFAULT 40.0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `versionNumber` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `isPaused` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `lastErrorLine` INTEGER")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `paramsJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bot_versions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `strategyId` INTEGER NOT NULL,
                        `versionNumber` INTEGER NOT NULL,
                        `botName` TEXT NOT NULL,
                        `language` TEXT NOT NULL,
                        `code` TEXT NOT NULL,
                        `changeNote` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `trailingStopPoints` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `breakevenTriggerPoints` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `breakevenOffsetPoints` REAL NOT NULL DEFAULT 2.0")
                db.execSQL("ALTER TABLE `custom_strategies` ADD COLUMN `notifyOnTradeFill` INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trade_snapshots` (
                        `tradeKey` TEXT NOT NULL PRIMARY KEY,
                        `symbol` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `timeframe` TEXT NOT NULL,
                        `strategyName` TEXT NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `exitPrice` REAL,
                        `stopLoss` REAL,
                        `takeProfit` REAL,
                        `entryCandlesJson` TEXT NOT NULL,
                        `exitCandlesJson` TEXT NOT NULL,
                        `openedAtEpochMs` INTEGER NOT NULL,
                        `closedAtEpochMs` INTEGER,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `broker_positions` ADD COLUMN `basketId` TEXT")
                db.execSQL("ALTER TABLE `broker_positions` ADD COLUMN `origin` TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("ALTER TABLE `broker_positions` ADD COLUMN `magicNumber` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `broker_positions` ADD COLUMN `swapUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `broker_positions` ADD COLUMN `commissionUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `hedge_baskets` (
                        `basketId` TEXT NOT NULL PRIMARY KEY,
                        `symbol` TEXT NOT NULL,
                        `manualLegCount` INTEGER NOT NULL,
                        `botLegCount` INTEGER NOT NULL,
                        `leg1TicketId` TEXT NOT NULL,
                        `leg1Direction` TEXT NOT NULL,
                        `leg1EntryPrice` REAL NOT NULL,
                        `leg1LotSize` REAL NOT NULL,
                        `totalSpreadUsd` REAL NOT NULL,
                        `totalSwapUsd` REAL NOT NULL,
                        `totalCommissionUsd` REAL NOT NULL,
                        `netPnlUsd` REAL NOT NULL,
                        `closeReason` TEXT NOT NULL,
                        `closeByUsed` INTEGER NOT NULL,
                        `legsSummaryJson` TEXT NOT NULL,
                        `openedAtEpochMs` INTEGER NOT NULL,
                        `closedAtEpochMs` INTEGER NOT NULL,
                        `journalKey` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `broker_accounts` (
                        `accountId` TEXT NOT NULL PRIMARY KEY,
                        `brokerName` TEXT NOT NULL,
                        `accountName` TEXT NOT NULL,
                        `currency` TEXT NOT NULL,
                        `leverage` TEXT NOT NULL,
                        `tradeMode` TEXT NOT NULL,
                        `accountStatus` TEXT NOT NULL,
                        `executionMode` TEXT NOT NULL,
                        `canTrade` INTEGER NOT NULL,
                        `gatewayHost` TEXT NOT NULL,
                        `accessPointUrl` TEXT NOT NULL,
                        `balance` TEXT NOT NULL,
                        `equity` TEXT NOT NULL,
                        `usedMargin` TEXT NOT NULL,
                        `freeMargin` TEXT NOT NULL,
                        `unrealizedPnl` TEXT NOT NULL,
                        `lastVerifiedAtMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `credentials_metadata` (
                        `credentialId` TEXT NOT NULL PRIMARY KEY,
                        `provider` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `maskedApiKeySuffix` TEXT NOT NULL,
                        `keyPairValid` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `expiresAtEpochMs` INTEGER,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `lastUsedAtEpochMs` INTEGER NOT NULL,
                        `lastErrorMessage` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `open_positions_cache` (
                        `positionId` TEXT NOT NULL PRIMARY KEY,
                        `accountId` TEXT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `volume` TEXT NOT NULL,
                        `openPrice` TEXT NOT NULL,
                        `currentPrice` TEXT NOT NULL,
                        `stopLossPrice` TEXT NOT NULL,
                        `takeProfitPrice` TEXT NOT NULL,
                        `profit` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `createTime` TEXT NOT NULL,
                        `comment` TEXT NOT NULL,
                        `syncedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_orders_cache` (
                        `idempotencyKey` TEXT NOT NULL PRIMARY KEY,
                        `brokerOrderId` TEXT NOT NULL,
                        `operationId` TEXT NOT NULL,
                        `accountId` TEXT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `orderType` TEXT NOT NULL,
                        `side` TEXT NOT NULL,
                        `volume` TEXT NOT NULL,
                        `requestedPrice` TEXT NOT NULL,
                        `stopLossPrice` TEXT NOT NULL,
                        `takeProfitPrice` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `comment` TEXT NOT NULL,
                        `errorCode` TEXT NOT NULL,
                        `detailMessage` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trading_settings` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `serverHost` TEXT NOT NULL,
                        `serverPort` INTEGER NOT NULL,
                        `autoStartServer` INTEGER NOT NULL,
                        `monitoringEnabled` INTEGER NOT NULL,
                        `tradingPaused` INTEGER NOT NULL,
                        `reconcileRequired` INTEGER NOT NULL,
                        `selectedInstrument` TEXT NOT NULL,
                        `activeStrategyId` INTEGER,
                        `activeStrategyName` TEXT NOT NULL,
                        `defaultLotSize` REAL NOT NULL,
                        `stopLossPoints` REAL NOT NULL,
                        `takeProfitPoints` REAL NOT NULL,
                        `maxTradesPerDay` INTEGER NOT NULL,
                        `maxLossPerDayUsd` REAL NOT NULL,
                        `oneOpenPerSymbol` INTEGER NOT NULL,
                        `allowedSymbolsCsv` TEXT NOT NULL,
                        `optionalProxyUrl` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `server_status` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `serverState` TEXT NOT NULL,
                        `brokerState` TEXT NOT NULL,
                        `engineState` TEXT NOT NULL,
                        `localAddress` TEXT NOT NULL,
                        `port` INTEGER NOT NULL,
                        `startedAtEpochMs` INTEGER NOT NULL,
                        `lastHeartbeatEpochMs` INTEGER NOT NULL,
                        `lastSuccessfulApiEpochMs` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `openPositionsCount` INTEGER NOT NULL,
                        `reconcileRequired` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `service_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `severity` TEXT NOT NULL,
                        `message` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `error_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL,
                        `component` TEXT NOT NULL,
                        `errorCode` TEXT NOT NULL,
                        `httpStatus` INTEGER,
                        `message` TEXT NOT NULL,
                        `resolved` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): SideCandleDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SideCandleDatabase::class.java,
                    "side_candle.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
