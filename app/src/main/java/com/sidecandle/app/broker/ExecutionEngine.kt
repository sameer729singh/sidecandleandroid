package com.sidecandle.app.broker

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.marketdata.LiveQuoteTick

data class SlTpHit(
    val reason: String, // "STOP_LOSS" or "TAKE_PROFIT"
    val exitPrice: Double
)

data class MarketFillQuote(
    val bid: Double,
    val ask: Double,
    val lastPrice: Double,
    val spreadPoints: Double,
    val pointSize: Double,
    val fillPrice: Double,
    val markPrice: Double,
    val spreadCostUsd: Double
)

/**
 * ExecutionEngine — converts ticks from the existing chart/market-data feed into
 * realistic Bid/Ask quotes, executes simulated Market fills with spread simulation,
 * and checks Stop Loss / Take Profit trigger conditions.
 *
 * Kept strictly separated from chart rendering and market data so authorized
 * real-money execution can be integrated cleanly later.
 */
object ExecutionEngine {

    fun toBrokerQuote(symbol: String, tick: LiveQuoteTick): BrokerInstrumentQuote? {
        val basePrice = tick.lastPrice.takeIf { it > 0.0 }
            ?: if (tick.bid > 0.0 && tick.ask > 0.0) (tick.bid + tick.ask) / 2.0 else 0.0
        if (basePrice <= 0.0) return null
        val norm = InstrumentSymbolResolver.normalize(symbol)
        val point = MarginCalculator.pointSize(norm, basePrice)
        val halfSpread = MarginCalculator.defaultSimulatedSpreadPrice(norm, basePrice) / 2.0
        val bid = if (tick.bid > 0.0 && tick.ask > tick.bid) tick.bid else (basePrice - halfSpread).coerceAtLeast(point)
        val ask = if (tick.ask > 0.0 && tick.ask > tick.bid) tick.ask else (basePrice + halfSpread)
        val spreadPts = ((ask - bid) / point).coerceAtLeast(0.0)
        return BrokerInstrumentQuote(
            symbol = norm,
            bid = bid,
            ask = ask,
            lastPrice = basePrice,
            spreadPoints = spreadPts,
            pointSize = point,
            minVolume = 0.01,
            maxVolume = 100.0,
            volumeStep = 0.01,
            timestampEpochMs = tick.timestampEpochMs,
            verifiedFromLiveFeed = true
        )
    }

    fun simulateFill(direction: String, symbol: String, lotSize: Double, quote: BrokerInstrumentQuote): MarketFillQuote {
        val isBuy = direction.equals("BUY", ignoreCase = true)
        val fillPrice = if (isBuy) quote.ask else quote.bid
        val markPrice = if (isBuy) quote.bid else quote.ask
        val spreadCost = ProfitLossCalculator.calculateSpreadCostUsd(symbol, quote.bid, quote.ask, lotSize)
        return MarketFillQuote(
            bid = quote.bid,
            ask = quote.ask,
            lastPrice = quote.lastPrice,
            spreadPoints = quote.spreadPoints,
            pointSize = quote.pointSize,
            fillPrice = fillPrice,
            markPrice = markPrice,
            spreadCostUsd = spreadCost
        )
    }

    fun resolveExitPrice(position: BrokerPositionEntity, quote: BrokerInstrumentQuote?): Double {
        if (quote != null && quote.bid > 0.0 && quote.ask > 0.0) {
            return if (position.direction.equals("BUY", ignoreCase = true)) quote.bid else quote.ask
        }
        if (position.currentPrice > 0.0) return position.currentPrice
        return position.entryPrice
    }

    fun checkSlTpTrigger(position: BrokerPositionEntity, bid: Double, ask: Double): SlTpHit? {
        if (position.executionStatus == "CLOSED" || bid <= 0.0 || ask <= 0.0) return null
        val isBuy = position.direction.equals("BUY", ignoreCase = true)
        return if (isBuy) {
            // BUY closes on Bid
            val sl = position.stopLoss?.takeIf { it > 0.0 }
            val tp = position.takeProfit?.takeIf { it > 0.0 }
            when {
                sl != null && bid <= sl -> SlTpHit(reason = "STOP_LOSS", exitPrice = sl)
                tp != null && bid >= tp -> SlTpHit(reason = "TAKE_PROFIT", exitPrice = tp)
                else -> null
            }
        } else {
            // SELL closes on Ask
            val sl = position.stopLoss?.takeIf { it > 0.0 }
            val tp = position.takeProfit?.takeIf { it > 0.0 }
            when {
                sl != null && ask >= sl -> SlTpHit(reason = "STOP_LOSS", exitPrice = sl)
                tp != null && ask <= tp -> SlTpHit(reason = "TAKE_PROFIT", exitPrice = tp)
                else -> null
            }
        }
    }
}
