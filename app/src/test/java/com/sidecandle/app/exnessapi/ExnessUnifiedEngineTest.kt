package com.sidecandle.app.exnessapi

import com.sidecandle.app.customstrategy.StrategyExecutionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExnessUnifiedEngineTest {

    @Test
    fun accountModeResolvesDemoLiveAndDisconnected() {
        val disconnected = ExnessAccountMode.resolve(
            connected = false,
            info = null
        )
        assertEquals(ExnessAccountMode.DISCONNECTED, disconnected)
        assertFalse(disconnected.isConnected)
        assertEquals("DISCONNECTED", disconnected.badgeLabel)

        val demo = ExnessAccountMode.resolve(
            connected = true,
            info = ExnessAccountInfo(
                accountId = "101",
                accountName = "Exness Trial",
                tradeMode = "demo"
            )
        )
        assertEquals(ExnessAccountMode.DEMO, demo)
        assertTrue(demo.isConnected)
        assertEquals("EXNESS DEMO", demo.badgeLabel)

        val live = ExnessAccountMode.resolve(
            connected = true,
            info = ExnessAccountInfo(
                accountId = "202",
                accountName = "Exness Standard",
                tradeMode = "real"
            )
        )
        assertEquals(ExnessAccountMode.LIVE, live)
        assertTrue(live.isConnected)
        assertEquals("EXNESS LIVE", live.badgeLabel)
    }

    @Test
    fun symbolMapperNormalizesCryptoAndPreservesAvailableSuffix() {
        val mapped = ExnessSymbolMapper.toExnessInstrument(
            rawSymbol = "BTCUSDT",
            availableInstruments = listOf("XAUUSDm", "BTCUSDm", "ETHUSDm")
        )
        assertEquals("BTCUSDm", mapped)

        val gold = ExnessSymbolMapper.toExnessInstrument(
            rawSymbol = "XAUUSD",
            availableInstruments = listOf("XAUUSDm", "EURUSDm")
        )
        assertEquals("XAUUSDm", gold)

        val fallback = ExnessSymbolMapper.toExnessInstrument(
            rawSymbol = "BTCUSDT",
            availableInstruments = emptyList()
        )
        assertEquals("BTCUSD", fallback)
    }

    @Test
    fun marginCalculatorRequiresPositiveRealLeverageAndPrice() {
        assertNull(
            ExnessMarginCalculator.estimateMarginUsd(
                symbol = "XAUUSD",
                lotSize = 0.10,
                price = 2650.0,
                leverageRaw = ""
            )
        )
        assertNull(
            ExnessMarginCalculator.estimateMarginUsd(
                symbol = "XAUUSD",
                lotSize = 0.10,
                price = 0.0,
                leverageRaw = "1:500"
            )
        )
        val margin = ExnessMarginCalculator.estimateMarginUsd(
            symbol = "XAUUSD",
            lotSize = 0.10,
            price = 2500.0,
            leverageRaw = "1:500"
        )
        assertEquals(50.0, margin!!, 0.01)

        val numericMargin = ExnessMarginCalculator.estimateMarginUsd(
            symbol = "XAUUSD",
            lotSize = 0.10,
            price = 2500.0,
            leverageRaw = "500"
        )
        assertEquals(50.0, numericMargin!!, 0.01)
    }

    @Test
    fun legacyPaperTradingExecutionModeSafelyMapsToAlertOnly() {
        assertEquals(StrategyExecutionMode.ALERT_ONLY, StrategyExecutionMode.fromRaw("PAPER_TRADING"))
        assertEquals(StrategyExecutionMode.LIVE_TRADING, StrategyExecutionMode.fromRaw("LIVE_TRADING"))
        assertEquals(StrategyExecutionMode.ALERT_ONLY, StrategyExecutionMode.fromRaw("ALERT_ONLY"))
    }
}
