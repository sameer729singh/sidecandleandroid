package com.sidecandle.app.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "broker_accounts")
data class BrokerAccountEntity(
    @PrimaryKey val accountId: String,
    val brokerName: String = "Exness",
    val accountName: String = "",
    val currency: String = "USD",
    val leverage: String = "",
    val tradeMode: String = "unknown",
    val accountStatus: String = "unknown",
    val executionMode: String = "unknown",
    val canTrade: Boolean = false,
    val gatewayHost: String = "",
    val accessPointUrl: String = "",
    val balance: String = "0.00",
    val equity: String = "0.00",
    val usedMargin: String = "0.00",
    val freeMargin: String = "0.00",
    val unrealizedPnl: String = "0.00",
    val lastVerifiedAtMs: Long = 0L,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "credentials_metadata")
data class CredentialsMetadataEntity(
    @PrimaryKey val credentialId: String,
    val provider: String = "Exness",
    val label: String = "Primary Exness API Key",
    val accountId: String = "",
    val maskedApiKeySuffix: String = "",
    val keyPairValid: Boolean = false,
    val status: String = "NOT_CONFIGURED",
    val expiresAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastUsedAtEpochMs: Long = 0L,
    val lastErrorMessage: String = ""
)

@Entity(tableName = "open_positions_cache")
data class OpenPositionCacheEntity(
    @PrimaryKey val positionId: String,
    val accountId: String = "",
    val instrument: String,
    val direction: String,
    val volume: String,
    val openPrice: String = "",
    val currentPrice: String = "",
    val stopLossPrice: String = "",
    val takeProfitPrice: String = "",
    val profit: String = "0.00",
    val state: String = "open",
    val createTime: String = "",
    val comment: String = "",
    val syncedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_orders_cache")
data class PendingOrderCacheEntity(
    @PrimaryKey val idempotencyKey: String,
    val brokerOrderId: String = "",
    val operationId: String = "",
    val accountId: String = "",
    val instrument: String,
    val orderType: String = "market",
    val side: String,
    val volume: String,
    val requestedPrice: String = "",
    val stopLossPrice: String = "",
    val takeProfitPrice: String = "",
    val status: String = "SUBMITTING", // SUBMITTING, PENDING_RECONCILIATION, CONFIRMED, REJECTED, FAILED, WORKING
    val comment: String = "",
    val errorCode: String = "",
    val detailMessage: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "trading_settings")
data class TradingSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val serverHost: String = "127.0.0.1",
    val serverPort: Int = 8765,
    val autoStartServer: Boolean = true,
    val monitoringEnabled: Boolean = false,
    val tradingPaused: Boolean = false,
    val reconcileRequired: Boolean = false,
    val selectedInstrument: String = "XAUUSD",
    val activeStrategyId: Long? = null,
    val activeStrategyName: String = "Manual / All Active Bots",
    val defaultLotSize: Double = 0.01,
    val stopLossPoints: Double = 0.0,
    val takeProfitPoints: Double = 0.0,
    val maxTradesPerDay: Int = 10,
    val maxLossPerDayUsd: Double = 100.0,
    val oneOpenPerSymbol: Boolean = true,
    val allowedSymbolsCsv: String = "",
    val optionalProxyUrl: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "server_status")
data class ServerStatusEntity(
    @PrimaryKey val id: Int = 1,
    val serverState: String = "STOPPED", // STOPPED, STARTING, RUNNING, ERROR
    val brokerState: String = "DISCONNECTED", // DISCONNECTED, RECONNECTING, CONNECTED, AUTH_ERROR
    val engineState: String = "STOPPED", // STOPPED, PAUSED, RUNNING
    val localAddress: String = "127.0.0.1",
    val port: Int = 8765,
    val startedAtEpochMs: Long = 0L,
    val lastHeartbeatEpochMs: Long = 0L,
    val lastSuccessfulApiEpochMs: Long = 0L,
    val lastError: String = "",
    val openPositionsCount: Int = 0,
    val reconcileRequired: Boolean = false,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "service_events")
data class ServiceEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val source: String, // SERVER, BROKER, ENGINE, FGS, BOOT, WORKER, RECONCILER
    val eventType: String,
    val severity: String = "INFO", // INFO, WARN, ERROR
    val message: String
)

@Entity(tableName = "error_logs")
data class ErrorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val component: String,
    val errorCode: String = "",
    val httpStatus: Int? = null,
    val message: String,
    val resolved: Boolean = false
)
