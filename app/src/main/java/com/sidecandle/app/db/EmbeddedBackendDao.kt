package com.sidecandle.app.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface EmbeddedBackendDao {

    // ── Broker Accounts ─────────────────────────────────────────────────────
    @Query("SELECT * FROM broker_accounts ORDER BY lastVerifiedAtMs DESC LIMIT 1")
    fun observePrimaryBrokerAccount(): Flow<BrokerAccountEntity?>

    @Query("SELECT * FROM broker_accounts ORDER BY lastVerifiedAtMs DESC LIMIT 1")
    suspend fun getPrimaryBrokerAccount(): BrokerAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBrokerAccount(account: BrokerAccountEntity)

    @Query("DELETE FROM broker_accounts")
    suspend fun clearBrokerAccounts()

    // ── Credentials Metadata (never contains raw keys/secrets) ───────────────
    @Query("SELECT * FROM credentials_metadata WHERE credentialId = :id LIMIT 1")
    fun observeCredentialsMetadata(id: String = "exness_primary"): Flow<CredentialsMetadataEntity?>

    @Query("SELECT * FROM credentials_metadata WHERE credentialId = :id LIMIT 1")
    suspend fun getCredentialsMetadata(id: String = "exness_primary"): CredentialsMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCredentialsMetadata(meta: CredentialsMetadataEntity)

    @Query("DELETE FROM credentials_metadata WHERE credentialId = :id")
    suspend fun deleteCredentialsMetadata(id: String = "exness_primary")

    // ── Open Positions Cache ────────────────────────────────────────────────
    @Query("SELECT * FROM open_positions_cache ORDER BY syncedAtEpochMs DESC")
    fun observeOpenPositionsCache(): Flow<List<OpenPositionCacheEntity>>

    @Query("SELECT * FROM open_positions_cache ORDER BY syncedAtEpochMs DESC")
    suspend fun getOpenPositionsCache(): List<OpenPositionCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOpenPositionsCache(items: List<OpenPositionCacheEntity>)

    @Query("DELETE FROM open_positions_cache")
    suspend fun clearOpenPositionsCache()

    @Transaction
    suspend fun replaceOpenPositionsCache(items: List<OpenPositionCacheEntity>) {
        clearOpenPositionsCache()
        if (items.isNotEmpty()) insertOpenPositionsCache(items)
    }

    // ── Pending Orders & Idempotency Ledger ─────────────────────────────────
    @Query("SELECT * FROM pending_orders_cache ORDER BY updatedAtEpochMs DESC LIMIT 200")
    fun observePendingOrdersCache(): Flow<List<PendingOrderCacheEntity>>

    @Query("SELECT * FROM pending_orders_cache WHERE status IN ('SUBMITTING', 'PENDING_RECONCILIATION', 'WORKING') ORDER BY updatedAtEpochMs DESC")
    suspend fun getUnresolvedOrderIntents(): List<PendingOrderCacheEntity>

    @Query("SELECT * FROM pending_orders_cache WHERE idempotencyKey = :key LIMIT 1")
    suspend fun getOrderIntent(key: String): PendingOrderCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrderIntent(order: PendingOrderCacheEntity)

    @Query("UPDATE pending_orders_cache SET status = :status, brokerOrderId = :brokerOrderId, operationId = :operationId, errorCode = :errorCode, detailMessage = :detailMessage, updatedAtEpochMs = :updatedAt WHERE idempotencyKey = :key")
    suspend fun updateOrderIntentStatus(
        key: String,
        status: String,
        brokerOrderId: String = "",
        operationId: String = "",
        errorCode: String = "",
        detailMessage: String = "",
        updatedAt: Long = System.currentTimeMillis()
    )

    // ── Trading Settings ────────────────────────────────────────────────────
    @Query("SELECT * FROM trading_settings WHERE id = 1 LIMIT 1")
    fun observeTradingSettings(): Flow<TradingSettingsEntity?>

    @Query("SELECT * FROM trading_settings WHERE id = 1 LIMIT 1")
    suspend fun getTradingSettings(): TradingSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTradingSettings(settings: TradingSettingsEntity)

    // ── Server Status ───────────────────────────────────────────────────────
    @Query("SELECT * FROM server_status WHERE id = 1 LIMIT 1")
    fun observeServerStatus(): Flow<ServerStatusEntity?>

    @Query("SELECT * FROM server_status WHERE id = 1 LIMIT 1")
    suspend fun getServerStatus(): ServerStatusEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServerStatus(status: ServerStatusEntity)

    // ── Service Events ──────────────────────────────────────────────────────
    @Query("SELECT * FROM service_events ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecentServiceEvents(limit: Int = 80): Flow<List<ServiceEventEntity>>

    @Insert
    suspend fun insertServiceEvent(event: ServiceEventEntity)

    @Query("DELETE FROM service_events WHERE id NOT IN (SELECT id FROM service_events ORDER BY timestampEpochMs DESC, id DESC LIMIT 400)")
    suspend fun pruneServiceEvents()

    // ── Error Logs ──────────────────────────────────────────────────────────
    @Query("SELECT * FROM error_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecentErrorLogs(limit: Int = 60): Flow<List<ErrorLogEntity>>

    @Query("SELECT * FROM error_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    suspend fun getRecentErrorLogs(limit: Int = 60): List<ErrorLogEntity>

    @Insert
    suspend fun insertErrorLog(log: ErrorLogEntity)

    @Query("DELETE FROM error_logs WHERE id NOT IN (SELECT id FROM error_logs ORDER BY timestampEpochMs DESC, id DESC LIMIT 250)")
    suspend fun pruneErrorLogs()
}
