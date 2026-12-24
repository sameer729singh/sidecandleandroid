package com.sidecandle.app.broker

import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

data class PreTradeValidationContext(
    val config: AutoTradingConfig,
    val emergencyStopActive: Boolean,
    val monitoringTestModeActive: Boolean,
    val symbol: String,
    val direction: String,
    val detectedChartPrice: Double,
    val brokerQuote: BrokerInstrumentQuote?,
    val accountSnapshot: BrokerAccountSnapshot?,
    val openPositionsCount: Int,
    val todayTradesCount: Int,
    val todayRealizedLossUsd: Double,
    val lastSignalEpochMsForKey: Long?,
    val duplicateIdempotencyExists: Boolean,
    val requireLiveQuote: Boolean = true,
    val isManualApprovalOverride: Boolean = false,
    val isMarketFeedHealthy: Boolean = true,
    val isInstrumentAvailable: Boolean = true,
    val nowEpochMs: Long = System.currentTimeMillis()
)

sealed interface PreTradeCheckResult {
    data class Approved(
        val computedLotSize: Double,
        val effectiveEntryPrice: Double,
        val computedStopLoss: Double?,
        val computedTakeProfit: Double?,
        val summary: String
    ) : PreTradeCheckResult

    data class Blocked(
        val code: String,
        val reason: String
    ) : PreTradeCheckResult
}

/**
 * Pure-JVM deterministic risk-sizing and pre-trade safety guard for Side Candle's native BrokerEngine.
 */
object AutoTradingRiskGuard {

    fun estimatePointSize(symbol: String, referencePrice: Double): Double =
        MarginCalculator.pointSize(symbol, referencePrice)

    fun estimateContractMultiplier(symbol: String): Double =
        MarginCalculator.contractSize(symbol)

    fun estimateFloatingPnlUsd(
        symbol: String,
        direction: String,
        entryPrice: Double,
        currentPrice: Double,
        lotSize: Double
    ): Double = ProfitLossCalculator.calculatePnlUsd(
        symbol = symbol,
        direction = direction,
        entryPrice = entryPrice,
        currentPrice = currentPrice,
        lotSize = lotSize
    )

    fun computeLotSize(
        config: AutoTradingConfig,
        symbol: String,
        entryPrice: Double,
        stopLossPrice: Double?,
        accountEquity: Double?,
        minVolume: Double = 0.01,
        maxVolume: Double = 50.0,
        volumeStep: Double = 0.01
    ): Double {
        val rawLot = when (config.positionSizingMode) {
            PositionSizingMode.FIXED_LOT -> config.fixedLotSize
            PositionSizingMode.RISK_PERCENT -> {
                val equity = accountEquity?.takeIf { it > 0.0 }
                    ?: return snapLot(config.fixedLotSize, minVolume, maxVolume, volumeStep)
                val pointSize = MarginCalculator.pointSize(symbol, entryPrice)
                val slDistance = when {
                    stopLossPrice != null && stopLossPrice > 0.0 -> abs(entryPrice - stopLossPrice)
                    config.defaultStopLossPoints > 0.0 -> config.defaultStopLossPoints * pointSize
                    else -> 0.0
                }
                if (slDistance <= 0.0) {
                    config.fixedLotSize
                } else {
                    val riskDollars = equity * (config.riskPercentPerTrade.coerceIn(0.1, 10.0) / 100.0)
                    val sym = InstrumentSymbolResolver.normalize(symbol)
                    val lossPerOneLot = if (sym.contains("JPY") && entryPrice > 0.0) {
                        (slDistance / entryPrice) * MarginCalculator.contractSize(sym)
                    } else {
                        slDistance * MarginCalculator.contractSize(sym)
                    }
                    if (lossPerOneLot <= 0.0) config.fixedLotSize else riskDollars / lossPerOneLot
                }
            }
        }
        return snapLot(rawLot, minVolume, maxVolume, volumeStep)
    }

    private fun snapLot(raw: Double, minVolume: Double, maxVolume: Double, volumeStep: Double): Double {
        val safeStep = if (volumeStep > 0.0) volumeStep else 0.01
        val clamped = raw.coerceIn(minVolume.coerceAtLeast(0.01), maxVolume.coerceAtLeast(minVolume))
        val steps = floor((clamped + 1e-9) / safeStep)
        return (steps * safeStep).coerceAtLeast(minVolume).let {
            String.format(Locale.US, "%.2f", it).toDouble()
        }
    }

