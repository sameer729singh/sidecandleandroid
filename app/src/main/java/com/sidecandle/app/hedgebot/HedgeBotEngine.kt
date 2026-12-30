package com.sidecandle.app.hedgebot

import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.broker.LivePositionMarkTracker
import com.sidecandle.app.broker.MarginCalculator
import com.sidecandle.app.db.BrokerPositionEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

object HedgeBotEngine {

    fun buildSafeDefaults(symbol: String = "XAUUSD"): HedgeBotConfig = HedgeBotConfig(
        isEnabled = false,
        symbol = symbol.ifBlank { "XAUUSD" }.uppercase(Locale.US),
        timeframe = "5m",
        hedgeMode = HedgeBotMode.ZONE_RECOVERY,
        hedgeTriggerDistance = 250.0,
        triggerUnit = HedgeTriggerUnit.POINTS,
        anchorMode = HedgeAnchorMode.LATEST_LEG,
        maxHedgeLegs = HedgeBotDefaults.DEFAULT_MAX_HEDGE_LEGS,
        basketTpUsd = HedgeBotDefaults.DEFAULT_BASKET_TP_USD,
        basketMaxLossUsd = 100.0,
        lotRatioPreset = HedgeLotRatioPreset.RATIO_2_0X,
        customLotRatio = HedgeBotDefaults.DEFAULT_LOT_MULTIPLIER,
        lotBasis = HedgeLotBasis.PREVIOUS_LEG,
        maxTotalBasketLots = HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS,
        maxOpenPositions = HedgeBotDefaults.DEFAULT_MAX_OPEN_POSITIONS,
        maxAllowedSpreadPts = 50.0,
        autoDetectManualOrder = true,
        manualOrderFilter = ManualOrderFilter.ANY_ON_PAIR,
        closeByOffsetting = true,
        includeSwapsAndCommissions = true,
        autoPauseAfterClose = HedgeAutoPauseOption.OFF,
        magicNumber = HedgeBotDefaults.DEFAULT_MAGIC_NUMBER
    )

    /**
     * Resolves a multiplier to convert broker account-currency values into USD.
     * - USD / USDT / USDC / blank -> 1.0
     * - USC (Exness Cent account) -> 0.01
     * - Direct quote currencies (EUR, GBP, AUD, NZD) -> mid price of {CUR}USD
     * - Inverse quote currencies (JPY, CHF, CAD, SGD, etc.) -> 1.0 / mid price of USD{CUR}
     * Falls back to 1.0 only if no live FX rate is available so monitoring never crashes.
     */
    fun resolveAccountCurrencyToUsdRate(
        accountCurrency: String,
        fxMidPriceLookup: (String) -> Double? = { null }
    ): Double {
        val cur = accountCurrency.trim().uppercase(Locale.US)
        if (cur.isBlank() || cur == "USD" || cur == "USDT" || cur == "USDC") return 1.0
        if (cur == "USC" || cur == "USDCENT" || cur == "USDX") return 0.01
        if (cur == "EUC" || cur == "EURC") {
            val eurUsd = fxMidPriceLookup("EURUSD")?.takeIf { it.isFinite() && it > 0.0 } ?: return 0.01
            return eurUsd * 0.01
        }
        if (cur == "GBC" || cur == "GBPC") {
            val gbpUsd = fxMidPriceLookup("GBPUSD")?.takeIf { it.isFinite() && it > 0.0 } ?: return 0.01
            return gbpUsd * 0.01
        }
        val directRate = fxMidPriceLookup("${cur}USD")?.takeIf { it.isFinite() && it > 0.0 }
        if (directRate != null) return directRate
        val inversePair = fxMidPriceLookup("USD${cur}")?.takeIf { it.isFinite() && it > 0.0 }
        if (inversePair != null) return 1.0 / inversePair
        return 1.0
    }

    fun convertAmountToUsd(amountInAccountCurrency: Double, currencyToUsdRate: Double): Double {
        if (!amountInAccountCurrency.isFinite()) return 0.0
        val rate = currencyToUsdRate.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        return round2(amountInAccountCurrency * rate)
    }

