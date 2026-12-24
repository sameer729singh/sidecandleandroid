package com.sidecandle.app.automation

import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.EngineStatus
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.domain.TradingTerminal

data class EngineTransitionResult(
    val accepted: Boolean,
    val newStatus: EngineStatus,
    val logLevel: LogLevel,
    val message: String
)

/**
 * Pure JVM state machine governing native chart monitoring, automation arming,
 * and emergency STOP ALL safety gates.
 */
object EngineStateMachine {

    fun requestStartChartMonitoring(
        isMarketFeedHealthy: Boolean,
        hasLoadedCandles: Boolean,
        enabledStrategiesCount: Int
    ): EngineTransitionResult {
        if (!isMarketFeedHealthy || !hasLoadedCandles) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = EngineStatus.STOPPED,
                logLevel = LogLevel.WARN,
                message = "Cannot start chart monitoring: Live market feed is not connected or candles have not loaded yet."
            )
        }
        if (enabledStrategiesCount <= 0) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = EngineStatus.STOPPED,
                logLevel = LogLevel.WARN,
                message = "Enable at least one strategy in the Strategies tab before starting chart monitoring."
            )
        }
        return EngineTransitionResult(
            accepted = true,
            newStatus = EngineStatus.MONITORING,
            logLevel = LogLevel.INFO,
            message = "Native chart monitoring active for $enabledStrategiesCount enabled strategy(ies) on verified market data."
        )
    }

    fun requestPauseMonitoring(currentStatus: EngineStatus): EngineTransitionResult {
        if (currentStatus == EngineStatus.STOPPED || currentStatus == EngineStatus.EMERGENCY_STOPPED) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = currentStatus,
                logLevel = LogLevel.INFO,
                message = "Monitoring is already stopped (${currentStatus.label})."
            )
        }
        return EngineTransitionResult(
            accepted = true,
            newStatus = EngineStatus.PAUSED,
            logLevel = LogLevel.INFO,
            message = "Chart monitoring paused by user. No new strategy signals will be evaluated."
        )
    }

    fun requestStartAutomaticTrading(
        accountMode: AccountMode,
        realModeDoubleConfirmed: Boolean,
        selectedTerminal: TradingTerminal,
        brokerReady: Boolean,
        isMarketFeedHealthy: Boolean,
        enabledStrategiesCount: Int
    ): EngineTransitionResult {
        if (!isMarketFeedHealthy) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = EngineStatus.STOPPED,
                logLevel = LogLevel.WARN,
                message = "Blocked: Live market feed must be connected and healthy before enabling automatic trading."
            )
        }
        if (accountMode == AccountMode.REAL && !realModeDoubleConfirmed) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = EngineStatus.STOPPED,
                logLevel = LogLevel.CRITICAL,
                message = "Blocked: REAL mode requires explicit double confirmation. DEMO / Paper mode is enforced by default."
            )
        }
        if (!brokerReady) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = EngineStatus.STOPPED,
                logLevel = LogLevel.WARN,
                message = "Blocked: Side Candle Paper Broker is not ready before arming automatic trading."
            )
        }
        if (enabledStrategiesCount <= 0) {
            return EngineTransitionResult(
                accepted = false,
                newStatus = EngineStatus.STOPPED,
                logLevel = LogLevel.WARN,
                message = "Blocked: Enable at least one strategy before arming automatic trading."
            )
        }
        return EngineTransitionResult(
            accepted = true,
            newStatus = EngineStatus.AUTO_ARMED,
            logLevel = LogLevel.WARN,
            message = "Automatic trading armed (${accountMode.label} • ${selectedTerminal.displayName}) on verified native chart feed."
        )
    }

    fun triggerEmergencyStopAll(): EngineTransitionResult {
        return EngineTransitionResult(
            accepted = true,
            newStatus = EngineStatus.EMERGENCY_STOPPED,
            logLevel = LogLevel.CRITICAL,
            message = "EMERGENCY STOP triggered: chart monitoring halted and all new broker order paths locked."
        )
    }
}
