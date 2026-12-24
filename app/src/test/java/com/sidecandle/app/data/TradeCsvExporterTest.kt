package com.sidecandle.app.data

import com.sidecandle.app.db.TradeHistoryEntity
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeCsvExporterTest {

    @Test
    fun `toCsv outputs expected header and escapes commas and quotes`() {
        val trade = TradeHistoryEntity(
            id = 42L,
            symbol = "XAUUSD",
            direction = "BUY",
            entryPrice = 2648.5,
            exitPrice = 2655.0,
            lotSize = 0.01,
            stopLoss = 2640.0,
            takeProfit = 2660.0,
            strategyName = "Gold EMA, \"5m\" Strategy",
            terminal = "SIDE_CANDLE",
            accountMode = "DEMO",
            executedAtEpochMs = 1700000000000L,
            profitLossUsd = 6.5,
            status = "CLOSED"
        )

        val csv = TradeCsvExporter.toCsv(listOf(trade))
        assertTrue(csv.startsWith("id,symbol,direction,entry_price,exit_price,lot_size,stop_loss,take_profit,strategy,terminal,account_mode,executed_at_utc,profit_loss_usd,status"))
        assertTrue(csv.contains("\"Gold EMA, \"\"5m\"\" Strategy\""))
        assertTrue(csv.contains("42,XAUUSD,BUY,2648.5,2655.0,0.01,2640.0,2660.0"))
        assertTrue(csv.contains("SIDE_CANDLE,DEMO,2023-11-14T22:13:20Z,6.5,CLOSED"))
    }
}
