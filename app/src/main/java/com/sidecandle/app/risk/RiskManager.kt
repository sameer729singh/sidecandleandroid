package com.sidecandle.app.risk

import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.domain.TradingTerminal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class OrderActionType {
    OPEN,
    MODIFY,
    CLOSE,
    EDIT_SL_TP
}

data class TradingOrderRequest(
    val idempotencyKey: String,
    val action: OrderActionType,
    val symbol: String,
    val direction: String, // "BUY" or "SELL"
    val lotSize: Double,
    val stopLoss: Double?,
    val takeProfit: Double?,
    val terminal: TradingTerminal,
    val accountMode: AccountMode
)

data class TradingLockState(
    val monitoringTestModeActive: Boolean = false,
    val monitoringVerified: Boolean = false,
    val userAutomationEnabled: Boolean = false,
    val emergencyStopActive: Boolean = false,
    val lastLockReason: String = "Chart monitoring has not passed diagnostic verification yet."
) {
    val isLocked: Boolean
        get() = monitoringTestModeActive || !monitoringVerified || !userAutomationEnabled || emergencyStopActive

    val summaryLabel: String
        get() = when {
            emergencyStopActive -> "LOCKED (EMERGENCY STOP ALL)"
            monitoringTestModeActive -> "LOCKED (MONITORING TEST MODE)"
            !monitoringVerified -> "LOCKED (MONITORING UNVERIFIED)"
            !userAutomationEnabled -> "LOCKED (AUTOMATION OFF)"
            else -> "UNLOCKED (VERIFIED + USER ARMED)"
        }
}

sealed class OrderAuthorizationResult {
    data object Allowed : OrderAuthorizationResult()
    data class Rejected(val reason: String) : OrderAuthorizationResult()
}

/**
 * Central mandatory RiskManager and TradingLock.
 * Every order path (OPEN, MODIFY, CLOSE, EDIT_SL_TP) MUST pass authorizeOrder().
 * Diagnostics never receive a TradingTerminalController reference and always hold monitoringTestModeActive = true.
 */
class RiskManager {

    private val _lockState = MutableStateFlow(TradingLockState())
    val lockState: StateFlow<TradingLockState> = _lockState.asStateFlow()

    fun enterMonitoringTestMode(reason: String = "Chart monitoring diagnostic test in progress.") {
        _lockState.update {
            it.copy(
                monitoringTestModeActive = true,
                userAutomationEnabled = false,
                lastLockReason = reason
            )
        }
    }

    fun exitMonitoringTestMode(allChecksPassed: Boolean, summary: String) {
        _lockState.update {
            it.copy(
                monitoringTestModeActive = false,
                monitoringVerified = allChecksPassed,
                // Never auto-enable trading when tests pass; user must explicitly re-enable automation.
                userAutomationEnabled = false,
                lastLockReason = if (allChecksPassed) {
                    "Monitoring verified. Trading remains locked until you explicitly enable automatic trading."
                } else {
                    summary
                }
            )
        }
    }

    fun invalidateMonitoringVerification(reason: String) {
        _lockState.update {
            it.copy(
                monitoringVerified = false,
                userAutomationEnabled = false,
                lastLockReason = reason
            )
        }
    }

    fun setUserAutomationEnabled(enabled: Boolean): Boolean {
        val current = _lockState.value
        if (enabled && (current.monitoringTestModeActive || !current.monitoringVerified || current.emergencyStopActive)) {
            _lockState.update {
                it.copy(
                    userAutomationEnabled = false,
                    lastLockReason = "Cannot enable automation while test mode is active, emergency stop is engaged, or monitoring is unverified."
                )
            }
            return false
        }
        _lockState.update {
            it.copy(
                userAutomationEnabled = enabled,
                lastLockReason = if (enabled) {
                    "Automation armed by user after verified monitoring checks."
                } else {
                    "Automation disabled by user."
                }
            )
        }
        return true
    }

    fun engageEmergencyStop(reason: String = "Emergency STOP ALL activated.") {
        _lockState.update {
            it.copy(
                emergencyStopActive = true,
                userAutomationEnabled = false,
                lastLockReason = reason
            )
        }
    }

    fun resetEmergencyStop() {
        _lockState.update {
            it.copy(
                emergencyStopActive = false,
                userAutomationEnabled = false,
                lastLockReason = "Emergency stop cleared. Re-verify monitoring and explicitly re-arm automation to resume."
            )
        }
    }

    fun authorizeOrder(
        request: TradingOrderRequest,
        riskSettings: RiskSettings,
        openPositionsCount: Int = 0,
        dailyTradesCount: Int = 0,
        dailyLossUsd: Double = 0.0,
        realModeDoubleConfirmed: Boolean = false
    ): OrderAuthorizationResult {
        val state = _lockState.value

        if (state.emergencyStopActive) {
            return OrderAuthorizationResult.Rejected("Order ${request.action} blocked: Emergency STOP ALL is active.")
        }
        if (state.monitoringTestModeActive) {
            return OrderAuthorizationResult.Rejected("Order ${request.action} blocked: MonitoringTestMode / diagnostic lock is active.")
        }
        if (!state.monitoringVerified) {
            return OrderAuthorizationResult.Rejected("Order ${request.action} blocked: TradingView chart monitoring is not verified.")
        }
        if (!state.userAutomationEnabled) {
            return OrderAuthorizationResult.Rejected("Order ${request.action} blocked: User has not explicitly enabled automatic trading.")
        }
        if (request.accountMode == AccountMode.REAL && !realModeDoubleConfirmed) {
            return OrderAuthorizationResult.Rejected("Order ${request.action} blocked: REAL mode requires explicit double confirmation.")
        }
        if (request.idempotencyKey.isBlank()) {
            return OrderAuthorizationResult.Rejected("Order ${request.action} blocked: Missing idempotency key.")
        }
        if (request.action == OrderActionType.OPEN) {
            if (request.lotSize <= 0.0 || request.lotSize > riskSettings.maxLotSize) {
                return OrderAuthorizationResult.Rejected(
                    "Order OPEN blocked: Lot size ${request.lotSize} exceeds max lot ${riskSettings.maxLotSize}."
                )
            }
            if (openPositionsCount >= riskSettings.maxOpenPositions) {
                return OrderAuthorizationResult.Rejected(
                    "Order OPEN blocked: Open positions ($openPositionsCount) reached limit (${riskSettings.maxOpenPositions})."
                )
            }
            if (dailyTradesCount >= riskSettings.maxDailyTrades) {
                return OrderAuthorizationResult.Rejected(
                    "Order OPEN blocked: Daily trades ($dailyTradesCount) reached limit (${riskSettings.maxDailyTrades})."
                )
            }
            if (dailyLossUsd >= riskSettings.maxDailyLossUsd) {
                return OrderAuthorizationResult.Rejected(
                    "Order OPEN blocked: Daily loss ($dailyLossUsd USD) reached max daily loss (${riskSettings.maxDailyLossUsd} USD)."
                )
            }
        }
        return OrderAuthorizationResult.Allowed
    }
}
