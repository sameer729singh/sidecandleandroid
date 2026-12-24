package com.sidecandle.app.execution

import android.content.Context
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.domain.TradingTerminal
import com.sidecandle.app.risk.OrderAuthorizationResult
import com.sidecandle.app.risk.RiskManager
import com.sidecandle.app.risk.TradingOrderRequest

data class AppLaunchResult(
    val launched: Boolean,
    val appName: String,
    val packageName: String,
    val message: String
)

interface TradingTerminalController {
    val terminal: TradingTerminal
    val displayName: String get() = terminal.displayName
    val packageName: String get() = terminal.packageName

    fun isInstalled(context: Context): Boolean
    fun getInstalledVersion(context: Context): String
    fun launch(context: Context): AppLaunchResult

    fun verifyOrderAllowed(
        request: TradingOrderRequest,
        riskManager: RiskManager,
        riskSettings: RiskSettings,
        openPositionsCount: Int = 0,
        dailyTradesCount: Int = 0,
        dailyLossUsd: Double = 0.0,
        realModeDoubleConfirmed: Boolean = false
    ): OrderAuthorizationResult = riskManager.authorizeOrder(
        request = request,
        riskSettings = riskSettings,
        openPositionsCount = openPositionsCount,
        dailyTradesCount = dailyTradesCount,
        dailyLossUsd = dailyLossUsd,
        realModeDoubleConfirmed = realModeDoubleConfirmed
    )
}

/**
 * Native controller for Side Candle's built-in internal Paper Broker Engine.
 */
class SideCandleBrokerController : TradingTerminalController {
    override val terminal: TradingTerminal = TradingTerminal.SIDE_CANDLE

    override fun isInstalled(context: Context): Boolean = true

    override fun getInstalledVersion(context: Context): String = "Built-in Native Engine"

    override fun launch(context: Context): AppLaunchResult = AppLaunchResult(
        launched = true,
        appName = displayName,
        packageName = packageName,
        message = "Side Candle Paper Broker is active inside the app."
    )
}
