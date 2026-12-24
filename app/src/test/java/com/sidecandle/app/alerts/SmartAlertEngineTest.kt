package com.sidecandle.app.alerts

import com.sidecandle.app.db.BrokerPositionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartAlertEngineTest {

    @Test
    fun confirmedLiveChartBuySignalProducesCriticalAlertWithSlTpAndSpokenMessage() {
        val engine = SmartAlertEngine()
        val now = 1_700_000_000_000L
        val alert = engine.evaluateLiveChartSignal(
            signalId = "sig_xau_1",
            symbol = "XAUUSD",
            timeframe = "5m",
            direction = "BUY",
            strategyName = "EMA 9/21 Crossover",
            price = 2350.0,
            stopLossPrice = 2345.0,
            takeProfitPrice = 2360.0,
            reason = "EMA 9 crossed above EMA 21 on closed 5m candle",
            marketCondition = "Bullish",
            isConfirmedClose = true,
            alertPreferences = AlertPreferences(),
            nowMillis = now
        )

        assertNotNull(alert)
        assertEquals(TradingAlertType.BUY, alert!!.alertType)
        assertEquals(AlertPriority.CRITICAL, alert.priority)
        assertEquals(AlertSource.LIVE_CHART_ENGINE, alert.source)
        assertEquals("XAUUSD", alert.instrument)
        assertEquals(2350.0, alert.suggestedEntryPrice!!, 0.001)
        assertEquals(2345.0, alert.stopLossPrice!!, 0.001)
        assertEquals(2360.0, alert.takeProfitPrice!!, 0.001)
        assertTrue(alert.spokenMessage.contains("Gold BUY signal detected"))
    }

    @Test
    fun duplicateSignalFingerprintIsBlockedEvenAfterCooldown() {
        val engine = SmartAlertEngine()
        val t0 = 1_700_000_000_000L

        val first = engine.evaluateLiveChartSignal(
            signalId = "sig_bar_100",
            symbol = "EURUSD",
            timeframe = "15m",
            direction = "SELL",
            strategyName = "RSI 14 Reversal",
            price = 1.0850,
            stopLossPrice = 1.0875,
            takeProfitPrice = 1.0800,
            reason = "RSI crossed below 70",
            marketCondition = "Bearish",
            isConfirmedClose = true,
            alertPreferences = AlertPreferences(cooldownSeconds = 30),
            nowMillis = t0
        )
        assertNotNull(first)

        val duplicate = engine.evaluateLiveChartSignal(
            signalId = "sig_bar_100",
            symbol = "EURUSD",
            timeframe = "15m",
            direction = "SELL",
            strategyName = "RSI 14 Reversal",
            price = 1.0850,
            stopLossPrice = 1.0875,
            takeProfitPrice = 1.0800,
            reason = "RSI crossed below 70",
            marketCondition = "Bearish",
            isConfirmedClose = true,
            alertPreferences = AlertPreferences(cooldownSeconds = 30),
            nowMillis = t0 + 120_000L
        )
        assertNull(duplicate)
    }

    @Test
    fun cooldownBlocksNewSignalOnSameGroupUntilWindowElapses() {
        val engine = SmartAlertEngine()
        val t0 = 1_700_000_000_000L
        val prefs = AlertPreferences(cooldownSeconds = 30)

        val first = engine.evaluateLiveChartSignal(
            signalId = "sig_1",
            symbol = "BTCUSDT",
            timeframe = "1m",
            direction = "BUY",
            strategyName = "EMA Cross",
            price = 95_000.0,
            stopLossPrice = 94_500.0,
            takeProfitPrice = 96_000.0,
            reason = "Cross up",
            marketCondition = "Bullish",
            isConfirmedClose = true,
            alertPreferences = prefs,
            nowMillis = t0
        )
        assertNotNull(first)

        val blocked = engine.evaluateLiveChartSignal(
            signalId = "sig_2",
            symbol = "BTCUSDT",
            timeframe = "1m",
            direction = "BUY",
            strategyName = "EMA Cross",
            price = 95_100.0,
            stopLossPrice = 94_600.0,
            takeProfitPrice = 96_100.0,
            reason = "Cross up",
            marketCondition = "Bullish",
            isConfirmedClose = true,
            alertPreferences = prefs,
            nowMillis = t0 + 15_000L
        )
        assertNull(blocked)

        val allowed = engine.evaluateLiveChartSignal(
            signalId = "sig_3",
            symbol = "BTCUSDT",
            timeframe = "1m",
            direction = "BUY",
            strategyName = "EMA Cross",
            price = 95_200.0,
            stopLossPrice = 94_700.0,
            takeProfitPrice = 96_200.0,
            reason = "Cross up",
            marketCondition = "Bullish",
            isConfirmedClose = true,
            alertPreferences = prefs,
            nowMillis = t0 + 35_000L
        )
        assertNotNull(allowed)
    }

    @Test
    fun openPositionStopLossAndTakeProfitTriggerHonestAlerts() {
        val engine = SmartAlertEngine()
        val now = 1_700_000_000_000L
        val pos = BrokerPositionEntity(
            id = 42L,
            brokerOrderId = "EX-100",
            idempotencyKey = "SC-100",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.02,
            entryPrice = 2360.0,
            currentPrice = 2349.5,
            stopLoss = 2350.0,
            takeProfit = 2380.0,
            floatingPnlUsd = -21.0,
            realizedPnlUsd = null,
            executionMethod = "PAPER_SIMULATION",
            accountMode = "DEMO",
            strategyName = "EMA 9/21",
            executionStatus = "OPEN",
            brokerResponse = "OK",
            openedAtEpochMs = now - 60_000L,
            closedAtEpochMs = null,
            updatedAtEpochMs = now
        )

        val alerts = engine.evaluateOpenPositionsSlTp(
            symbol = "XAUUSD",
            timeframe = "5m",
            livePrice = 2349.5,
            openPositions = listOf(pos),
            alertPreferences = AlertPreferences(),
            nowMillis = now
        )
        assertEquals(1, alerts.size)
        assertEquals(AlertCategory.SL_TP_LEVEL, alerts.first().category)
        assertEquals(TradingAlertType.WARNING, alerts.first().alertType)
        assertEquals(AlertPriority.CRITICAL, alerts.first().priority)
    }

    @Test
    fun trendChangeFiresOnlyOnActualDirectionFlip() {
        val engine = SmartAlertEngine()
        val t0 = 1_700_000_000_000L

        // First observation establishes baseline without alerting
        assertNull(engine.evaluateTrendChange("XAUUSD", "5m", 2350.0, "Bullish", AlertPreferences(), t0))
        // Same trend -> no alert
        assertNull(engine.evaluateTrendChange("XAUUSD", "5m", 2352.0, "Bullish", AlertPreferences(), t0 + 60_000L))
        // Flip to Bearish -> fires trend change alert
        val flip = engine.evaluateTrendChange("XAUUSD", "5m", 2340.0, "Bearish", AlertPreferences(), t0 + 120_000L)
        assertNotNull(flip)
        assertEquals(AlertCategory.TREND_CHANGE, flip!!.category)
    }

    @Test
    fun defaultPreferencesMatchConfirmedUserChoices() {
        val defaults = AlertPreferences()
        assertEquals(30, defaults.cooldownSeconds)
        assertTrue(defaults.shouldLaunchFullScreen(TradingAlertType.INFORMATION, AlertPriority.LOW))
        assertFalse(defaults.voiceEnabled)
        assertFalse(defaults.shouldSpeakVoice(TradingAlertType.INFORMATION, AlertPriority.LOW))
        assertTrue(defaults.copy(voiceEnabled = true).shouldSpeakVoice(TradingAlertType.INFORMATION, AlertPriority.LOW))
        assertTrue(defaults.soundEnabled)
        assertTrue(defaults.vibrationEnabled)

        val criticalOnly = defaults.copy(fullScreenAllAlerts = false, voiceAllAlerts = false)
        assertFalse(criticalOnly.shouldLaunchFullScreen(TradingAlertType.INFORMATION, AlertPriority.LOW))
        assertTrue(criticalOnly.shouldLaunchFullScreen(TradingAlertType.BUY, AlertPriority.CRITICAL))
    }
}