    /**
     * Returns true when [position] belongs to this HedgeBot's hedging cycle on [config.symbol]
     * (either Manual Leg 1 with magicNumber == 0 or a bot leg with matching magicNumber).
     */
    fun isCycleLegForBot(position: BrokerPositionEntity, config: HedgeBotConfig): Boolean {
        if (position.basketId.isNullOrBlank()) return false
        if (!InstrumentSymbolResolver.isSameInstrument(position.symbol, config.symbol)) return false
        val isManualLeg = position.magicNumber == 0 || position.origin.equals("MANUAL", ignoreCase = true)
        val isMatchingBotLeg = position.magicNumber == config.magicNumber
        return isManualLeg || isMatchingBotLeg
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    fun triggerDistanceToPrice(symbol: String, distance: Double, unit: HedgeTriggerUnit): Double {
        if (!distance.isFinite() || distance <= 0.0) return 0.0
        val point = MarginCalculator.pointSize(symbol)
        return when (unit) {
            HedgeTriggerUnit.POINTS -> distance * point
            HedgeTriggerUnit.PIPS -> {
                val sym = InstrumentSymbolResolver.normalize(symbol)
                val pipMultiplier = if (sym.contains("XAU") || sym.contains("GOLD") || sym.contains("JPY") || point <= 0.0001) 10.0 else 1.0
                distance * point * pipMultiplier
            }
            HedgeTriggerUnit.PRICE -> distance
        }
    }

    fun snapLotToStep(
        rawLot: Double,
        step: Double = HedgeBotDefaults.LOT_STEP,
        minLot: Double = HedgeBotDefaults.MIN_LOT,
        maxLot: Double = HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING
    ): Double {
        val safeStep = step.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.LOT_STEP
        val safeMin = minLot.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.MIN_LOT
        val safeMax = maxLot.takeIf { it.isFinite() && it >= safeMin } ?: safeMin
        if (!rawLot.isFinite() || rawLot <= 0.0) return safeMin
        val clamped = rawLot.coerceIn(safeMin, safeMax)
        val steps = floor((clamped - safeMin + 1e-9) / safeStep).coerceAtLeast(0.0)
        val snapped = safeMin + steps * safeStep
        val scale = if (safeStep < 0.001) 10_000.0 else if (safeStep < 0.01) 1_000.0 else 100.0
        return (round(snapped * scale) / scale).coerceIn(safeMin, safeMax)
    }

    /**
     * Computes the next hedge leg volume using:
     * - Leg 2: Original Lot × Hedge Multiplier (since latestLegLot == leg1Lot)
     * - Leg 3+: Previous Hedge Lot × Hedge Multiplier (in PREVIOUS_LEG basis, default)
     *   or Original Lot × Hedge Multiplier (in MANUAL_LEG_1 basis)
     * Normalized strictly to broker min/max/volume step and remaining basket total lot cap.
     */
    fun computeNextHedgeLot(
        config: HedgeBotConfig,
        leg1Lot: Double,
        latestLegLot: Double,
        currentTotalLots: Double,
        volumeSpec: BrokerVolumeSpec = BrokerVolumeSpec()
    ): Double {
        val safeMin = volumeSpec.minLot.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.MIN_LOT
        val safeMax = volumeSpec.maxLot.takeIf { it.isFinite() && it >= safeMin } ?: HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING
        val safeStep = volumeSpec.step.takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.LOT_STEP

        val ratio = config.effectiveLotRatio.coerceIn(1.0, HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING)
        val basisLot = when (config.lotBasis) {
            HedgeLotBasis.PREVIOUS_LEG -> latestLegLot
            HedgeLotBasis.MANUAL_LEG_1 -> leg1Lot
        }.coerceAtLeast(safeMin)

        val remainingCeiling = (config.maxTotalBasketLots - currentTotalLots).coerceAtLeast(0.0)
        if (remainingCeiling + 1e-9 < safeMin) return 0.0

        val maxAllowedForLeg = minOf(remainingCeiling, safeMax)
        val rawNext = basisLot * ratio
        val capped = rawNext.coerceAtMost(maxAllowedForLeg)
        val snapped = snapLotToStep(capped, step = safeStep, minLot = safeMin, maxLot = maxAllowedForLeg)
        return if (snapped > remainingCeiling + 1e-9 || snapped + 1e-9 < safeMin) 0.0 else snapped
    }

    fun computeWorstCasePreview(
        config: HedgeBotConfig,
        leg1Lot: Double = 0.01,
        referencePrice: Double = 2650.0,
        leverage: Int = 200,
        volumeSpec: BrokerVolumeSpec = BrokerVolumeSpec()
    ): HedgeWorstCasePreview {
        val previewMaxLegs = if (config.isUnlimitedLegs) 10 else config.effectiveMaxLegs.coerceAtMost(12)
        val safeStart = snapLotToStep(
            leg1Lot,
            step = volumeSpec.step,
            minLot = volumeSpec.minLot,
            maxLot = volumeSpec.maxLot
        )
        val lots = mutableListOf(safeStart)
        var runningTotal = safeStart
        var buyTotal = safeStart
        var sellTotal = 0.0
        val ratio = config.effectiveLotRatio.coerceIn(1.0, HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING)

        for (i in 1 until previewMaxLegs) {
            val base = when (config.lotBasis) {
                HedgeLotBasis.PREVIOUS_LEG -> lots.last()
                HedgeLotBasis.MANUAL_LEG_1 -> safeStart
            }
            val next = snapLotToStep(
                rawLot = (base * ratio).coerceAtLeast(volumeSpec.minLot),
                step = volumeSpec.step,
                minLot = volumeSpec.minLot,
                maxLot = volumeSpec.maxLot
            )
            lots += next
            runningTotal += next
            if (i % 2 == 0) buyTotal += next else sellTotal += next
        }

        val netExposure = round(abs(buyTotal - sellTotal) * 100.0) / 100.0
        val unhedgedMargin = MarginCalculator.requiredMarginUsd(
            symbol = config.symbol,
            price = referencePrice.takeIf { it > 0.0 } ?: 100.0,
            lotSize = netExposure.coerceAtLeast(if (previewMaxLegs == 1) safeStart else 0.0),
            leverage = leverage
        )
        val totalRounded = round(runningTotal * 100.0) / 100.0
        return HedgeWorstCasePreview(
            legLots = lots,
            totalWorstCaseLots = totalRounded,
            maxNetExposureLots = netExposure,
            estimatedUnhedgedMarginUsd = unhedgedMargin,
            exceedsLotCap = totalRounded > config.maxTotalBasketLots + 1e-6
        )
    }

    fun buildActiveBasket(
        config: HedgeBotConfig,
        openPositions: List<BrokerPositionEntity>,
        currentSpreadPoints: Double,
        referencePrice: Double? = null,
        bid: Double? = null,
        ask: Double? = null,
        volumeSpec: BrokerVolumeSpec = BrokerVolumeSpec(),
        closedPositions: List<BrokerPositionEntity> = emptyList(),
        preferredBasketId: String? = null,
        accountCurrency: String = "USD",
        currencyToUsdRate: Double = 1.0
    ): HedgeActiveBasket? {
        val hasLiveBidAsk = bid != null && ask != null &&
            bid.isFinite() && ask.isFinite() && bid > 0.0 && ask > 0.0
        val matched = openPositions
            .filter {
                !it.executionStatus.equals("CLOSED", ignoreCase = true) &&
                    !it.executionStatus.equals("REJECTED", ignoreCase = true) &&
                    isCycleLegForBot(it, config)
            }
            .sortedBy { it.openedAtEpochMs }

        if (matched.isEmpty()) return null
        val basketId = preferredBasketId?.takeIf { pref ->
            matched.any { it.basketId == pref }
        } ?: matched.first().basketId ?: return null
        val basketLegs = matched
            .filter { it.basketId == basketId }
            .map { leg ->
                if (hasLiveBidAsk) {
                    LivePositionMarkTracker.markPosition(leg, bid, ask)
                } else {
                    leg
                }
            }
        if (basketLegs.isEmpty()) return null

        val openIds = basketLegs.mapTo(HashSet()) { it.id }
        val openTickets = basketLegs.mapNotNull { it.brokerOrderId.trim().takeIf(String::isNotEmpty) }.toHashSet()
        // Include realized P/L ONLY from strictly CLOSED legs belonging to this exact cycle,
        // deduplicated against open IDs/tickets to guarantee zero double-counting.
        val closedCycleLegs = closedPositions.filter { closed ->
            closed.executionStatus.equals("CLOSED", ignoreCase = true) &&
                closed.basketId == basketId &&
                isCycleLegForBot(closed, config) &&
                closed.id !in openIds &&
                (closed.brokerOrderId.isBlank() || closed.brokerOrderId.trim() !in openTickets)
        }
        val closedRealizedPnl = round2(closedCycleLegs.sumOf { it.realizedPnlUsd ?: 0.0 })

        val manualLeg = basketLegs.firstOrNull { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
            ?: basketLegs.first()
        val botLegs = basketLegs.filter { it.id != manualLeg.id && (it.origin.equals("BOT", ignoreCase = true) || it.magicNumber != 0) }

        val buyLots = round2(basketLegs.filter { it.direction.equals("BUY", ignoreCase = true) }.sumOf { it.lotSize })
        val sellLots = round2(basketLegs.filter { it.direction.equals("SELL", ignoreCase = true) }.sumOf { it.lotSize })
        val totalOpenLots = round2(buyLots + sellLots)
        val netExposureLots = round2(buyLots - sellLots)

        val floatingPnl = round2(basketLegs.sumOf { it.floatingPnlUsd })
        val totalSwap = round2(basketLegs.sumOf { it.swapUsd })
        val totalCommission = round2(basketLegs.sumOf { it.commissionUsd })
        // Total Net Profit = Sum of all open legs' floating profit + swap + commission + prior realized cycle P/L
        val netBasketPnl = if (config.includeSwapsAndCommissions) {
            round2(floatingPnl + totalSwap + totalCommission + closedRealizedPnl)
        } else {
            round2(floatingPnl + closedRealizedPnl)
        }

        val distancePrice = triggerDistanceToPrice(config.symbol, config.hedgeTriggerDistance, config.triggerUnit)
        val latestLeg = basketLegs.last()
        val latestIsBuy = latestLeg.direction.equals("BUY", ignoreCase = true)
        val nextDirection = if (latestIsBuy) "SELL" else "BUY"

        val leg1IsBuy = manualLeg.direction.equals("BUY", ignoreCase = true)
        val leg1ZoneHigh = if (leg1IsBuy) manualLeg.entryPrice else manualLeg.entryPrice + distancePrice
        val leg1ZoneLow = if (leg1IsBuy) manualLeg.entryPrice - distancePrice else manualLeg.entryPrice

        val (upperLock, lowerTrigger, nextTriggerPrice) = if (config.anchorMode == HedgeAnchorMode.LEG_1_ZONE) {
            val nextTrig = if (nextDirection == "SELL") leg1ZoneLow else leg1ZoneHigh
            Triple(leg1ZoneHigh, leg1ZoneLow, nextTrig)
        } else {
            val nextTrig = if (latestIsBuy) latestLeg.entryPrice - distancePrice else latestLeg.entryPrice + distancePrice
            val upper = maxOf(latestLeg.entryPrice, nextTrig)
            val lower = minOf(latestLeg.entryPrice, nextTrig)
            Triple(upper, lower, nextTrig)
        }

        val canOpenAnotherLeg = basketLegs.size < config.effectiveMaxLegs
        val nextLot = if (!canOpenAnotherLeg) {
            0.0
        } else {
            computeNextHedgeLot(
                config = config,
                leg1Lot = manualLeg.lotSize,
                latestLegLot = latestLeg.lotSize,
                currentTotalLots = totalOpenLots,
                volumeSpec = volumeSpec
            )
        }

        val tpTarget = config.basketTpUsd.coerceAtLeast(0.01)
        val maxLoss = abs(config.basketMaxLossUsd).coerceAtLeast(0.01)
        val tpFraction = (netBasketPnl / tpTarget).toFloat().coerceIn(0f, 1f)
        val lossFraction = if (netBasketPnl < 0.0) (abs(netBasketPnl) / maxLoss).toFloat().coerceIn(0f, 1f) else 0f
        val remainingProfit = round2((config.basketTpUsd - netBasketPnl).coerceAtLeast(0.0))

        return HedgeActiveBasket(
            basketId = basketId,
            symbol = config.symbol,
            legs = basketLegs,
            manualLeg = manualLeg,
            botLegs = botLegs,
            buyLots = buyLots,
            sellLots = sellLots,
            netExposureLots = netExposureLots,
            totalOpenLots = totalOpenLots,
            floatingPnlUsd = floatingPnl,
            totalSwapUsd = totalSwap,
            totalCommissionUsd = totalCommission,
            netBasketPnlUsd = netBasketPnl,
            spreadPoints = currentSpreadPoints,
            spreadSafe = currentSpreadPoints <= config.maxAllowedSpreadPts,
            upperLockPrice = upperLock,
            lowerTriggerPrice = lowerTrigger,
            nextTriggerPrice = nextTriggerPrice,
            nextDirection = if (canOpenAnotherLeg) nextDirection else null,
            nextLotSize = nextLot,
            tpProgressFraction = tpFraction,
            lossProgressFraction = lossFraction,
            originalLotSize = manualLeg.lotSize,
            currentLegNumber = basketLegs.size,
            totalAccountOpenPositions = openPositions.size,
            closedLegsRealizedPnlUsd = closedRealizedPnl,
            closedLegsCount = closedCycleLegs.size,
            accountCurrency = accountCurrency.trim().uppercase(Locale.US).ifBlank { "USD" },
            currencyToUsdRate = currencyToUsdRate.takeIf { it.isFinite() && it > 0.0 } ?: 1.0,
            remainingProfitToTargetUsd = remainingProfit
        )
    }

    fun evaluateBasketAction(
        config: HedgeBotConfig,
        basket: HedgeActiveBasket?,
        bid: Double,
        ask: Double,
        nowEpochMs: Long = System.currentTimeMillis(),
        minLot: Double = HedgeBotDefaults.MIN_LOT,
        closeState: HedgeCloseState = HedgeCloseState.NORMAL
    ): HedgeBasketDecision {
        if (basket == null) return HedgeBasketDecision.None

        // 0. Close-All safety guard: while closing or verifying, NEVER open new hedging legs
        // and keep driving the close-all state machine until all legs are verified closed.
        if (closeState.isClosingOrVerifying) {
            return HedgeBasketDecision.CloseBasket(
                basketId = basket.basketId,
                closeReason = "TP",
                netPnlUsd = basket.netBasketPnlUsd
            )
        }

        if (!config.isEnabled) return HedgeBasketDecision.None
        if (config.pauseUntilUtcMs != null && config.pauseUntilUtcMs > nowEpochMs) return HedgeBasketDecision.None

        // 1. Check Global Basket Target Profit & Safety Max Loss FIRST (independent of bid/ask/spread/maxLegs)
        if (config.basketTpUsd > 0.0 && basket.netBasketPnlUsd + 1e-9 >= config.basketTpUsd) {
            return HedgeBasketDecision.CloseBasket(
                basketId = basket.basketId,
                closeReason = "TP",
                netPnlUsd = basket.netBasketPnlUsd
            )
        }
        val maxLossAbs = abs(config.basketMaxLossUsd)
        if (maxLossAbs > 0.0 && basket.netBasketPnlUsd - 1e-9 <= -maxLossAbs) {
            return HedgeBasketDecision.CloseBasket(
                basketId = basket.basketId,
                closeReason = "MAX_LOSS",
                netPnlUsd = basket.netBasketPnlUsd
            )
        }

        if (bid <= 0.0 || ask <= 0.0 || !bid.isFinite() || !ask.isFinite()) return HedgeBasketDecision.None

        // 2. Check max hedge legs ceiling (when not unlimited)
        if (basket.totalLegs >= config.effectiveMaxLegs) {
            return HedgeBasketDecision.Skip("Max hedge legs (${config.formatMaxLegsLabel()}) reached.")
        }

        // 3. Check max open positions limit (when > 0)
        if (config.maxOpenPositions > 0 && basket.totalAccountOpenPositions >= config.maxOpenPositions) {
            return HedgeBasketDecision.Skip("Max open positions (${config.maxOpenPositions}) reached.")
        }

        // 4. Check spread spike protection
        if (!basket.spreadSafe) {
            return HedgeBasketDecision.Skip("Spread ${String.format(Locale.US, "%.0f", basket.spreadPoints)} pts exceeds max ${String.format(Locale.US, "%.0f", config.maxAllowedSpreadPts)} pts.")
        }

        // 5. Check next lot sizing ceiling
        if (basket.nextLotSize + 1e-9 < minLot) {
            return HedgeBasketDecision.Skip("Max total basket lots (${String.format(Locale.US, "%.2f", config.maxTotalBasketLots)}) reached.")
        }

        // 6. Guard against duplicate hedge leg opening
        val nextLegNumber = basket.totalLegs + 1
        val uniqueLegId = "${basket.basketId}-L${nextLegNumber}"
        val expectedIdemKey = "HB-LEG-$uniqueLegId"
        val duplicateExists = basket.legs.any { leg ->
            leg.idempotencyKey == expectedIdemKey ||
                leg.brokerResponse.contains(uniqueLegId, ignoreCase = true)
        }
        if (duplicateExists) {
            return HedgeBasketDecision.Skip("Hedge Leg $nextLegNumber ($uniqueLegId) already exists.")
        }

        // 7. Evaluate adverse trigger price
        val triggerPrice = basket.nextTriggerPrice ?: return HedgeBasketDecision.None
        val nextDir = basket.nextDirection ?: return HedgeBasketDecision.None
        val hit = if (nextDir == "SELL") bid <= triggerPrice else ask >= triggerPrice
        if (!hit) return HedgeBasketDecision.None

        return HedgeBasketDecision.OpenHedgeLeg(
            basketId = basket.basketId,
            symbol = basket.symbol,
            direction = nextDir,
            lotSize = basket.nextLotSize,
            triggerPrice = triggerPrice,
            reason = "Leg $nextLegNumber ($uniqueLegId) · adverse move hit ${config.formatTriggerLabel()} trigger @ ${String.format(Locale.US, "%.2f", triggerPrice)}",
            legNumber = nextLegNumber,
            uniqueLegId = uniqueLegId
        )
    }

    fun formatProfitLogSummary(basket: HedgeActiveBasket, config: HedgeBotConfig, closeState: HedgeCloseState): String {
        val parts = buildString {
            append("Cycle=${basket.basketId}")
            append(" State=${closeState.name}")
            append(" Legs=${basket.totalLegs}")
            append(" Float=${formatSignedUsd(basket.floatingPnlUsd)}")
            if (config.includeSwapsAndCommissions) {
                append(" Swap=${formatSignedUsd(basket.totalSwapUsd)}")
                append(" Comm=${formatSignedUsd(basket.totalCommissionUsd)}")
            }
            if (basket.closedLegsCount > 0) {
                append(" Realized(${basket.closedLegsCount})=${formatSignedUsd(basket.closedLegsRealizedPnlUsd)}")
            }
            append(" Net=${formatSignedUsd(basket.netBasketPnlUsd)}")
            append(" Target=$${String.format(Locale.US, "%.2f", config.basketTpUsd)}")
            append(" Rem=$${String.format(Locale.US, "%.2f", basket.remainingProfitToTargetUsd)}")
            if (!basket.accountCurrency.equals("USD", ignoreCase = true)) {
                append(" Cur=${basket.accountCurrency}@${String.format(Locale.US, "%.4f", basket.currencyToUsdRate)}")
            }
        }
        return parts
    }

    fun resolveStatus(
        config: HedgeBotConfig,
        activeBasket: HedgeActiveBasket?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): HedgeBotStatus = when {
        config.pauseUntilUtcMs != null && config.pauseUntilUtcMs > nowEpochMs -> HedgeBotStatus.PAUSED
        !config.isEnabled -> HedgeBotStatus.OFF
        activeBasket != null -> HedgeBotStatus.ACTIVE_MANAGING
        else -> HedgeBotStatus.WAITING
    }

    fun validateSettingEdit(
        oldConfig: HedgeBotConfig,
        proposed: HedgeBotConfig,
        activeBasket: HedgeActiveBasket?,
        otherBotMagicNumbers: Set<Int>,
        isLiveMode: Boolean,
        bypassRiskConfirm: Boolean = false,
        bypassThresholdConfirm: Boolean = false
    ): HedgeEditValidation {
        if (!proposed.hedgeTriggerDistance.isFinite() || proposed.hedgeTriggerDistance <= 0.0) {
            return HedgeEditValidation.Blocked("Hedge Trigger distance must be greater than 0.")
        }
        if (!proposed.basketTpUsd.isFinite() || proposed.basketTpUsd <= 0.0) {
            return HedgeEditValidation.Blocked("Basket TP must be greater than $0.00.")
        }
        if (!proposed.basketMaxLossUsd.isFinite() || proposed.basketMaxLossUsd <= 0.0) {
            return HedgeEditValidation.Blocked("Basket Max Loss must be greater than $0.00.")
        }
        if (!proposed.maxAllowedSpreadPts.isFinite() || proposed.maxAllowedSpreadPts <= 0.0) {
            return HedgeEditValidation.Blocked("Max Allowed Spread must be greater than 0 pts.")
        }
        if (proposed.magicNumber <= 0) {
            return HedgeEditValidation.Blocked("Magic Number must be a positive integer (e.g., 202602).")
        }

        if (proposed.maxOpenPositions < 0) {
            return HedgeEditValidation.Blocked("Max Open Positions must be 0 (unlimited) or a positive integer.")
        }

        // Lock Symbol & Magic Number while a basket is open so hedges are never orphaned
        if (activeBasket != null) {
            if (!InstrumentSymbolResolver.isSameInstrument(oldConfig.symbol, proposed.symbol)) {
                return HedgeEditValidation.Blocked("Close active basket before changing pair.")
            }
            if (oldConfig.magicNumber != proposed.magicNumber) {
                return HedgeEditValidation.Blocked("Close active basket before changing Magic Number.")
            }
        }

        // Safe clamping to configurable broker-level ceilings
        val clampedRatio = proposed.customLotRatio.coerceIn(1.0, HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING)
        val clampedMaxLots = snapLotToStep(
            proposed.maxTotalBasketLots.coerceIn(HedgeBotDefaults.MIN_LOT, HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING),
            maxLot = HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING
        )
        val sanitized = proposed.copy(
            symbol = proposed.symbol.trim().uppercase(Locale.US).ifBlank { oldConfig.symbol },
            customLotRatio = round(clampedRatio * 100.0) / 100.0,
            maxTotalBasketLots = clampedMaxLots,
            maxOpenPositions = proposed.maxOpenPositions.coerceAtLeast(0),
            maxHedgeLegs = when (proposed.hedgeMode) {
                HedgeBotMode.DEFENSIVE_LOCK -> 2
                HedgeBotMode.ZONE_RECOVERY -> if (proposed.maxHedgeLegs <= HedgeBotDefaults.UNLIMITED_LEGS_VALUE) {
                    HedgeBotDefaults.UNLIMITED_LEGS_VALUE
                } else {
                    proposed.maxHedgeLegs.coerceAtLeast(2)
                }
            },
            basketMaxLossUsd = abs(proposed.basketMaxLossUsd),
            lastUpdatedEpochMs = System.currentTimeMillis()
        )

        // Check mid-basket TP/SL crossover guard
        if (activeBasket != null && !bypassThresholdConfirm) {
            val curPnl = activeBasket.netBasketPnlUsd
            if (curPnl >= sanitized.basketTpUsd) {
                return HedgeEditValidation.ConfirmThresholdCrossed(
                    sanitizedConfig = sanitized,
                    currentPnlUsd = curPnl,
                    isTpCross = true,
                    thresholdUsd = sanitized.basketTpUsd,
                    message = "Current P&L (${formatSignedUsd(curPnl)}) already exceeds new TP ($${String.format(Locale.US, "%.2f", sanitized.basketTpUsd)}). Close basket now or cancel?"
                )
            }
            if (curPnl <= -sanitized.basketMaxLossUsd) {
                return HedgeEditValidation.ConfirmThresholdCrossed(
                    sanitizedConfig = sanitized,
                    currentPnlUsd = curPnl,
                    isTpCross = false,
                    thresholdUsd = sanitized.basketMaxLossUsd,
                    message = "Current P&L (${formatSignedUsd(curPnl)}) already hits new Max Loss (-$${String.format(Locale.US, "%.2f", sanitized.basketMaxLossUsd)}). Close basket now or cancel?"
                )
            }
        }

        // Check risk increase (Lot Ratio or Max Total Basket Lots raised)
        val riskIncreased = sanitized.effectiveLotRatio > oldConfig.effectiveLotRatio + 0.001 ||
            sanitized.maxTotalBasketLots > oldConfig.maxTotalBasketLots + 0.001
        val prevPreview = computeWorstCasePreview(oldConfig, activeBasket?.manualLeg?.lotSize ?: 0.01)
        val newPreview = computeWorstCasePreview(sanitized, activeBasket?.manualLeg?.lotSize ?: 0.01)
        if (!bypassRiskConfirm && riskIncreased && (isLiveMode || newPreview.totalWorstCaseLots >= 0.08)) {
            return HedgeEditValidation.ConfirmRiskIncrease(
                sanitizedConfig = sanitized,
                previousWorstCaseLots = prevPreview.totalWorstCaseLots,
                newWorstCaseLots = newPreview.totalWorstCaseLots,
                requiresLiveBiometric = isLiveMode,
                message = "Worst-case basket volume updates from ${String.format(Locale.US, "%.2f", prevPreview.totalWorstCaseLots)} to ${String.format(Locale.US, "%.2f", newPreview.totalWorstCaseLots)} lots."
            )
        }

        val advisory = buildList {
            if (activeBasket != null && sanitized.effectiveMaxLegs < activeBasket.totalLegs) {
                add("Saved: blocks additional hedge legs without closing existing ${activeBasket.totalLegs} legs.")
            }
            if (sanitized.magicNumber in otherBotMagicNumbers) {
                add("Magic #${sanitized.magicNumber} matches another bot — consider changing it to avoid ticket overlap.")
            }
        }.joinToString(" ").takeIf { it.isNotBlank() }

        val summary = buildChangeSummary(oldConfig, sanitized)
        return HedgeEditValidation.Allowed(sanitized, summary, advisory)
    }

    fun buildChartOverlay(
        config: HedgeBotConfig,
        activeBasket: HedgeActiveBasket?
    ): HedgeBotChartOverlay? {
        if (activeBasket == null) return null
        val legs = activeBasket.legs.map { leg ->
            HedgeBotChartLegLine(
                ticketId = leg.brokerOrderId,
                direction = leg.direction,
                lotSize = leg.lotSize,
                entryPrice = leg.entryPrice,
                isManual = leg.origin.equals("MANUAL", ignoreCase = true) || leg.magicNumber == 0
            )
        }
        return HedgeBotChartOverlay(
            symbol = activeBasket.symbol,
            basketId = activeBasket.basketId,
            legLines = legs,
            nextTriggerPrice = activeBasket.nextTriggerPrice,
            nextDirection = activeBasket.nextDirection,
            zoneHighPrice = activeBasket.upperLockPrice,
            zoneLowPrice = activeBasket.lowerTriggerPrice,
            triggerLabel = config.formatTriggerLabel()
        )
    }

    private fun buildChangeSummary(old: HedgeBotConfig, updated: HedgeBotConfig): String = when {
        old.hedgeTriggerDistance != updated.hedgeTriggerDistance || old.triggerUnit != updated.triggerUnit ->
            "Hedge Trigger updated: ${old.formatTriggerLabel()} → ${updated.formatTriggerLabel()}"
        old.maxHedgeLegs != updated.maxHedgeLegs ->
            "Max Hedge Legs updated: ${old.formatMaxLegsLabel()} → ${updated.formatMaxLegsLabel()}"
        old.maxOpenPositions != updated.maxOpenPositions ->
            "Max Open Positions: ${if (updated.maxOpenPositions <= 0) "Unlimited" else updated.maxOpenPositions.toString()}"
        old.basketTpUsd != updated.basketTpUsd ->
            "Total Profit Target updated: $${String.format(Locale.US, "%.2f", old.basketTpUsd)} → $${String.format(Locale.US, "%.2f", updated.basketTpUsd)}"
        old.basketMaxLossUsd != updated.basketMaxLossUsd ->
            "Basket Max Loss updated: -$${String.format(Locale.US, "%.2f", old.basketMaxLossUsd)} → -$${String.format(Locale.US, "%.2f", updated.basketMaxLossUsd)}"
        old.lotRatioPreset != updated.lotRatioPreset || old.customLotRatio != updated.customLotRatio ->
            "Lot Ratio updated: ${String.format(Locale.US, "%.2f", old.effectiveLotRatio)}x → ${String.format(Locale.US, "%.2f", updated.effectiveLotRatio)}x"
        old.autoDetectManualOrder != updated.autoDetectManualOrder ->
            "Auto-Detect Manual Order: ${if (updated.autoDetectManualOrder) "ON" else "OFF"}"
        old.closeByOffsetting != updated.closeByOffsetting ->
            "MT5 Close By Offsetting: ${if (updated.closeByOffsetting) "ON" else "OFF"}"
        old.maxTotalBasketLots != updated.maxTotalBasketLots ->
            "Max Total Basket Lots: ${String.format(Locale.US, "%.2f", old.maxTotalBasketLots)} → ${String.format(Locale.US, "%.2f", updated.maxTotalBasketLots)} lot"
        old.maxAllowedSpreadPts != updated.maxAllowedSpreadPts ->
            "Max Allowed Spread: ${String.format(Locale.US, "%.0f", old.maxAllowedSpreadPts)} → ${String.format(Locale.US, "%.0f", updated.maxAllowedSpreadPts)} pts"
        old.symbol != updated.symbol ->
            "Pair updated: ${old.symbol} → ${updated.symbol}"
        old.timeframe != updated.timeframe ->
            "Timeframe updated: ${old.timeframe} → ${updated.timeframe}"
        old.hedgeMode != updated.hedgeMode ->
            "Hedge Mode updated: ${updated.hedgeMode.shortLabel}"
        old.magicNumber != updated.magicNumber ->
            "Magic Number updated: ${old.magicNumber} → ${updated.magicNumber}"
        else -> "HedgeBot settings saved • Live"
    }

    fun formatSignedUsd(value: Double): String {
        val absVal = abs(value)
        return if (value >= 0.0) {
            "+$${String.format(Locale.US, "%.2f", absVal)}"
        } else {
            "-$${String.format(Locale.US, "%.2f", absVal)}"
        }
    }
}