    fun isWithinUtcSession(
        startHourUtc: Int,
        endHourUtc: Int,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        val start = startHourUtc.coerceIn(0, 23)
        val end = endHourUtc.coerceIn(0, 23)
        if (start == 0 && end == 23) return true
        val currentHour = Instant.ofEpochMilli(nowEpochMs).atZone(ZoneOffset.UTC).hour
        return if (start <= end) {
            currentHour in start..end
        } else {
            currentHour >= start || currentHour <= end
        }
    }

    fun computeDefaultSlTp(
        symbol: String,
        direction: String,
        entryPrice: Double,
        existingSl: Double?,
        existingTp: Double?,
        defaultSlPoints: Double,
        defaultTpPoints: Double,
        pointSizeOverride: Double? = null
    ): Pair<Double?, Double?> {
        val pt = pointSizeOverride?.takeIf { it > 0.0 } ?: MarginCalculator.pointSize(symbol, entryPrice)
        val isBuy = direction.equals("BUY", ignoreCase = true)
        val validExistingSl = existingSl?.takeIf { slVal ->
            slVal > 0.0 && if (isBuy) slVal < entryPrice else slVal > entryPrice
        }
        val validExistingTp = existingTp?.takeIf { tpVal ->
            tpVal > 0.0 && if (isBuy) tpVal > entryPrice else tpVal < entryPrice
        }
        val sl = validExistingSl ?: if (defaultSlPoints > 0.0) {
            val offset = defaultSlPoints * pt
            if (isBuy) entryPrice - offset else entryPrice + offset
        } else null
        val tp = validExistingTp ?: if (defaultTpPoints > 0.0) {
            val offset = defaultTpPoints * pt
            if (isBuy) entryPrice + offset else entryPrice - offset
        } else null
        return sl to tp
    }

