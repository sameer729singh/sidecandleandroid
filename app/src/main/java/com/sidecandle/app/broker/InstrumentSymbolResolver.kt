package com.sidecandle.app.broker

import java.util.Locale

/**
 * Pure instrument symbol normalization & equivalence helper for Side Candle's
 * chart, market-data feed, and native broker engine.
 */
object InstrumentSymbolResolver {

    fun normalize(symbol: String): String =
        symbol.trim().uppercase(Locale.US).replace("/", "")

    fun toCanonicalChartSymbol(symbol: String): String {
        val raw = normalize(symbol)
        if (raw.isBlank()) return raw
        return when (raw) {
            "BTCUSD" -> "BTCUSDT"
            "ETHUSD" -> "ETHUSDT"
            "SOLUSD" -> "SOLUSDT"
            "XRPUSD" -> "XRPUSDT"
            "GOLD" -> "XAUUSD"
            "SILVER" -> "XAGUSD"
            else -> raw
        }
    }

    fun isSameInstrument(symbolA: String, symbolB: String): Boolean {
        if (symbolA.equals(symbolB, ignoreCase = true)) return true
        return toCanonicalChartSymbol(symbolA).equals(toCanonicalChartSymbol(symbolB), ignoreCase = true)
    }
}
