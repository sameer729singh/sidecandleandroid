package com.sidecandle.app.broker

import com.sidecandle.app.domain.AccountMode
import java.util.Locale

enum class BrokerExecutionMode(
    val displayName: String,
    val shortBadge: String,
    val description: String
) {
    PAPER_SIMULATION(
        displayName = "Side Candle Paper Broker",
        shortBadge = "PAPER BROKER",
        description = "Simulated trading execution powered by Side Candle's live chart market-price feed."
    );

    companion object {
        fun fromRaw(raw: String?): BrokerExecutionMode = PAPER_SIMULATION
    }
}

enum class AutoTradingExecutionMode(
    val label: String,
    val badge: String,
    val description: String
) {
    ALERT_ONLY(
        label = "Alert Only",
        badge = "ALERT ONLY",
        description = "Monitors charts and raises full-screen signals without opening paper trades."
    ),
    MANUAL_APPROVAL(
        label = "Manual Approval",
        badge = "MANUAL APPROVAL",
        description = "Shows full-screen signal alert and waits for you to tap APPROVE TRADE before opening in Side Candle Broker."
    ),
    AUTOMATIC_EXECUTION(
        label = "Automatic Execution",
        badge = "AUTO EXECUTE",
        description = "Executes validated strategy signals automatically in Side Candle Paper Broker once live quotes and risk checks pass."
    );

    companion object {
        fun fromRaw(raw: String?): AutoTradingExecutionMode =
            runCatching { valueOf((raw ?: "").uppercase(Locale.US)) }
                .getOrDefault(AUTOMATIC_EXECUTION)
    }
}

enum class PositionSizingMode(val label: String) {
    FIXED_LOT("Fixed Lot Size"),
    RISK_PERCENT("Risk % of Equity");

    companion object {
        fun fromRaw(raw: String?): PositionSizingMode =
            runCatching { valueOf((raw ?: "").uppercase(Locale.US)) }
                .getOrDefault(FIXED_LOT)
    }
}

data class AutoTradingConfig(
    val autoTradingEnabled: Boolean = true,
    val executionMode: AutoTradingExecutionMode = AutoTradingExecutionMode.AUTOMATIC_EXECUTION,
    val accountMode: AccountMode = AccountMode.DEMO,
    val tradingSymbol: String = "XAUUSD",
    val positionSizingMode: PositionSizingMode = PositionSizingMode.FIXED_LOT,
    val fixedLotSize: Double = 0.01,
    val riskPercentPerTrade: Double = 1.0,
    val defaultStopLossPoints: Double = 250.0,
    val defaultTakeProfitPoints: Double = 500.0,
    val maxOpenPositions: Int = 5,
    val maxDailyLossUsd: Double = 500.0,
    val maxDailyTrades: Int = 25,
    val maxSpreadPoints: Double = 80.0,
    val sessionStartHourUtc: Int = 0,
    val sessionEndHourUtc: Int = 23,
    val selectedStrategyName: String = "All Enabled Strategies",
    val duplicateSignalCooldownSeconds: Int = 60,
    val brokerServerBaseUrl: String = ""
)

enum class OrderExecutionType(val label: String, val isPending: Boolean) {
    MARKET("Market Execution", false),
    BUY_LIMIT("Buy Limit", true),
    SELL_LIMIT("Sell Limit", true),
    BUY_STOP("Buy Stop", true),
    SELL_STOP("Sell Stop", true);

    companion object {
        fun fromRaw(raw: String?): OrderExecutionType =
            runCatching { valueOf((raw ?: "").uppercase(Locale.US)) }.getOrDefault(MARKET)
    }
}

enum class TradeOrigin(val label: String) {
    MANUAL("Manual"),
    AUTO("Auto");

    companion object {
        fun fromRaw(raw: String?): TradeOrigin =
            if (raw.equals("MANUAL", ignoreCase = true) || raw?.contains("Manual", ignoreCase = true) == true) {
                MANUAL
            } else {
                AUTO
            }
    }
}

