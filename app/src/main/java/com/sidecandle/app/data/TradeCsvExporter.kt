package com.sidecandle.app.data

import com.sidecandle.app.db.TradeHistoryEntity
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object TradeCsvExporter {

    private val header = listOf(
        "id",
        "symbol",
        "direction",
        "entry_price",
        "exit_price",
        "lot_size",
        "stop_loss",
        "take_profit",
        "strategy",
        "terminal",
        "account_mode",
        "executed_at_utc",
        "profit_loss_usd",
        "status"
    ).joinToString(",")

    fun toCsv(trades: List<TradeHistoryEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(header)
        trades.forEach { trade ->
            val utcTime = DateTimeFormatter.ISO_INSTANT.format(
                Instant.ofEpochMilli(trade.executedAtEpochMs).atOffset(ZoneOffset.UTC)
            )
            val cols = listOf(
                trade.id.toString(),
                trade.symbol,
                trade.direction,
                trade.entryPrice.toString(),
                trade.exitPrice?.toString().orEmpty(),
                trade.lotSize.toString(),
                trade.stopLoss?.toString().orEmpty(),
                trade.takeProfit?.toString().orEmpty(),
                trade.strategyName,
                trade.terminal,
                trade.accountMode,
                utcTime,
                trade.profitLossUsd?.toString().orEmpty(),
                trade.status
            )
            sb.appendLine(cols.joinToString(",") { escapeCsvField(it) })
        }
        return sb.toString()
    }

    private fun escapeCsvField(raw: String): String {
        return if (raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')) {
            "\"${raw.replace("\"", "\"\"")}\""
        } else {
            raw
        }
    }
}
