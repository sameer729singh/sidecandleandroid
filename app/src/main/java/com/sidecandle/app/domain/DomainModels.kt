package com.sidecandle.app.domain

enum class EngineStatus(val label: String) {
    STOPPED("STOPPED"),
    MONITORING("MONITORING"),
    PAUSED("PAUSED"),
    AUTO_ARMED("AUTO-ARMED"),
    EMERGENCY_STOPPED("EMERGENCY STOPPED")
}

enum class TradingTerminal(
    val displayName: String,
    val packageName: String
) {
    SIDE_CANDLE("Side Candle Paper Broker", "com.sidecandle.app")
}

enum class AccountMode(val label: String) {
    DEMO("PAPER"),
    REAL("REAL")
}

enum class MarketCategory(
    val displayName: String,
    val supportsBrokerExecution: Boolean
) {
    GOLD("XAUUSD Gold", true),
    FOREX("Forex", true),
    CRYPTO("BTC / ETH Crypto", true),
    NSE("NSE India (Analysis Only)", false),
    BSE("BSE India (Analysis Only)", false)
}

enum class DirectionPermission(val label: String) {
    BOTH("BUY & SELL"),
    BUY_ONLY("BUY Only"),
    SELL_ONLY("SELL Only")
}

enum class LogicOperator(val label: String) {
    AND("ALL (AND)"),
    OR("ANY (OR)")
}

enum class LogLevel(val label: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERROR"),
    CRITICAL("CRITICAL")
}

data class RiskSettings(
    val maxRiskPercent: Double = 1.0,
    val maxDailyLossUsd: Double = 500.0,
    val maxLotSize: Double = 5.0,
    val maxOpenPositions: Int = 5,
    val maxDailyTrades: Int = 25,
    val tradingStartHourUtc: Int = 0,
    val tradingEndHourUtc: Int = 23
)

data class EnginePreferences(
    val engineStatus: EngineStatus = EngineStatus.STOPPED,
    val selectedTerminal: TradingTerminal = TradingTerminal.SIDE_CANDLE,
    val accountMode: AccountMode = AccountMode.DEMO,
    val realModeDoubleConfirmed: Boolean = false,
    val riskSettings: RiskSettings = RiskSettings()
)

object SupportedConstants {
    val TIMEFRAMES = listOf("1m", "5m", "15m", "30m", "1h", "4h", "1d", "1w")

    val STRATEGY_INDICATOR_PRESETS = listOf(
        "EMA 9 crosses above EMA 21",
        "EMA 9 crosses below EMA 21",
        "EMA 50 above EMA 200",
        "EMA 50 below EMA 200",
        "Close above EMA 50",
        "Close below EMA 50",
        "RSI above 50",
        "RSI below 50",
        "RSI oversold (< 30)",
        "RSI overbought (> 70)",
        "MACD bullish crossover",
        "MACD bearish crossover",
        "Bullish candle confirmation",
        "Bearish candle confirmation",
        "Price above Previous Day High",
        "Price below Previous Day Low",
        "Bounce off Support level",
        "Rejection at Resistance level",
        "Price crosses custom level"
    )
}

