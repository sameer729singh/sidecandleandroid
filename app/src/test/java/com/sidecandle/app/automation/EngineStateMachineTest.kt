package com.sidecandle.app.automation

import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.EngineStatus
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.domain.TradingTerminal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineStateMachineTest {

    @Test
    fun `start chart monitoring rejects when feed unhealthy or candles missing or zero strategies`() {
        val unhealthy = EngineStateMachine.requestStartChartMonitoring(
            isMarketFeedHealthy = false,
            hasLoadedCandles = true,
            enabledStrategiesCount = 2
        )
        assertFalse(unhealthy.accepted)

        val noCandles = EngineStateMachine.requestStartChartMonitoring(
            isMarketFeedHealthy = true,
            hasLoadedCandles = false,
            enabledStrategiesCount = 2
        )
        assertFalse(noCandles.accepted)

        val noStrategies = EngineStateMachine.requestStartChartMonitoring(
            isMarketFeedHealthy = true,
            hasLoadedCandles = true,
            enabledStrategiesCount = 0
        )
        assertFalse(noStrategies.accepted)
    }

    @Test
    fun `start chart monitoring accepts when feed healthy candles loaded and strategy enabled`() {
        val result = EngineStateMachine.requestStartChartMonitoring(
            isMarketFeedHealthy = true,
            hasLoadedCandles = true,
            enabledStrategiesCount = 1
        )
        assertTrue(result.accepted)
        assertEquals(EngineStatus.MONITORING, result.newStatus)
    }

    @Test
    fun `start automatic trading blocks unhealthy feed unconfirmed real mode and missing broker`() {
        val unhealthyFeed = EngineStateMachine.requestStartAutomaticTrading(
            accountMode = AccountMode.DEMO,
            realModeDoubleConfirmed = false,
            selectedTerminal = TradingTerminal.SIDE_CANDLE,
            brokerReady = true,
            isMarketFeedHealthy = false,
            enabledStrategiesCount = 1
        )
        assertFalse(unhealthyFeed.accepted)

        val unconfirmedReal = EngineStateMachine.requestStartAutomaticTrading(
            accountMode = AccountMode.REAL,
            realModeDoubleConfirmed = false,
            selectedTerminal = TradingTerminal.SIDE_CANDLE,
            brokerReady = true,
            isMarketFeedHealthy = true,
            enabledStrategiesCount = 1
        )
        assertFalse(unconfirmedReal.accepted)
        assertEquals(LogLevel.CRITICAL, unconfirmedReal.logLevel)

        val missingBroker = EngineStateMachine.requestStartAutomaticTrading(
            accountMode = AccountMode.DEMO,
            realModeDoubleConfirmed = false,
            selectedTerminal = TradingTerminal.SIDE_CANDLE,
            brokerReady = false,
            isMarketFeedHealthy = true,
            enabledStrategiesCount = 1
        )
        assertFalse(missingBroker.accepted)
    }

    @Test
    fun `start automatic trading arms cleanly on DEMO when feed and broker ready`() {
        val result = EngineStateMachine.requestStartAutomaticTrading(
            accountMode = AccountMode.DEMO,
            realModeDoubleConfirmed = false,
            selectedTerminal = TradingTerminal.SIDE_CANDLE,
            brokerReady = true,
            isMarketFeedHealthy = true,
            enabledStrategiesCount = 1
        )
        assertTrue(result.accepted)
        assertEquals(EngineStatus.AUTO_ARMED, result.newStatus)
    }

    @Test
    fun `emergency stop all always returns EMERGENCY_STOPPED with CRITICAL severity`() {
        val result = EngineStateMachine.triggerEmergencyStopAll()
        assertTrue(result.accepted)
        assertEquals(EngineStatus.EMERGENCY_STOPPED, result.newStatus)
        assertEquals(LogLevel.CRITICAL, result.logLevel)
    }
}
