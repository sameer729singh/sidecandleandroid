package com.sidecandle.app.customstrategy

import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.db.PaperTradeEntity
import kotlin.math.abs

enum class TradeProtectionKind(val label: String) {
    BREAKEVEN("Breakeven"),
    TRAILING_STOP("Trailing Stop")
}

data class TradeProtectionUpdate(
    val newStopLoss: Double,
    val kind: TradeProtectionKind,
    val message: String
)

/**
 * Pure, deterministic trade-protection calculator for open bot paper trades.
 * Evaluates Move-to-Breakeven and one-way Trailing Stop ratcheting without ever widening risk.
 */
object BotTradeRiskEngine {

    fun evaluateProtection(
        trade: PaperTradeEntity,
        currentPrice: Double,
        trailingStopPoints: Double,
        breakevenTriggerPoints: Double,
        breakevenOffsetPoints: Double = 2.0
    ): TradeProtectionUpdate? {
        if (!currentPrice.isFinite() || currentPrice <= 0.0) return null
        if (trailingStopPoints <= 0.0 && breakevenTriggerPoints <= 0.0) return null

        val isBuy = trade.direction.equals("BUY", ignoreCase = true)
        val pt = SmartAlertEngine.inferPointSize(trade.symbol, currentPrice).coerceAtLeast(1e-6)
        val epsilon = pt * 0.5
        val favorablePts = if (isBuy) {
            (currentPrice - trade.entryPrice) / pt
        } else {
            (trade.entryPrice - currentPrice) / pt
        }
        if (favorablePts <= 0.0) return null

        var bestSl: Double? = trade.stopLossPrice
        var appliedKind: TradeProtectionKind? = null

        // 1. Move-to-Breakeven once profit reaches trigger threshold
        if (breakevenTriggerPoints > 0.0 && favorablePts >= breakevenTriggerPoints) {
            val safeOffset = breakevenOffsetPoints.coerceAtLeast(0.0)
            val beSl = if (isBuy) {
                trade.entryPrice + safeOffset * pt
            } else {
                trade.entryPrice - safeOffset * pt
            }
            val strictlyBetter = when {
                bestSl == null -> true
                isBuy -> beSl > bestSl + epsilon
                else -> beSl < bestSl - epsilon
            }
            val validSide = if (isBuy) beSl < currentPrice else beSl > currentPrice
            if (strictlyBetter && validSide) {
                bestSl = beSl
                appliedKind = TradeProtectionKind.BREAKEVEN
            }
        }

        // 2. Trailing Stop one-way ratchet behind live price
        if (trailingStopPoints > 0.0 && favorablePts > trailingStopPoints) {
            val trailSl = if (isBuy) {
                currentPrice - trailingStopPoints * pt
            } else {
                currentPrice + trailingStopPoints * pt
            }
            val strictlyBetter = when {
                bestSl == null -> true
                isBuy -> trailSl > bestSl + epsilon
                else -> trailSl < bestSl - epsilon
            }
            val validSide = if (isBuy) trailSl < currentPrice else trailSl > currentPrice
            if (strictlyBetter && validSide) {
                bestSl = trailSl
                appliedKind = TradeProtectionKind.TRAILING_STOP
            }
        }

        val finalSl = bestSl ?: return null
        val kind = appliedKind ?: return null
        if (trade.stopLossPrice != null && abs(finalSl - trade.stopLossPrice) <= epsilon) {
            return null
        }

        val formattedSl = SmartAlertEngine.formatPrice(finalSl)
        val formattedPrice = SmartAlertEngine.formatPrice(currentPrice)
        val msg = when (kind) {
            TradeProtectionKind.BREAKEVEN ->
                "Moved ${trade.direction} #${trade.id} SL to Breakeven @ $formattedSl (price $formattedPrice)"
            TradeProtectionKind.TRAILING_STOP ->
                "Trailing Stop tightened ${trade.direction} #${trade.id} SL -> $formattedSl (price $formattedPrice)"
        }
        return TradeProtectionUpdate(
            newStopLoss = finalSl,
            kind = kind,
            message = msg
        )
    }
}