data class BrokerPendingOrder(
    val orderId: String,
    val idempotencyKey: String = orderId,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val orderType: OrderExecutionType,
    val lotSize: Double,
    val entryPrice: Double,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val origin: TradeOrigin = TradeOrigin.MANUAL,
    val strategyName: String = "Manual Order",
    val status: String = "PENDING",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

data class BotActivityEvent(
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val stage: String, // "MONITOR", "INDICATOR", "SIGNAL", "RISK", "ORDER", "BROKER", "ERROR"
    val symbol: String,
    val message: String,
    val severity: String = "INFO" // "INFO", "SUCCESS", "WARN", "ERROR"
)

data class BrokerAccountSnapshot(
    val accountId: String = "SC-PAPER-001",
    val accountName: String = "Side Candle Paper Account",
    val executionMode: BrokerExecutionMode = BrokerExecutionMode.PAPER_SIMULATION,
    val accountMode: AccountMode = AccountMode.DEMO,
    val currency: String = "USD",
    val initialBalance: Double = 10_000.0,
    val balance: Double = 10_000.0,
    val equity: Double = 10_000.0,
    val usedMargin: Double = 0.0,
    val freeMargin: Double = 10_000.0,
    val availableMargin: Double = 10_000.0,
    val marginLevel: Double? = null,
    val leverage: Int = 200,
    val floatingPnlUsd: Double = 0.0,
    val closedPnlUsd: Double = 0.0,
    val openPositionsCount: Int = 0,
    val pendingOrdersCount: Int = 0,
    val connected: Boolean = true,
    val statusMessage: String = "Side Candle Paper Broker active • Simulated execution on live chart prices",
    val lastSyncedEpochMs: Long = System.currentTimeMillis(),
    val availableInstruments: List<String> = DEFAULT_INSTRUMENTS
) {
    companion object {
        val DEFAULT_INSTRUMENTS = listOf(
            "XAUUSD", "BTCUSDT", "ETHUSDT", "EURUSD", "GBPUSD", "USDJPY", "US30", "NAS100"
        )
    }
}

data class BrokerInstrumentQuote(
    val symbol: String,
    val bid: Double,
    val ask: Double,
    val lastPrice: Double = (bid + ask) / 2.0,
    val spreadPoints: Double,
    val pointSize: Double,
    val minVolume: Double = 0.01,
    val maxVolume: Double = 100.0,
    val volumeStep: Double = 0.01,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val verifiedFromLiveFeed: Boolean = true
) {
    val mid: Double get() = (bid + ask) / 2.0
    val spreadPrice: Double get() = (ask - bid).coerceAtLeast(0.0)
}

data class TradeEstimate(
    val symbol: String,
    val direction: String,
    val lotSize: Double,
    val entryPrice: Double,
    val estimatedMarginUsd: Double,
    val estimatedSpreadCostUsd: Double,
    val estimatedSlPnlUsd: Double? = null,
    val estimatedTpPnlUsd: Double? = null,
    val contractSize: Double = 100_000.0,
    val leverage: Int = 200
)

data class BrokerOrderRequest(
    val idempotencyKey: String,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val lotSize: Double,
    val entryPrice: Double,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val strategyName: String,
    val reason: String,
    val accountId: String = "SC-PAPER-001",
    val accountMode: AccountMode = AccountMode.DEMO,
    val comment: String = "SideCandle",
    val orderType: OrderExecutionType = OrderExecutionType.MARKET,
    val origin: TradeOrigin = TradeOrigin.MANUAL,
    val basketId: String? = null,
    val magicNumber: Int = 0
)

enum class BrokerExecutionOutcome {
    EXECUTED,
    PENDING_PLACED,
    REJECTED,
    FAILED
}

data class BrokerOrderResponse(
    val outcome: BrokerExecutionOutcome,
    val brokerOrderId: String? = null,
    val positionId: Long? = null,
    val idempotencyKey: String,
    val executedPrice: Double? = null,
    val executedLotSize: Double? = null,
    val requiredMarginUsd: Double = 0.0,
    val executionCostUsd: Double = 0.0,
    val message: String,
    val timestampEpochMs: Long = System.currentTimeMillis()
) {
    val isConfirmed: Boolean
        get() = outcome == BrokerExecutionOutcome.EXECUTED || outcome == BrokerExecutionOutcome.PENDING_PLACED
}

data class OrderExecutionFeedback(
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val symbol: String = "",
    val direction: String = "",
    val outcome: BrokerExecutionOutcome = BrokerExecutionOutcome.EXECUTED,
    val brokerOrderId: String? = null,
    val executedPrice: Double? = null,
    val message: String = ""
) {
    val isError: Boolean
        get() = outcome == BrokerExecutionOutcome.REJECTED || outcome == BrokerExecutionOutcome.FAILED
}

data class BrokerModifyResult(
    val success: Boolean,
    val message: String
)

data class BrokerCloseResult(
    val success: Boolean,
    val exitPrice: Double? = null,
    val realizedPnlUsd: Double? = null,
    val message: String
)

data class BrokerBackendStatus(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val serverUrl: String = "",
    val statusMessage: String = "Running natively on-device (no external server required)"
)
