package com.sidecandle.app

import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.broker.AutoTradingRiskGuard
import com.sidecandle.app.broker.BrokerAccountSnapshot
import com.sidecandle.app.broker.PreTradeCheckResult
import com.sidecandle.app.broker.PreTradeValidationContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests verifying automatic alert trade defaults, live-or-alert price fallback
 * during manual approval & auto-trade, and directional SL/TP safety normalization.
 */
class AlertApprovalAndAutoTradeTest {

    @Test
    fun defaultAutoTradingConfig_enablesAutomaticExecutionOutOfTheBox() {
        val cfg = AutoTradingConfig()
        assertTrue(cfg.autoTradingEnabled)
        assertEquals(AutoTradingExecutionMode.AUTOMATIC_EXECUTION, cfg.executionMode)
        assertEquals(AutoTradingExecutionMode.AUTOMATIC_EXECUTION, AutoTradingExecutionMode.fromRaw(null))
    }

    @Test
    fun manualApproval_succeedsWithAlertPriceFallbackWhenLiveQuoteIsNull() {
        val cfg = AutoTradingConfig(autoTradingEnabled = false, executionMode = AutoTradingExecutionMode.MANUAL_APPROVAL)
        val account = BrokerAccountSnapshot(
            balance = 10_000.0,
            equity = 10_000.0,
            freeMargin = 10_000.0,
            leverage = 100
        )

        val result = AutoTradingRiskGuard.validate(
            ctx = PreTradeValidationContext(
                config = cfg,
                emergencyStopActive = false,
                monitoringTestModeActive = false,
                symbol = "XAUUSD",
                direction = "BUY",
                detectedChartPrice = 2655.40,
                brokerQuote = null,
                accountSnapshot = account,
                openPositionsCount = 0,
                todayTradesCount = 0,
                todayRealizedLossUsd = 0.0,
                lastSignalEpochMsForKey = null,
                duplicateIdempotencyExists = false,
                requireLiveQuote = false,
                isManualApprovalOverride = true,
                isMarketFeedHealthy = false
            ),
            requestedSl = 2652.00,
            requestedTp = 2662.00
        )

        assertTrue("Expected Approved with alert price fallback, got $result", result is PreTradeCheckResult.Approved)
        val approved = result as PreTradeCheckResult.Approved
        assertEquals(2655.40, approved.effectiveEntryPrice, 1e-4)
        assertEquals(2652.00, approved.computedStopLoss ?: 0.0, 1e-4)
        assertEquals(2662.00, approved.computedTakeProfit ?: 0.0, 1e-4)
    }

    @Test
    fun automaticExecution_succeedsWithAlertPriceFallbackWhenAutoTradeIsEnabled() {
        val cfg = AutoTradingConfig() // enabled + AUTOMATIC_EXECUTION by default
        val account = BrokerAccountSnapshot(
            balance = 10_000.0,
            equity = 10_000.0,
            freeMargin = 10_000.0,
            leverage = 100
        )

        val result = AutoTradingRiskGuard.validate(
            ctx = PreTradeValidationContext(
                config = cfg,
                emergencyStopActive = false,
                monitoringTestModeActive = false,
                symbol = "EURUSD",
                direction = "SELL",
                detectedChartPrice = 1.0850,
                brokerQuote = null,
                accountSnapshot = account,
                openPositionsCount = 0,
                todayTradesCount = 0,
                todayRealizedLossUsd = 0.0,
                lastSignalEpochMsForKey = null,
                duplicateIdempotencyExists = false,
                requireLiveQuote = false,
                isManualApprovalOverride = false,
                isMarketFeedHealthy = false
            ),
            requestedSl = null,
            requestedTp = null
        )

        assertTrue("Expected Approved for automatic execution, got $result", result is PreTradeCheckResult.Approved)
        val approved = result as PreTradeCheckResult.Approved
        assertEquals(1.0850, approved.effectiveEntryPrice, 1e-5)
        assertNotNull(approved.computedStopLoss)
        assertNotNull(approved.computedTakeProfit)
        assertTrue(approved.computedStopLoss!! > approved.effectiveEntryPrice)
        assertTrue(approved.computedTakeProfit!! < approved.effectiveEntryPrice)
    }

    @Test
    fun delayedApproval_recalculatesInvertedSlTpSoBrokerNeverRejects() {
        // Suppose a BUY alert originally fired at 2650 with SL=2648, TP=2655,
        // but by the time user taps Approve, live price jumped to 2657 (above old TP!)
        val (buySl, buyTp) = AutoTradingRiskGuard.computeDefaultSlTp(
            symbol = "XAUUSD",
            direction = "BUY",
            entryPrice = 2657.0,
            existingSl = 2648.0, // still valid (< 2657)
            existingTp = 2655.0, // inverted (<= 2657)! Must be recalculated above 2657
            defaultSlPoints = 250.0,
            defaultTpPoints = 500.0
        )
        assertEquals(2648.0, buySl ?: 0.0, 1e-4)
        assertTrue("Expected recalculated BUY TP > 2657, got $buyTp", (buyTp ?: 0.0) > 2657.0)

        // Suppose a SELL alert's old SL is now below current entry -> must be recalculated above entry
        val (sellSl, sellTp) = AutoTradingRiskGuard.computeDefaultSlTp(
            symbol = "XAUUSD",
            direction = "SELL",
            entryPrice = 2670.0,
            existingSl = 2665.0, // inverted (<= 2670) for SELL!
            existingTp = 2660.0, // still valid (< 2670)
            defaultSlPoints = 250.0,
            defaultTpPoints = 500.0
        )
        assertTrue("Expected recalculated SELL SL > 2670, got $sellSl", (sellSl ?: 0.0) > 2670.0)
        assertEquals(2660.0, sellTp ?: 0.0, 1e-4)
    }

    @Test
    fun defaultAlertPreferences_voiceMessageAlertsAreOffByDefault() {
        val prefs = com.sidecandle.app.alerts.AlertPreferences()
        assertEquals(false, prefs.voiceEnabled)
        assertEquals(
            false,
            prefs.shouldSpeakVoice(
                com.sidecandle.app.alerts.TradingAlertType.BUY,
                com.sidecandle.app.alerts.AlertPriority.CRITICAL
            )
        )
        assertEquals(
            false,
            prefs.shouldSpeakVoice(
                com.sidecandle.app.alerts.TradingAlertType.SELL,
                com.sidecandle.app.alerts.AlertPriority.HIGH
            )
        )
        assertEquals(
            false,
            prefs.shouldSpeakVoice(
                com.sidecandle.app.alerts.TradingAlertType.INFORMATION,
                com.sidecandle.app.alerts.AlertPriority.MEDIUM
            )
        )

        val enabled = prefs.copy(voiceEnabled = true)
        assertTrue(
            enabled.shouldSpeakVoice(
                com.sidecandle.app.alerts.TradingAlertType.BUY,
                com.sidecandle.app.alerts.AlertPriority.CRITICAL
            )
        )
    }
}
