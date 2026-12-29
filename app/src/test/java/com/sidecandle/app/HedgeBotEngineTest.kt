package com.sidecandle.app

import com.sidecandle.app.broker.MarginCalculator
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.hedgebot.HedgeAnchorMode
import com.sidecandle.app.hedgebot.HedgeBasketDecision
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotDefaults
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotStatus
import com.sidecandle.app.hedgebot.HedgeEditValidation
import com.sidecandle.app.hedgebot.HedgeLotBasis
import com.sidecandle.app.hedgebot.HedgeLotRatioPreset
import com.sidecandle.app.hedgebot.HedgeTriggerUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HedgeBotEngineTest {

    private fun samplePosition(
        id: Long,
        direction: String,
        lotSize: Double,
        entryPrice: Double,
        basketId: String? = "HB-100001",
        origin: String = "MANUAL",
        magicNumber: Int = 0,
        floatingPnlUsd: Double = 0.0,
        swapUsd: Double = 0.0,
        commissionUsd: Double = 0.0,
        openedAtEpochMs: Long = 1_000L * id
    ): BrokerPositionEntity = BrokerPositionEntity(
        id = id,
        idempotencyKey = "IDEM-$id",
        brokerOrderId = "ORD-$id",
        symbol = "XAUUSD",
        direction = direction,
        lotSize = lotSize,
        entryPrice = entryPrice,
        currentPrice = entryPrice,
        stopLoss = null,
        takeProfit = null,
        floatingPnlUsd = floatingPnlUsd,
        realizedPnlUsd = null,
        executionMethod = "PAPER_BROKER",
        executionStatus = "OPEN",
        strategyName = "HedgeBot",
        accountMode = "DEMO",
        openedAtEpochMs = openedAtEpochMs,
        closedAtEpochMs = null,
        updatedAtEpochMs = openedAtEpochMs,
        basketId = basketId,
        origin = origin,
        magicNumber = magicNumber,
        swapUsd = swapUsd,
        commissionUsd = commissionUsd
    )

    @Test
    fun `triggerDistanceToPrice converts points pips and raw price accurately`() {
        val pts = HedgeBotEngine.triggerDistanceToPrice("XAUUSD", 250.0, HedgeTriggerUnit.POINTS)
        val pips = HedgeBotEngine.triggerDistanceToPrice("XAUUSD", 25.0, HedgeTriggerUnit.PIPS)
        val raw = HedgeBotEngine.triggerDistanceToPrice("XAUUSD", 3.5, HedgeTriggerUnit.PRICE)

        assertEquals(2.50, pts, 0.0001)
        assertEquals(2.50, pips, 0.0001)
        assertEquals(3.50, raw, 0.0001)
    }

    @Test
    fun `computeNextHedgeLot uses default 2_0x multiplier and respects total lot cap`() {
        val defaults = HedgeBotEngine.buildSafeDefaults("XAUUSD")
        assertEquals(2.0, defaults.effectiveLotRatio, 0.0001)
        assertEquals(5, defaults.maxHedgeLegs)
        assertEquals(HedgeLotBasis.PREVIOUS_LEG, defaults.lotBasis)

        // Prompt examples: 0.01 -> 0.02, 0.02 -> 0.04, 0.05 -> 0.10, 0.10 -> 0.20
        assertEquals(0.02, HedgeBotEngine.computeNextHedgeLot(defaults, 0.01, 0.01, 0.01), 0.0001)
        assertEquals(0.04, HedgeBotEngine.computeNextHedgeLot(defaults, 0.02, 0.02, 0.02), 0.0001)
        assertEquals(0.10, HedgeBotEngine.computeNextHedgeLot(defaults, 0.05, 0.05, 0.05), 0.0001)
        assertEquals(0.20, HedgeBotEngine.computeNextHedgeLot(defaults, 0.10, 0.10, 0.10), 0.0001)

        // Total lot cap clamping
        val cappedCfg = defaults.copy(maxTotalBasketLots = 0.50)
        val capped = HedgeBotEngine.computeNextHedgeLot(cappedCfg, leg1Lot = 0.10, latestLegLot = 0.20, currentTotalLots = 0.47)
        assertEquals(0.03, capped, 0.0001)

        val blocked = HedgeBotEngine.computeNextHedgeLot(cappedCfg, leg1Lot = 0.10, latestLegLot = 0.20, currentTotalLots = 0.50)
        assertEquals(0.0, blocked, 0.0001)

        // Custom multiplier above 2.0x supported up to broker ceiling (10.0x)
        val customCfg = defaults.copy(lotRatioPreset = HedgeLotRatioPreset.CUSTOM, customLotRatio = 2.5, maxTotalBasketLots = 5.0)
        assertEquals(0.25, HedgeBotEngine.computeNextHedgeLot(customCfg, 0.10, 0.10, 0.10), 0.0001)
    }

    @Test
    fun `resolveStatus waits for manual entry when enabled without basket`() {
        val cfg = HedgeBotConfig(isEnabled = true)
        assertEquals(HedgeBotStatus.WAITING, HedgeBotEngine.resolveStatus(cfg, null))
        assertEquals(HedgeBotStatus.OFF, HedgeBotEngine.resolveStatus(cfg.copy(isEnabled = false), null))

        val basket = HedgeBotEngine.buildActiveBasket(cfg, listOf(samplePosition(1, "BUY", 0.01, 2650.0)), 15.0)
        assertEquals(HedgeBotStatus.ACTIVE_MANAGING, HedgeBotEngine.resolveStatus(cfg, basket))
    }

    @Test
    fun `evaluateBasketAction opens opposite hedge leg at 2x multiplier and respects spread guard`() {
        val cfg = HedgeBotConfig(
            isEnabled = true,
            symbol = "XAUUSD",
            hedgeTriggerDistance = 250.0, // $2.50
            triggerUnit = HedgeTriggerUnit.POINTS,
            anchorMode = HedgeAnchorMode.LATEST_LEG,
            maxHedgeLegs = 5,
            maxAllowedSpreadPts = 40.0
        )
        val leg1 = samplePosition(1, "BUY", 0.01, 2650.00, origin = "MANUAL", magicNumber = 0)
        val basketNormalSpread = HedgeBotEngine.buildActiveBasket(cfg, listOf(leg1), currentSpreadPoints = 20.0)!!

        // Price moved adversely to 2647.20 (down $2.80 >= $2.50) -> SELL Leg 2 at 0.02 lots
        val decision = HedgeBotEngine.evaluateBasketAction(cfg, basketNormalSpread, bid = 2647.20, ask = 2647.40, nowEpochMs = 10_000L)
        assertTrue(decision is HedgeBasketDecision.OpenHedgeLeg)
        val open = decision as HedgeBasketDecision.OpenHedgeLeg
        assertEquals("SELL", open.direction)
        assertEquals(0.02, open.lotSize, 0.0001)
        assertEquals(2, open.legNumber)
        assertEquals("HB-100001-L2", open.uniqueLegId)

        // Wide spread blocks hedge opening
        val basketWideSpread = HedgeBotEngine.buildActiveBasket(cfg, listOf(leg1), currentSpreadPoints = 80.0)!!
        val skipped = HedgeBotEngine.evaluateBasketAction(cfg, basketWideSpread, bid = 2647.20, ask = 2648.00, nowEpochMs = 10_000L)
        assertTrue(skipped is HedgeBasketDecision.Skip)
    }

    @Test
    fun `multi leg progression doubles each leg from 0_01 through 0_16 and supports unlimited legs`() {
        val cfg = HedgeBotEngine.buildSafeDefaults("XAUUSD").copy(
            isEnabled = true,
            hedgeTriggerDistance = 250.0,
            triggerUnit = HedgeTriggerUnit.POINTS,
            anchorMode = HedgeAnchorMode.LATEST_LEG,
            maxHedgeLegs = 5,
            maxTotalBasketLots = 2.0,
            maxOpenPositions = 10
        )

        val legs = mutableListOf(samplePosition(1, "BUY", 0.01, 2650.00, origin = "MANUAL", magicNumber = 0))
        val expectedDirs = listOf("SELL", "BUY", "SELL", "BUY")
        val expectedLots = listOf(0.02, 0.04, 0.08, 0.16)
        val triggerBids = listOf(2647.40, 2650.00, 2647.40, 2650.00)
        val triggerAsks = listOf(2647.60, 2650.20, 2647.60, 2650.20)

        for (step in expectedDirs.indices) {
            val basket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 20.0))
            assertEquals(0.01, basket.originalLotSize, 0.0001)
            assertEquals(step + 1, basket.currentLegNumber)
            val decision = HedgeBotEngine.evaluateBasketAction(cfg, basket, bid = triggerBids[step], ask = triggerAsks[step])
            assertTrue("Expected OpenHedgeLeg at step ${step + 2}", decision is HedgeBasketDecision.OpenHedgeLeg)
            val open = decision as HedgeBasketDecision.OpenHedgeLeg
            assertEquals(expectedDirs[step], open.direction)
            assertEquals(expectedLots[step], open.lotSize, 0.0001)
            assertEquals(step + 2, open.legNumber)
            assertEquals("HB-100001-L${step + 2}", open.uniqueLegId)

            legs += samplePosition(
                id = (step + 2).toLong(),
                direction = open.direction,
                lotSize = open.lotSize,
                entryPrice = if (open.direction == "SELL") triggerBids[step] else triggerAsks[step],
                origin = "BOT",
                magicNumber = cfg.magicNumber
            ).copy(idempotencyKey = "HB-LEG-${open.uniqueLegId}")
        }

        // At 5 legs (0.01+0.02+0.04+0.08+0.16 = 0.31), default maxHedgeLegs=5 stops further entries
        val fullBasket = requireNotNull(HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 20.0))
        assertEquals(0.31, fullBasket.totalOpenLots, 0.0001)
        assertEquals(5, fullBasket.totalLegs)
        assertEquals(0.01, fullBasket.originalLotSize, 0.0001)
        assertTrue(HedgeBotEngine.evaluateBasketAction(cfg, fullBasket, bid = 2640.0, ask = 2640.2) is HedgeBasketDecision.Skip)

        // With Unlimited legs (maxHedgeLegs = 0), Leg 6 opens at 0.32 lots
        val unlimitedCfg = cfg.copy(maxHedgeLegs = 0)
        val unlimBasket = requireNotNull(HedgeBotEngine.buildActiveBasket(unlimitedCfg, legs, currentSpreadPoints = 20.0))
        val leg6 = HedgeBotEngine.evaluateBasketAction(unlimitedCfg, unlimBasket, bid = 2647.40, ask = 2647.60)
        assertTrue(leg6 is HedgeBasketDecision.OpenHedgeLeg)
        assertEquals(0.32, (leg6 as HedgeBasketDecision.OpenHedgeLeg).lotSize, 0.0001)
        assertEquals("HB-100001-L6", leg6.uniqueLegId)
    }

    @Test
    fun `duplicate leg id and maxOpenPositions and broker volume step are enforced`() {
        val cfg = HedgeBotEngine.buildSafeDefaults("XAUUSD").copy(
            isEnabled = true,
            maxHedgeLegs = 5,
            maxOpenPositions = 2
        )
        val leg1 = samplePosition(1, "BUY", 0.01, 2650.00, origin = "MANUAL", magicNumber = 0)
        val unrelated = samplePosition(99, "BUY", 0.01, 1.0850, basketId = null, origin = "MANUAL", magicNumber = 0)
            .copy(symbol = "EURUSD")

        // Max open positions (2 total across account) blocks opening hedge leg 2
        val blockedByPos = HedgeBotEngine.buildActiveBasket(cfg, listOf(leg1, unrelated), currentSpreadPoints = 15.0)!!
        val posDecision = HedgeBotEngine.evaluateBasketAction(cfg, blockedByPos, bid = 2647.0, ask = 2647.2)
        assertTrue(posDecision is HedgeBasketDecision.Skip)

        // Broker volume step normalization (step=0.05, min=0.05, max=0.15)
        val spec = com.sidecandle.app.hedgebot.BrokerVolumeSpec(minLot = 0.05, maxLot = 0.15, step = 0.05)
        val nextStepped = HedgeBotEngine.computeNextHedgeLot(
            config = cfg.copy(maxTotalBasketLots = 5.0),
            leg1Lot = 0.06,
            latestLegLot = 0.06,
            currentTotalLots = 0.06,
            volumeSpec = spec
        )
        assertEquals(0.10, nextStepped, 0.0001)

        // Duplicate leg id already present in basket blocks reopening the same leg
        val dupLeg = samplePosition(2, "SELL", 0.02, 2647.40, origin = "BOT", magicNumber = cfg.magicNumber)
            .copy(idempotencyKey = "HB-LEG-HB-100001-L2")
        val dupBasket = HedgeBotEngine.buildActiveBasket(cfg.copy(maxOpenPositions = 10), listOf(leg1), currentSpreadPoints = 15.0)!!
            .copy(legs = listOf(leg1.copy(brokerResponse = "Filled HB-100001-L2"), dupLeg).take(1))
        val dupDecision = HedgeBotEngine.evaluateBasketAction(cfg.copy(maxOpenPositions = 10), dupBasket, bid = 2647.0, ask = 2647.2)
        assertTrue(dupDecision is HedgeBasketDecision.Skip)
    }

    @Test
    fun `evaluateBasketAction triggers TP and Max Loss closes including fees when enabled`() {
        val cfg = HedgeBotConfig(
            isEnabled = true,
            basketTpUsd = 10.0,
            basketMaxLossUsd = 50.0,
            includeSwapsAndCommissions = true
        )
        val legTp = samplePosition(1, "BUY", 0.02, 2650.0, floatingPnlUsd = 12.0, swapUsd = -1.0, commissionUsd = -0.5)
        val basketTp = HedgeBotEngine.buildActiveBasket(cfg, listOf(legTp), 15.0)!!
        val tpDecision = HedgeBotEngine.evaluateBasketAction(cfg, basketTp, bid = 2656.0, ask = 2656.2, nowEpochMs = 10_000L)
        assertTrue(tpDecision is HedgeBasketDecision.CloseBasket)
        assertEquals("TP", (tpDecision as HedgeBasketDecision.CloseBasket).closeReason)

        val legSl = samplePosition(2, "BUY", 0.02, 2650.0, floatingPnlUsd = -49.0, swapUsd = -1.5, commissionUsd = -0.5)
        val basketSl = HedgeBotEngine.buildActiveBasket(cfg, listOf(legSl), 15.0)!!
        val slDecision = HedgeBotEngine.evaluateBasketAction(cfg, basketSl, bid = 2625.0, ask = 2625.2, nowEpochMs = 10_000L)
        assertTrue(slDecision is HedgeBasketDecision.CloseBasket)
        assertEquals("MAX_LOSS", (slDecision as HedgeBasketDecision.CloseBasket).closeReason)
    }

    @Test
    fun `matched volume hedging nets used margin to zero`() {
        val buyLeg = samplePosition(1, "BUY", 0.10, 2650.0)
        val sellLeg = samplePosition(2, "SELL", 0.10, 2648.0, origin = "BOT", magicNumber = 202602)
        val margin = MarginCalculator.totalUsedMarginUsd(listOf(buyLeg, sellLeg), leverage = 200)
        assertEquals(0.0, margin, 0.0001)

        // Asymmetric hedge charges margin ONLY on unhedged net volume (0.05 lot)
        val largerSell = samplePosition(3, "SELL", 0.15, 2648.0, origin = "BOT", magicNumber = 202602)
        val partialMargin = MarginCalculator.totalUsedMarginUsd(listOf(buyLeg, largerSell), leverage = 200)
        val expectedNetMargin = MarginCalculator.requiredMarginUsd("XAUUSD", 2648.0, 0.05, 200)
        assertEquals(expectedNetMargin, partialMargin, 0.05)
    }

    @Test
    fun `validateSettingEdit enforces symbol lock magic lock ceilings threshold cross and risk confirm`() {
        val base = HedgeBotConfig(
            isEnabled = true,
            symbol = "XAUUSD",
            magicNumber = 202602,
            maxHedgeLegs = 3,
            lotRatioPreset = HedgeLotRatioPreset.FLAT_1X,
            basketTpUsd = 20.0,
            basketMaxLossUsd = 100.0
        )
        val openLeg = samplePosition(1, "BUY", 0.02, 2650.0, floatingPnlUsd = 12.0)
        val activeBasket = HedgeBotEngine.buildActiveBasket(base, listOf(openLeg), 15.0)!!

        // 1. Symbol lock mid-basket
        val symChange = HedgeBotEngine.validateSettingEdit(base, base.copy(symbol = "BTCUSDT"), activeBasket, setOf(20260501), false)
        assertTrue(symChange is HedgeEditValidation.Blocked)

        // 2. Magic lock mid-basket
        val magicChange = HedgeBotEngine.validateSettingEdit(base, base.copy(magicNumber = 999999), activeBasket, setOf(20260501), false)
        assertTrue(magicChange is HedgeEditValidation.Blocked)

        // 3. Lowering TP below current floating profit asks confirmation
        val tpCross = HedgeBotEngine.validateSettingEdit(base, base.copy(basketTpUsd = 10.0), activeBasket, setOf(20260501), false)
        assertTrue(tpCross is HedgeEditValidation.ConfirmThresholdCrossed)
        assertTrue((tpCross as HedgeEditValidation.ConfirmThresholdCrossed).isTpCross)

        // 4. Increasing risk (ratio 1.0x -> 1.5x) requires confirmation + Live biometric flag
        val riskUp = HedgeBotEngine.validateSettingEdit(
            oldConfig = base,
            proposed = base.copy(lotRatioPreset = HedgeLotRatioPreset.RATIO_1_5X),
            activeBasket = activeBasket,
            otherBotMagicNumbers = setOf(20260501),
            isLiveMode = true
        )
        assertTrue(riskUp is HedgeEditValidation.ConfirmRiskIncrease)
        assertTrue((riskUp as HedgeEditValidation.ConfirmRiskIncrease).requiresLiveBiometric)

        // 5. Lowering max legs below current count is allowed with advisory note (blocks only new legs)
        val twoLegs = HedgeBotEngine.buildActiveBasket(
            base,
            listOf(
                samplePosition(1, "BUY", 0.01, 2650.0),
                samplePosition(2, "SELL", 0.01, 2647.5, origin = "BOT", magicNumber = 202602)
            ),
            15.0
        )!!
        val lowerMax = HedgeBotEngine.validateSettingEdit(base, base.copy(maxHedgeLegs = 1), twoLegs, setOf(20260501), false)
        assertFalse(lowerMax is HedgeEditValidation.Blocked)
    }

    @Test
    fun `buildActiveBasket updates leg and net basket PnL from live bid ask`() {
        val cfg = HedgeBotConfig(isEnabled = true, symbol = "XAUUSD", includeSwapsAndCommissions = true)
        val staleBuy = samplePosition(
            id = 1,
            direction = "BUY",
            lotSize = 0.01,
            entryPrice = 3595.567,
            origin = "MANUAL",
            magicNumber = 0,
            floatingPnlUsd = -0.60 // Stale Room snapshot
        )
        val staleSell = samplePosition(
            id = 2,
            direction = "SELL",
            lotSize = 0.01,
            entryPrice = 3595.621,
            origin = "BOT",
            magicNumber = 202602,
            floatingPnlUsd = 0.0 // Stale Room snapshot
        )

        val basket = HedgeBotEngine.buildActiveBasket(
            config = cfg,
            openPositions = listOf(staleBuy, staleSell),
            currentSpreadPoints = 20.0,
            bid = 3594.939,
            ask = 3595.139
        )!!

        assertEquals(-0.63, basket.legs.first { it.id == 1L }.floatingPnlUsd, 0.01)
        assertEquals(0.48, basket.legs.first { it.id == 2L }.floatingPnlUsd, 0.01)
        assertEquals(-0.15, basket.netBasketPnlUsd, 0.01)
        assertEquals("-$0.15", HedgeBotEngine.formatSignedUsd(basket.netBasketPnlUsd))
    }
}
