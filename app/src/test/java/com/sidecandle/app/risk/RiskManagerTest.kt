package com.sidecandle.app.risk

import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.domain.TradingTerminal
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskManagerTest {

    private val defaultRisk = RiskSettings(
        maxRiskPercent = 1.0,
        maxDailyLossUsd = 50.0,
        maxLotSize = 0.10,
        maxOpenPositions = 2,
        maxDailyTrades = 5
    )

    private fun sampleRequest(action: OrderActionType) = TradingOrderRequest(
        idempotencyKey = "idem-1001-${action.name}",
        action = action,
        symbol = "XAUUSD",
        direction = "BUY",
        lotSize = 0.01,
        stopLoss = 2640.0,
        takeProfit = 2660.0,
        terminal = TradingTerminal.SIDE_CANDLE,
        accountMode = AccountMode.DEMO
    )

    @Test
    fun `rejects every order path while monitoring is unverified or test mode is active`() {
        val riskManager = RiskManager()
        riskManager.enterMonitoringTestMode()

        assertTrue(riskManager.lockState.value.isLocked)
        for (action in OrderActionType.entries) {
            val result = riskManager.authorizeOrder(sampleRequest(action), defaultRisk)
            assertTrue("Expected $action to be rejected in test mode", result is OrderAuthorizationResult.Rejected)
        }
    }

    @Test
    fun `passing monitoring verification does NOT auto-enable trading until user explicitly enables it`() {
        val riskManager = RiskManager()
        riskManager.enterMonitoringTestMode()
        riskManager.exitMonitoringTestMode(allChecksPassed = true, summary = "10/10 passed")

        assertTrue(riskManager.lockState.value.monitoringVerified)
        assertFalse(riskManager.lockState.value.userAutomationEnabled)
        assertTrue(riskManager.lockState.value.isLocked)

        val beforeUserEnable = riskManager.authorizeOrder(sampleRequest(OrderActionType.OPEN), defaultRisk)
        assertTrue(beforeUserEnable is OrderAuthorizationResult.Rejected)

        assertTrue(riskManager.setUserAutomationEnabled(true))
        assertFalse(riskManager.lockState.value.isLocked)

        for (action in OrderActionType.entries) {
            val afterEnable = riskManager.authorizeOrder(sampleRequest(action), defaultRisk)
            assertTrue("Expected $action to be allowed after verification + explicit user enable", afterEnable is OrderAuthorizationResult.Allowed)
        }
    }

    @Test
    fun `emergency stop immediately blocks all order paths even after verification`() {
        val riskManager = RiskManager()
        riskManager.exitMonitoringTestMode(allChecksPassed = true, summary = "ok")
        assertTrue(riskManager.setUserAutomationEnabled(true))

        riskManager.engageEmergencyStop()
        assertTrue(riskManager.lockState.value.isLocked)
        for (action in OrderActionType.entries) {
            val result = riskManager.authorizeOrder(sampleRequest(action), defaultRisk)
            assertTrue(result is OrderAuthorizationResult.Rejected)
        }
    }
}
