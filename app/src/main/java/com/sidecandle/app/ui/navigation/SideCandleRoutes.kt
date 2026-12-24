package com.sidecandle.app.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

object SideCandleRoutes {
    // 5 Primary Floating Capsule Dock Tabs (V3.0: Home, Chart, Trade, Open, Bots)
    const val HOME_DASHBOARD = "home_dashboard"
    const val CHART_WORKSTATION = "chart_workstation"
    const val MANUAL_TRADE = "manual_trade"
    const val LIVE_POSITIONS = "live_positions"
    const val AUTO_TRADE = "auto_trade"

    // Secondary Routes (accessed via Home / Headers / Cards)
    const val HISTORY = "history" // 02 Insights (Analytics, Equity Curve, Trades, Signals, Alerts)
    const val SETTINGS = "settings"
    const val STRATEGIES = "strategies"
    const val CONNECTION_HEALTH = "connection_health"
    const val BATTERY_GUIDE = "battery_guide"
    const val ALERT_SETTINGS = "alert_settings"
    const val BROKER_ACCOUNT = "broker_account"
    const val EXNESS_DEMO_BRIDGE = "exness_demo_bridge"
    const val EXNESS_READ_ONLY = "exness_read_only"
    const val AUTO_TRADING_SETTINGS = "auto_trading_settings"
    const val AUTO_BOT_RESULT = "auto_bot_result"
    const val AUTO_BOT_RUN = "auto_bot_run"
    const val EMA_TRENDLINE_BOT = "ema_trendline_bot"
    const val HEDGE_BOT = "hedge_bot"
    const val CUSTOM_STRATEGY_EDITOR = "custom_strategy_editor/{strategyId}"
    const val CUSTOM_STRATEGY_MONITOR = "custom_strategy_monitor/{strategyId}"

    fun customStrategyEditor(strategyId: Long = 0L): String = "custom_strategy_editor/$strategyId"
    fun customStrategyMonitor(strategyId: Long): String = "custom_strategy_monitor/$strategyId"
}

data class TopLevelDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

val SIDE_CANDLE_BOTTOM_TABS = listOf(
    TopLevelDestination(
        route = SideCandleRoutes.HOME_DASHBOARD,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_tab_home"
    ),
    TopLevelDestination(
        route = SideCandleRoutes.CHART_WORKSTATION,
        labelRes = R.string.nav_chart,
        selectedIcon = Icons.Filled.CandlestickChart,
        unselectedIcon = Icons.Outlined.CandlestickChart,
        testTag = "nav_tab_chart"
    ),
    TopLevelDestination(
        route = SideCandleRoutes.MANUAL_TRADE,
        labelRes = R.string.nav_manual,
        selectedIcon = Icons.Filled.SwapHoriz,
        unselectedIcon = Icons.Outlined.SwapHoriz,
        testTag = "nav_tab_manual"
    ),
    TopLevelDestination(
        route = SideCandleRoutes.LIVE_POSITIONS,
        labelRes = R.string.nav_positions,
        selectedIcon = Icons.Filled.Work,
        unselectedIcon = Icons.Outlined.WorkOutline,
        testTag = "nav_tab_positions"
    ),
    TopLevelDestination(
        route = SideCandleRoutes.AUTO_TRADE,
        labelRes = R.string.nav_auto,
        selectedIcon = Icons.Filled.SmartToy,
        unselectedIcon = Icons.Outlined.SmartToy,
        testTag = "nav_tab_auto"
    )
)
