package com.sidecandle.app.broker

import kotlin.math.round

/**
 * ProfitLossCalculator — computes Buy/Sell floating & realized P/L, spread costs,
 * and estimated Stop Loss / Take Profit dollar outcomes.
 */
object ProfitLossCalculator {

    fun calculatePnlUsd(
        symbol: String,
        direction: String,
        entryPrice: Double,
        currentPrice: Double,
        lotSize: Double,
        commissionUsd: Double = 0.0
    ): Double {
        if (entryPrice <= 0.0 || currentPrice <= 0.0 || lotSize <= 0.0) return 0.0
        val isSell = direction.equals("SELL", ignoreCase = true)
        val priceDelta = if (isSell) (entryPrice - currentPrice) else (currentPrice - entryPrice)
        val sym = InstrumentSymbolResolver.normalize(symbol)
        val contract = MarginCalculator.contractSize(sym)

        val gross = when {
            sym.contains("JPY") -> (priceDelta / currentPrice) * contract * lotSize
            sym.startsWith("USD") && sym.length == 6 && !sym.startsWith("US3") ->
                (priceDelta / currentPrice) * contract * lotSize
            else -> priceDelta * contract * lotSize
        }
        return round2(gross - commissionUsd.coerceAtLeast(0.0))
    }

    fun calculateSpreadCostUsd(
        symbol: String,
        bid: Double,
        ask: Double,
        lotSize: Double
    ): Double {
        if (bid <= 0.0 || ask <= bid || lotSize <= 0.0) return 0.0
        val spreadDelta = ask - bid
        val mid = (bid + ask) / 2.0
        val sym = InstrumentSymbolResolver.normalize(symbol)
        val contract = MarginCalculator.contractSize(sym)
        val cost = if (sym.contains("JPY") || (sym.startsWith("USD") && sym.length == 6 && !sym.startsWith("US3"))) {
            (spreadDelta / mid) * contract * lotSize
        } else {
            spreadDelta * contract * lotSize
        }
        return round2(cost.coerceAtLeast(0.0))
    }

    fun estimateTrade(
        symbol: String,
        direction: String,
        lotSize: Double,
        entryPrice: Double,
        bid: Double?,
        ask: Double?,
        stopLoss: Double?,
        takeProfit: Double?,
        leverage: Int
    ): TradeEstimate {
        val norm = InstrumentSymbolResolver.normalize(symbol)
        val estMargin = if (entryPrice > 0.0) {
            MarginCalculator.requiredMarginUsd(norm, entryPrice, lotSize, leverage)
        } else {
            0.0
        }
        val spreadCost = if (bid != null && ask != null && ask > bid) {
            calculateSpreadCostUsd(norm, bid, ask, lotSize)
        } else {
            0.0
        }
        val slPnl = stopLoss?.takeIf { it > 0.0 && entryPrice > 0.0 }?.let { sl ->
            calculatePnlUsd(norm, direction, entryPrice, sl, lotSize)
        }
        val tpPnl = takeProfit?.takeIf { it > 0.0 && entryPrice > 0.0 }?.let { tp ->
            calculatePnlUsd(norm, direction, entryPrice, tp, lotSize)
        }
        return TradeEstimate(
            symbol = norm,
            direction = direction.uppercase(),
            lotSize = lotSize,
            entryPrice = entryPrice,
            estimatedMarginUsd = estMargin,
            estimatedSpreadCostUsd = spreadCost,
            estimatedSlPnlUsd = slPnl,
            estimatedTpPnlUsd = tpPnl,
            contractSize = MarginCalculator.contractSize(norm),
            leverage = leverage
        )
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}
