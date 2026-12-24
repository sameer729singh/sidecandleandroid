package com.sidecandle.app.broker

import com.sidecandle.app.db.BrokerPositionEntity
import java.util.Locale
import kotlin.math.round

/**
 * MarginCalculator — computes contract multipliers, required margin, used/free/available margin,
 * and margin level percentage for Side Candle's native broker engine.
 */
object MarginCalculator {

    fun contractSize(symbol: String): Double {
        val sym = InstrumentSymbolResolver.normalize(symbol)
        return when {
            sym.contains("XAU") || sym.contains("GOLD") -> 100.0
            sym.contains("XAG") || sym.contains("SILVER") -> 5_000.0
            sym.contains("BTC") || sym.contains("ETH") || sym.contains("SOL") || sym.contains("XRP") -> 1.0
            sym.contains("US30") || sym.contains("NAS") || sym.contains("SPX") || sym.contains("US500") || sym.contains("USTEC") -> 1.0
            sym.contains("OIL") || sym.contains("WTI") -> 1_000.0
            else -> 100_000.0
        }
    }

    fun pointSize(symbol: String, referencePrice: Double = 0.0): Double {
        val sym = InstrumentSymbolResolver.normalize(symbol)
        return when {
            sym.contains("XAU") || sym.contains("GOLD") -> 0.01
            sym.contains("JPY") -> 0.001
            sym.contains("BTC") || sym.contains("ETH") || sym.contains("US30") || sym.contains("NAS") || sym.contains("SPX") -> 0.1
            referencePrice >= 100.0 -> 0.01
            else -> 0.00001
        }
    }

    fun defaultSimulatedSpreadPrice(symbol: String, referencePrice: Double): Double {
        val sym = InstrumentSymbolResolver.normalize(symbol)
        return when {
            sym.contains("BTC") -> (referencePrice * 0.00025).coerceIn(5.0, 25.0)
            sym.contains("ETH") -> (referencePrice * 0.0003).coerceIn(0.4, 3.0)
            sym.contains("XAU") || sym.contains("GOLD") -> 0.24
            sym.contains("XAG") || sym.contains("SILVER") -> 0.03
            sym.contains("JPY") -> 0.015
            sym.contains("US30") || sym.contains("NAS") || sym.contains("SPX") -> 1.5
            else -> 0.00012
        }
    }

    fun requiredMarginUsd(symbol: String, price: Double, lotSize: Double, leverage: Int): Double {
        if (price <= 0.0 || lotSize <= 0.0) return 0.0
        val safeLeverage = leverage.coerceAtLeast(1)
        val sym = InstrumentSymbolResolver.normalize(symbol)
        val contract = contractSize(sym)
        val notionalUsd = if (sym.startsWith("USD") && sym.length == 6 && !sym.startsWith("US3")) {
            contract * lotSize
        } else {
            price * contract * lotSize
        }
        return round2((notionalUsd / safeLeverage.toDouble()).coerceAtLeast(0.01))
    }

    fun totalUsedMarginUsd(openPositions: List<BrokerPositionEntity>, leverage: Int): Double {
        if (openPositions.isEmpty()) return 0.0
        val bySymbol = openPositions.groupBy { InstrumentSymbolResolver.normalize(it.symbol) }
        var total = 0.0
        for ((sym, positions) in bySymbol) {
            val buys = positions.filter { it.direction.equals("BUY", ignoreCase = true) && it.lotSize > 0.0 }
            val sells = positions.filter { it.direction.equals("SELL", ignoreCase = true) && it.lotSize > 0.0 }
            val buyLots = buys.sumOf { it.lotSize }
            val sellLots = sells.sumOf { it.lotSize }
            val unhedgedLots = kotlin.math.abs(buyLots - sellLots)
            if (unhedgedLots <= 1e-6) continue
            val dominant = if (buyLots >= sellLots) buys else sells
            val dominantLots = dominant.sumOf { it.lotSize }.coerceAtLeast(1e-9)
            val avgPrice = dominant.sumOf { it.entryPrice * it.lotSize } / dominantLots
            total += requiredMarginUsd(sym, avgPrice, unhedgedLots, leverage)
        }
        return round2(total)
    }

    fun freeMarginUsd(equity: Double, usedMargin: Double): Double =
        round2((equity - usedMargin).coerceAtLeast(0.0))

    fun availableMarginUsd(equity: Double, usedMargin: Double): Double =
        round2((equity - usedMargin).coerceAtLeast(0.0))

    fun marginLevelPercent(equity: Double, usedMargin: Double): Double? {
        if (usedMargin <= 0.0) return null
        return round2((equity / usedMargin) * 100.0)
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}