    fun validate(
        ctx: PreTradeValidationContext,
        requestedSl: Double?,
        requestedTp: Double?
    ): PreTradeCheckResult {
        val cfg = ctx.config

        if (ctx.emergencyStopActive) {
            return PreTradeCheckResult.Blocked(
                code = "EMERGENCY_STOP",
                reason = "Blocked: Emergency Stop is active. Reset Emergency Stop before placing new orders."
            )
        }
        if (ctx.monitoringTestModeActive) {
            return PreTradeCheckResult.Blocked(
                code = "DIAGNOSTIC_LOCK",
                reason = "Blocked: Diagnostic lock is active."
            )
        }
        if (!ctx.isManualApprovalOverride && !ctx.isMarketFeedHealthy && ctx.detectedChartPrice <= 0.0) {
            return PreTradeCheckResult.Blocked(
                code = "MARKET_FEED_UNHEALTHY",
                reason = "Blocked: Live market data feed is disconnected or stale. Auto-trading pauses until live candles recover."
            )
        }
        if (!ctx.isInstrumentAvailable) {
            return PreTradeCheckResult.Blocked(
                code = "INSTRUMENT_UNAVAILABLE",
                reason = "Blocked: Instrument ${ctx.symbol} is analysis-only."
            )
        }
        if (!ctx.isManualApprovalOverride && !cfg.autoTradingEnabled) {
            return PreTradeCheckResult.Blocked(
                code = "AUTO_TRADING_DISABLED",
                reason = "Blocked: Auto Trading is turned OFF."
            )
        }
        if (!ctx.isManualApprovalOverride && cfg.executionMode == AutoTradingExecutionMode.ALERT_ONLY) {
            return PreTradeCheckResult.Blocked(
                code = "ALERT_ONLY_MODE",
                reason = "Execution Mode is Alert Only; no trade submitted."
            )
        }

        val dir = ctx.direction.uppercase(Locale.US)
        if (dir != "BUY" && dir != "SELL") {
            return PreTradeCheckResult.Blocked(
                code = "INVALID_DIRECTION",
                reason = "Blocked: Direction '$dir' must be BUY or SELL."
            )
        }
        if (ctx.duplicateIdempotencyExists) {
            return PreTradeCheckResult.Blocked(
                code = "DUPLICATE_ORDER",
                reason = "Blocked: Duplicate order prevented by idempotency check."
            )
        }
        if (!ctx.isManualApprovalOverride && ctx.lastSignalEpochMsForKey != null) {
            val cooldownMs = cfg.duplicateSignalCooldownSeconds.coerceAtLeast(0) * 1000L
            val elapsed = ctx.nowEpochMs - ctx.lastSignalEpochMsForKey
            if (elapsed in 0 until cooldownMs) {
                val remaining = ((cooldownMs - elapsed) / 1000L).coerceAtLeast(1L)
                return PreTradeCheckResult.Blocked(
                    code = "SIGNAL_COOLDOWN",
                    reason = "Blocked: Duplicate signal cooldown active (${remaining}s remaining)."
                )
            }
        }
        if (!ctx.isManualApprovalOverride &&
            !isWithinUtcSession(cfg.sessionStartHourUtc, cfg.sessionEndHourUtc, ctx.nowEpochMs)
        ) {
            return PreTradeCheckResult.Blocked(
                code = "OUTSIDE_SESSION",
                reason = "Blocked: Outside configured trading session (${cfg.sessionStartHourUtc}:00–${cfg.sessionEndHourUtc}:00 UTC)."
            )
        }
        if (ctx.openPositionsCount >= cfg.maxOpenPositions) {
            return PreTradeCheckResult.Blocked(
                code = "MAX_OPEN_POSITIONS",
                reason = "Blocked: Max open positions reached (${ctx.openPositionsCount}/${cfg.maxOpenPositions})."
            )
        }
        if (ctx.todayTradesCount >= cfg.maxDailyTrades) {
            return PreTradeCheckResult.Blocked(
                code = "MAX_DAILY_TRADES",
                reason = "Blocked: Max daily trades reached (${ctx.todayTradesCount}/${cfg.maxDailyTrades})."
            )
        }
        if (cfg.maxDailyLossUsd > 0.0 && ctx.todayRealizedLossUsd >= cfg.maxDailyLossUsd) {
            return PreTradeCheckResult.Blocked(
                code = "MAX_DAILY_LOSS",
                reason = "Blocked: Daily loss cap reached ($${String.format(Locale.US, "%.2f", ctx.todayRealizedLossUsd)} / $${String.format(Locale.US, "%.2f", cfg.maxDailyLossUsd)})."
            )
        }

        val quote = ctx.brokerQuote
        if (ctx.requireLiveQuote && (quote == null || quote.bid <= 0.0 || quote.ask <= 0.0)) {
            return PreTradeCheckResult.Blocked(
                code = "PRICE_UNAVAILABLE",
                reason = "Blocked: Live chart price unavailable for ${ctx.symbol}."
            )
        }
        if (quote != null && cfg.maxSpreadPoints > 0.0 && quote.spreadPoints > cfg.maxSpreadPoints) {
            return PreTradeCheckResult.Blocked(
                code = "SPREAD_TOO_HIGH",
                reason = "Blocked: Spread (${String.format(Locale.US, "%.1f", quote.spreadPoints)} pts) exceeds max allowed (${String.format(Locale.US, "%.1f", cfg.maxSpreadPoints)} pts)."
            )
        }

        val effectiveEntry = when {
            quote != null && dir == "BUY" && quote.ask > 0.0 -> quote.ask
            quote != null && dir == "SELL" && quote.bid > 0.0 -> quote.bid
            ctx.detectedChartPrice > 0.0 -> ctx.detectedChartPrice
            else -> return PreTradeCheckResult.Blocked(
                code = "INVALID_PRICE",
                reason = "Blocked: No valid market entry price available."
            )
        }

        val (sl, tp) = computeDefaultSlTp(
            symbol = ctx.symbol,
            direction = dir,
            entryPrice = effectiveEntry,
            existingSl = requestedSl,
            existingTp = requestedTp,
            defaultSlPoints = cfg.defaultStopLossPoints,
            defaultTpPoints = cfg.defaultTakeProfitPoints,
            pointSizeOverride = quote?.pointSize
        )

        val lotSize = computeLotSize(
            config = cfg,
            symbol = ctx.symbol,
            entryPrice = effectiveEntry,
            stopLossPrice = sl,
            accountEquity = ctx.accountSnapshot?.equity,
            minVolume = quote?.minVolume ?: 0.01,
            maxVolume = quote?.maxVolume ?: 50.0,
            volumeStep = quote?.volumeStep ?: 0.01
        )

        val account = ctx.accountSnapshot
        if (account != null) {
            val reqMargin = MarginCalculator.requiredMarginUsd(ctx.symbol, effectiveEntry, lotSize, account.leverage)
            if (account.freeMargin < reqMargin) {
                return PreTradeCheckResult.Blocked(
                    code = "INSUFFICIENT_MARGIN",
                    reason = "Blocked: Free margin ($${String.format(Locale.US, "%,.2f", account.freeMargin)}) is below required margin ($${String.format(Locale.US, "%,.2f", reqMargin)})."
                )
            }
        }

        return PreTradeCheckResult.Approved(
            computedLotSize = lotSize,
            effectiveEntryPrice = effectiveEntry,
            computedStopLoss = sl,
            computedTakeProfit = tp,
            summary = "Validated $dir ${ctx.symbol} $lotSize lot @ $effectiveEntry (Paper Broker)"
        )
    }
}
