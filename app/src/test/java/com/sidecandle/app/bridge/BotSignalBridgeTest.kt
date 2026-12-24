package com.sidecandle.app.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BotSignalBridgeTest {

    @Test
    fun computeSignalId_isDeterministicAndNormalized() {
        val id1 = BotSignalIdGenerator.computeSignalId(
            strategyName = "HeikinAshiScalper",
            symbol = "xauusd",
            side = "buy",
            candleTimestampMs = 1_700_000_000_000L
        )
        val id2 = BotSignalIdGenerator.computeSignalId(
            strategyName = "  HEIKINASHISCALPER ",
            symbol = "XAUUSD",
            side = "BUY",
            candleTimestampMs = 1_700_000_000_000L
        )
        assertEquals(id1, id2)
        assertTrue(id1.startsWith("sig_"))
        assertEquals(28, id1.length)
    }

    @Test
    fun computeSignalId_differsAcrossSideSymbolAndCandle() {
        val base = BotSignalIdGenerator.computeSignalId("BotA", "XAUUSD", "BUY", 1_000L)
        val diffSide = BotSignalIdGenerator.computeSignalId("BotA", "XAUUSD", "SELL", 1_000L)
        val diffSymbol = BotSignalIdGenerator.computeSignalId("BotA", "EURUSD", "BUY", 1_000L)
        val diffCandle = BotSignalIdGenerator.computeSignalId("BotA", "XAUUSD", "BUY", 2_000L)
        assertNotEquals(base, diffSide)
        assertNotEquals(base, diffSymbol)
        assertNotEquals(base, diffCandle)
    }

    @Test
    fun botSignalRecord_defaultsContainZeroSecretsAndPendingStatus() {
        val rec = BotSignalRecord(
            signalId = "sig_test123",
            userId = "user_1",
            strategyName = "HeikinAshiScalper",
            symbol = "XAUUSD",
            side = "BUY"
        )
        assertEquals("PENDING", rec.status)
        assertEquals("SIDE_CANDLE_ANDROID", rec.source)
        assertEquals(0.01, rec.suggestedLotSize, 0.0001)
    }

    @Test
    fun localRunnerUrlValidation_allowsLocalLanAndHttpsOnly() {
        assertTrue(LocalRunnerClient.isAllowedRunnerUrl("http://127.0.0.1:8787"))
        assertTrue(LocalRunnerClient.isAllowedRunnerUrl("http://localhost:8787"))
        assertTrue(LocalRunnerClient.isAllowedRunnerUrl("http://192.168.1.42:8787"))
        assertTrue(LocalRunnerClient.isAllowedRunnerUrl("http://10.0.2.2:8787"))
        assertTrue(LocalRunnerClient.isAllowedRunnerUrl("http://172.16.5.10:8787"))
        assertTrue(LocalRunnerClient.isAllowedRunnerUrl("https://runner.example.com"))

        assertTrue(!LocalRunnerClient.isAllowedRunnerUrl("http://example.com:8787"))
        assertTrue(!LocalRunnerClient.isAllowedRunnerUrl("http://8.8.8.8:8787"))
        assertTrue(!LocalRunnerClient.isAllowedRunnerUrl("file:///etc/passwd"))
        assertTrue(!LocalRunnerClient.isAllowedRunnerUrl(""))
    }
}
