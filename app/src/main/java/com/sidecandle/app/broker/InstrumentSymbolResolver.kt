package com.sidecandle.app.broker

import java.util.Locale

/**
 * Pure instrument symbol normalization & equivalence helper for Side Candle's
 * chart, market-data feed, and native broker engine.
 */
object InstrumentSymbolResolver {

    private val BROKER_SUFFIX_REGEX = Regex(
        "^([A-Z]{6}|XAUUSD|XAGUSD|BTCUSD|ETHUSD|SOLUSD|XRPUSD|BTCUSDT|ETHUSDT|US30|USTEC|NAS100|SPX500|USOIL)[MCZ]$"
    )

    fun normalize(symbol: String): String =
        symbol.trim().uppercase(Locale.US).replace("/", "").replace("-", "")

    fun stripBrokerSuffix(symbol: String): String {
        val rawNorm = normalize(symbol)
        if (rawNorm.isBlank()) return rawNorm
        return if (BROKER_SUFFIX_REGEX.matches(rawNorm)) rawNorm.dropLast(1) else rawNorm
    }

    fun toCanonicalChartSymbol(symbol: String): String {
        val raw = stripBrokerSuffix(symbol)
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
