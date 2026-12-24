package com.sidecandle.app.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ChartConfigDao {
    @Query("SELECT * FROM chart_configs ORDER BY isEnabled DESC, queuePriority ASC, id ASC")
    fun observeAll(): Flow<List<ChartConfigEntity>>

    @Query("SELECT * FROM chart_configs ORDER BY isEnabled DESC, queuePriority ASC, id ASC")
    suspend fun getAllSnapshot(): List<ChartConfigEntity>

    @Query("SELECT COUNT(*) FROM chart_configs")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chart: ChartConfigEntity): Long

    @Update
    suspend fun update(chart: ChartConfigEntity)

    @Query("UPDATE chart_configs SET isEnabled = :enabled, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM chart_configs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface StrategyDao {
    @Query("SELECT * FROM strategies ORDER BY isEnabled DESC, updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<StrategyEntity>>

    @Query("SELECT * FROM strategies ORDER BY isEnabled DESC, updatedAtEpochMs DESC")
    suspend fun getAllSnapshot(): List<StrategyEntity>

    @Query("SELECT COUNT(*) FROM strategies")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(strategy: StrategyEntity): Long

    @Query("UPDATE strategies SET isEnabled = :enabled, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM strategies WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TradeHistoryDao {
    @Query("SELECT * FROM trade_history ORDER BY executedAtEpochMs DESC")
    fun observeAll(): Flow<List<TradeHistoryEntity>>

    @Query("SELECT * FROM trade_history ORDER BY executedAtEpochMs DESC")
    suspend fun getAllSnapshot(): List<TradeHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trade: TradeHistoryEntity): Long
}

@Dao
interface AutomationLogDao {
    @Query("SELECT * FROM automation_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 80): Flow<List<AutomationLogEntity>>

    @Query("SELECT COUNT(*) FROM automation_logs")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AutomationLogEntity): Long

    @Query("DELETE FROM automation_logs")
    suspend fun clearAll()
}

@Dao
interface LiveActivityLogDao {
    @Query("SELECT * FROM live_activity_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 250): Flow<List<LiveActivityLogEntity>>

    @Query("SELECT COUNT(*) FROM live_activity_logs")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: LiveActivityLogEntity): Long

    @Query("DELETE FROM live_activity_logs WHERE id NOT IN (SELECT id FROM live_activity_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :keepLimit)")
    suspend fun trimOld(keepLimit: Int = 500)

    @Query("DELETE FROM live_activity_logs")
    suspend fun clearAll()
}

@Dao
interface TradingAlertDao {
    @Query("SELECT * FROM trading_alerts ORDER BY triggeredAtEpochMs DESC, id DESC")
    fun observeAll(): Flow<List<TradingAlertEntity>>

    @Query("SELECT * FROM trading_alerts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TradingAlertEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alert: TradingAlertEntity): Long

    @Query("UPDATE trading_alerts SET status = :status, actionTakenAtEpochMs = :actionTime WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, actionTime: Long = System.currentTimeMillis())

    @Query("DELETE FROM trading_alerts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM trading_alerts")
    suspend fun clearAll()
}

@Dao
interface CustomStrategyDao {
    @Query("SELECT * FROM custom_strategies ORDER BY isEnabled DESC, updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<CustomStrategyEntity>>

    @Query("SELECT * FROM custom_strategies ORDER BY isEnabled DESC, updatedAtEpochMs DESC")
    suspend fun getAllSnapshot(): List<CustomStrategyEntity>

    @Query("SELECT * FROM custom_strategies WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CustomStrategyEntity?

    @Query("SELECT COUNT(*) FROM custom_strategies")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(strategy: CustomStrategyEntity): Long

    @Query("UPDATE custom_strategies SET isEnabled = :enabled, isPaused = 0, runtimeStatus = :runtimeStatus, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun setEnabled(
        id: Long,
        enabled: Boolean,
        runtimeStatus: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE custom_strategies SET
            isEnabled = :enabled,
            isPaused = :isPaused,
            runtimeStatus = :runtimeStatus,
            lastErrorLine = :errorLine,
            lastErrorReport = :errorReport,
            updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun setLifecycleState(
        id: Long,
        enabled: Boolean,
        isPaused: Boolean,
        runtimeStatus: String,
        errorLine: Int?,
        errorReport: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE custom_strategies SET name = :name, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun rename(id: Long, name: String, updatedAt: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE custom_strategies SET
            lastSignal = :signal,
            lastSignalReason = :reason,
            lastMarketCondition = :marketCondition,
            lastCheckingText = :checkingText,
            lastNextStepText = :nextStepText,
            runtimeStatus = :runtimeStatus,
            lastExecutedAtEpochMs = :executedAt,
            lastErrorReport = :errorReport,
            lastErrorLine = :errorLine,
            isEnabled = :isEnabled,
            isPaused = :isPaused,
            updatedAtEpochMs = :executedAt
        WHERE id = :id
        """
    )
    suspend fun updateRuntimeTelemetry(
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
    )

    @Query(
        """
        UPDATE custom_strategies SET
            lastBacktestWinRate = :winRate,
            lastBacktestTotalTrades = :totalTrades,
            lastBacktestNetPnl = :netPnl,
            lastBacktestMaxDrawdownPct = :maxDrawdownPct,
            updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateBacktestSummary(
        id: Long,
        winRate: Double,
        totalTrades: Int,
        netPnl: Double,
        maxDrawdownPct: Double,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM custom_strategies WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface BotVersionDao {
    @Query("SELECT * FROM bot_versions ORDER BY createdAtEpochMs DESC LIMIT 300")
    fun observeAll(): Flow<List<BotVersionEntity>>

    @Query("SELECT * FROM bot_versions WHERE strategyId = :strategyId ORDER BY versionNumber DESC, createdAtEpochMs DESC LIMIT 50")
    fun observeForStrategy(strategyId: Long): Flow<List<BotVersionEntity>>

    @Query("SELECT COALESCE(MAX(versionNumber), 0) FROM bot_versions WHERE strategyId = :strategyId")
    suspend fun getLatestVersionNumber(strategyId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(version: BotVersionEntity): Long

    @Query("DELETE FROM bot_versions WHERE strategyId = :strategyId")
    suspend fun deleteForStrategy(strategyId: Long)
}

@Dao
interface RecordedCandleDao {
    @Query("SELECT * FROM recorded_candles ORDER BY openTimeEpochMs DESC LIMIT 2000")
    fun observeRecent(): Flow<List<RecordedCandleEntity>>

    @Query("SELECT * FROM recorded_candles WHERE UPPER(symbol) = UPPER(:symbol) AND timeframe = :timeframe ORDER BY openTimeEpochMs ASC")
    suspend fun getCandlesForSymbolAndTimeframe(symbol: String, timeframe: String): List<RecordedCandleEntity>

    @Query("SELECT * FROM recorded_candles WHERE datasetLabel = :datasetLabel ORDER BY openTimeEpochMs ASC")
    suspend fun getCandlesByDataset(datasetLabel: String): List<RecordedCandleEntity>

    @Query("SELECT * FROM recorded_candles WHERE UPPER(symbol) = UPPER(:symbol) AND timeframe = :timeframe AND openTimeEpochMs = :openTime LIMIT 1")
    suspend fun findByBucket(symbol: String, timeframe: String, openTime: Long): RecordedCandleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(candle: RecordedCandleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(candles: List<RecordedCandleEntity>)

    @Query("DELETE FROM recorded_candles WHERE datasetLabel = :datasetLabel")
    suspend fun deleteByDataset(datasetLabel: String)
}

@Dao
interface BacktestReportDao {
    @Query("SELECT * FROM backtest_reports ORDER BY executedAtEpochMs DESC LIMIT 100")
    fun observeAll(): Flow<List<BacktestReportEntity>>

    @Query("SELECT * FROM backtest_reports WHERE strategyId = :strategyId ORDER BY executedAtEpochMs DESC LIMIT 25")
    fun observeForStrategy(strategyId: Long): Flow<List<BacktestReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: BacktestReportEntity): Long

    @Query("DELETE FROM backtest_reports WHERE strategyId = :strategyId")
    suspend fun deleteForStrategy(strategyId: Long)
}

@Dao
interface PaperTradeDao {
    @Query("SELECT * FROM paper_trades ORDER BY openedAtEpochMs DESC LIMIT 200")
    fun observeAll(): Flow<List<PaperTradeEntity>>

    @Query("SELECT * FROM paper_trades WHERE strategyId = :strategyId AND status = 'OPEN' ORDER BY openedAtEpochMs DESC")
    suspend fun getOpenForStrategy(strategyId: Long): List<PaperTradeEntity>

    @Query("SELECT * FROM paper_trades WHERE status = 'OPEN' ORDER BY openedAtEpochMs DESC")
    suspend fun getAllOpen(): List<PaperTradeEntity>

    @Query("SELECT * FROM paper_trades WHERE strategyId = :strategyId AND status = 'CLOSED' AND closedAtEpochMs >= :sinceEpochMs")
    suspend fun getClosedForStrategySince(strategyId: Long, sinceEpochMs: Long): List<PaperTradeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(trade: PaperTradeEntity): Long

    @Query("DELETE FROM paper_trades WHERE strategyId = :strategyId")
    suspend fun clearForStrategy(strategyId: Long)
}

@Dao
interface CustomStrategyLogDao {
    @Query("SELECT * FROM custom_strategy_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<CustomStrategyLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CustomStrategyLogEntity): Long

    @Query("DELETE FROM custom_strategy_logs WHERE id NOT IN (SELECT id FROM custom_strategy_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :keepLimit)")
    suspend fun trimOld(keepLimit: Int = 400)

    @Query("DELETE FROM custom_strategy_logs WHERE strategyId = :strategyId")
    suspend fun clearForStrategy(strategyId: Long)
}

@Dao
interface BrokerSignalDao {
    @Query("SELECT * FROM broker_signals ORDER BY triggeredAtEpochMs DESC, id DESC LIMIT 300")
    fun observeAll(): Flow<List<BrokerSignalEntity>>

    @Query("SELECT * FROM broker_signals WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BrokerSignalEntity?

    @Query("SELECT * FROM broker_signals WHERE idempotencyKey = :key LIMIT 1")
    suspend fun findByIdempotencyKey(key: String): BrokerSignalEntity?

    @Query("SELECT * FROM broker_signals WHERE approvalStatus = 'DETECTED' ORDER BY triggeredAtEpochMs DESC, id DESC LIMIT 1")
    suspend fun getLatestDetected(): BrokerSignalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(signal: BrokerSignalEntity): Long

    @Query(
        """
        UPDATE broker_signals SET
            approvalStatus = :status,
            brokerOrderId = :brokerOrderId,
            brokerResponse = :brokerResponse,
            verifiedBrokerPrice = :verifiedPrice,
            updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateExecutionOutcome(
        id: Long,
        status: String,
        brokerOrderId: String?,
        brokerResponse: String,
        verifiedPrice: Double?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM broker_signals WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM broker_signals")
    suspend fun clearAll()
}

@Dao
interface BrokerPositionDao {
    @Query("SELECT * FROM broker_positions ORDER BY openedAtEpochMs DESC, id DESC LIMIT 300")
    fun observeAll(): Flow<List<BrokerPositionEntity>>

    @Query("SELECT * FROM broker_positions WHERE executionStatus IN ('OPEN', 'MODIFIED', 'PENDING') ORDER BY openedAtEpochMs DESC")
    fun observeOpen(): Flow<List<BrokerPositionEntity>>

    @Query("SELECT * FROM broker_positions WHERE executionStatus IN ('CLOSED', 'REJECTED') ORDER BY COALESCE(closedAtEpochMs, updatedAtEpochMs) DESC")
    fun observeClosed(): Flow<List<BrokerPositionEntity>>

    @Query("SELECT * FROM broker_positions WHERE executionStatus IN ('OPEN', 'MODIFIED', 'PENDING') ORDER BY openedAtEpochMs DESC")
    suspend fun getOpenSnapshot(): List<BrokerPositionEntity>

    @Query("SELECT * FROM broker_positions WHERE executionStatus IN ('CLOSED', 'REJECTED') ORDER BY COALESCE(closedAtEpochMs, updatedAtEpochMs) DESC")
    suspend fun getClosedSnapshot(): List<BrokerPositionEntity>

    @Query("SELECT * FROM broker_positions WHERE idempotencyKey = :key LIMIT 1")
    suspend fun findByIdempotencyKey(key: String): BrokerPositionEntity?

    @Query("SELECT * FROM broker_positions WHERE brokerOrderId = :orderId LIMIT 1")
    suspend fun findByBrokerOrderId(orderId: String): BrokerPositionEntity?

    @Query("SELECT * FROM broker_positions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BrokerPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(position: BrokerPositionEntity): Long

    @Query(
        """
        UPDATE broker_positions SET
            stopLoss = :stopLoss,
            takeProfit = :takeProfit,
            executionStatus = 'MODIFIED',
            brokerResponse = :brokerResponse,
            updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateSlTp(
        id: Long,
        stopLoss: Double?,
        takeProfit: Double?,
        brokerResponse: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE broker_positions SET
            currentPrice = :currentPrice,
            floatingPnlUsd = :floatingPnlUsd,
            updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateMarketMark(
        id: Long,
        currentPrice: Double,
        floatingPnlUsd: Double,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE broker_positions SET
            exitPrice = :exitPrice,
            currentPrice = :exitPrice,
            realizedPnlUsd = :realizedPnlUsd,
            floatingPnlUsd = 0.0,
            executionStatus = 'CLOSED',
            brokerResponse = :brokerResponse,
            closedAtEpochMs = :closedAt,
            updatedAtEpochMs = :closedAt
        WHERE id = :id
        """
    )
    suspend fun markClosed(
        id: Long,
        exitPrice: Double,
        realizedPnlUsd: Double,
        brokerResponse: String,
        closedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE broker_positions SET
            basketId = :basketId,
            origin = :origin,
            magicNumber = :magicNumber,
            updatedAtEpochMs = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun attachToBasket(
        id: Long,
        basketId: String?,
        origin: String,
        magicNumber: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM broker_positions WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface MarketInstrumentDao {
    @Query("SELECT * FROM market_instruments ORDER BY isFavorite DESC, symbol ASC")
    fun observeAll(): Flow<List<MarketInstrumentEntity>>

    @Query("SELECT * FROM market_instruments ORDER BY isFavorite DESC, symbol ASC")
    suspend fun getAllSnapshot(): List<MarketInstrumentEntity>

    @Query("SELECT * FROM market_instruments WHERE UPPER(symbol) = UPPER(:symbol) LIMIT 1")
    suspend fun getBySymbol(symbol: String): MarketInstrumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(instrument: MarketInstrumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(instruments: List<MarketInstrumentEntity>)

    @Query("UPDATE market_instruments SET isFavorite = :favorite, updatedAtEpochMs = :updatedAt WHERE UPPER(symbol) = UPPER(:symbol)")
    suspend fun setFavorite(symbol: String, favorite: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE market_instruments SET lastPrice = :lastPrice, changePercent24h = :changePct, updatedAtEpochMs = :updatedAt WHERE UPPER(symbol) = UPPER(:symbol)")
    suspend fun updateQuote(symbol: String, lastPrice: Double, changePct: Double?, updatedAt: Long = System.currentTimeMillis())
}

@Dao
interface CachedCandleDao {
    @Query("SELECT * FROM cached_candles WHERE UPPER(symbol) = UPPER(:symbol) AND timeframe = :timeframe ORDER BY openTimeEpochMs ASC")
    suspend fun getCandles(symbol: String, timeframe: String): List<CachedCandleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(candles: List<CachedCandleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(candle: CachedCandleEntity)

    @Query("DELETE FROM cached_candles WHERE UPPER(symbol) = UPPER(:symbol) AND timeframe = :timeframe AND openTimeEpochMs NOT IN (SELECT openTimeEpochMs FROM cached_candles WHERE UPPER(symbol) = UPPER(:symbol) AND timeframe = :timeframe ORDER BY openTimeEpochMs DESC LIMIT :keepLimit)")
    suspend fun trimOld(symbol: String, timeframe: String, keepLimit: Int = 600)

    @Query("DELETE FROM cached_candles WHERE UPPER(symbol) = UPPER(:symbol) AND timeframe = :timeframe")
    suspend fun clearSeries(symbol: String, timeframe: String)
}

@Dao
interface ChartDrawingDao {
    @Query("SELECT * FROM chart_drawings WHERE UPPER(symbol) = UPPER(:symbol) ORDER BY createdAtEpochMs DESC")
    fun observeForSymbol(symbol: String): Flow<List<ChartDrawingEntity>>

    @Query("SELECT * FROM chart_drawings ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<ChartDrawingEntity>>

    @Query("SELECT * FROM chart_drawings WHERE UPPER(symbol) = UPPER(:symbol) ORDER BY createdAtEpochMs DESC")
    suspend fun getForSymbolSnapshot(symbol: String): List<ChartDrawingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(drawing: ChartDrawingEntity): Long

    @Query("DELETE FROM chart_drawings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM chart_drawings WHERE UPPER(symbol) = UPPER(:symbol)")
    suspend fun clearForSymbol(symbol: String)
}

@Dao
interface MonitoringDiagnosticLogDao {
    @Query("SELECT * FROM monitoring_diagnostic_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<MonitoringDiagnosticLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: MonitoringDiagnosticLogEntity): Long

    @Query("DELETE FROM monitoring_diagnostic_logs WHERE id NOT IN (SELECT id FROM monitoring_diagnostic_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :keepLimit)")
    suspend fun trimOld(keepLimit: Int = 400)

    @Query("DELETE FROM monitoring_diagnostic_logs")
    suspend fun clearAll()
}

@Dao
interface TradeSnapshotDao {
    @Query("SELECT * FROM trade_snapshots ORDER BY updatedAtEpochMs DESC LIMIT 500")
    fun observeAll(): Flow<List<TradeSnapshotEntity>>

    @Query("SELECT * FROM trade_snapshots WHERE tradeKey = :tradeKey LIMIT 1")
    suspend fun getByKey(tradeKey: String): TradeSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: TradeSnapshotEntity)

    @Query(
        """
        UPDATE trade_snapshots SET
            exitPrice = :exitPrice,
            exitCandlesJson = :exitCandlesJson,
            closedAtEpochMs = :closedAtEpochMs,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE tradeKey = :tradeKey
        """
    )
    suspend fun updateExitSnapshot(
        tradeKey: String,
        exitPrice: Double,
        exitCandlesJson: String,
        closedAtEpochMs: Long,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM trade_snapshots WHERE tradeKey = :tradeKey")
    suspend fun deleteByKey(tradeKey: String)
}

@Dao
interface HedgeBasketDao {
    @Query("SELECT * FROM hedge_baskets ORDER BY closedAtEpochMs DESC LIMIT 200")
    fun observeClosedBaskets(): Flow<List<HedgeBasketEntity>>

    @Query("SELECT * FROM hedge_baskets ORDER BY closedAtEpochMs DESC LIMIT 200")
    suspend fun getClosedBasketsSnapshot(): List<HedgeBasketEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(basket: HedgeBasketEntity)

    @Query("DELETE FROM hedge_baskets WHERE basketId = :basketId")
    suspend fun deleteById(basketId: String)
}


