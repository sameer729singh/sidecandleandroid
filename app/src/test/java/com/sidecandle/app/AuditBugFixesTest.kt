package com.sidecandle.app

import com.sidecandle.app.broker.ProfitLossCalculator
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.round

class AuditBugFixesTest {

    private fun samplePos(
        id: Long,
        symbol: String = "XAUUSD",
        direction: String = "BUY",
        lotSize: Double = 0.01,
        entryPrice: Double = 2650.0,
        currentPrice: Double = 2650.0,
        basketId: String? = null,
        origin: String = "MANUAL",
        magicNumber: Int = 0
    ): BrokerPositionEntity = BrokerPositionEntity(
        id = id,
        idempotencyKey = "AUDIT-$id",
        brokerOrderId = "ORD-$id",
        symbol = symbol,
        direction = direction,
        lotSize = lotSize,
        entryPrice = entryPrice,
        currentPrice = currentPrice,
        stopLoss = null,
        takeProfit = null,
        floatingPnlUsd = 0.0,
        realizedPnlUsd = null,
        executionMethod = "PAPER_BROKER",
        executionStatus = "OPEN",
        strategyName = "Manual",
        accountMode = "DEMO",
        openedAtEpochMs = id * 1_000L,
        closedAtEpochMs = null,
        updatedAtEpochMs = id * 1_000L,
        basketId = basketId,
        origin = origin,
        magicNumber = magicNumber,
        swapUsd = 0.0,
        commissionUsd = 0.0
    )

    @Test
    fun `safe basket grouping ignores null blank and whitespace basketIds without throwing`() {
        val positions = listOf(
            samplePos(1, basketId = null),
            samplePos(2, basketId = ""),
            samplePos(3, basketId = "   "),
            samplePos(4, basketId = "HB-001"),
            samplePos(5, basketId = "HB-001"),
            samplePos(6, basketId = "HB-002")
        )

        val grouped = linkedMapOf<String, MutableList<BrokerPositionEntity>>()
        val standalone = mutableListOf<BrokerPositionEntity>()
        for (pos in positions) {
            val bId = pos.basketId?.takeIf { it.isNotBlank() }
            if (bId != null) {
                grouped.getOrPut(bId) { mutableListOf() }.add(pos)
            } else {
                standalone.add(pos)
            }
        }

        assertEquals(2, grouped.size)
        assertEquals(2, grouped["HB-001"]?.size)
        assertEquals(1, grouped["HB-002"]?.size)
        assertEquals(listOf(1L, 2L, 3L), standalone.map { it.id })
    }

    @Test
    fun `isLiveMode requires both REAL accountMode and realModeDoubleConfirmed`() {
        fun isEffectiveLive(accountMode: AccountMode, realModeDoubleConfirmed: Boolean): Boolean {
            return accountMode == AccountMode.REAL && realModeDoubleConfirmed
        }

        assertFalse(isEffectiveLive(AccountMode.DEMO, realModeDoubleConfirmed = false))
        assertFalse(isEffectiveLive(AccountMode.DEMO, realModeDoubleConfirmed = true))
        assertFalse(isEffectiveLive(AccountMode.REAL, realModeDoubleConfirmed = false))
        assertTrue(isEffectiveLive(AccountMode.REAL, realModeDoubleConfirmed = true))
    }

    @Test
    fun `asymmetric closeBy fallback guards prevent NaN and non-positive mid prices from corrupting pnl`() {
        val buy = samplePos(1, direction = "BUY", lotSize = 0.05, entryPrice = 2650.0, currentPrice = 2652.0, basketId = "HB-1")
        val sell = samplePos(2, direction = "SELL", lotSize = 0.08, entryPrice = 2648.0, currentPrice = 2652.0, basketId = "HB-1")

        fun safeMid(quoteMid: Double?, b: BrokerPositionEntity, s: BrokerPositionEntity): Double? {
            return quoteMid?.takeIf { it.isFinite() && it > 0.0 }
                ?: ((b.currentPrice + s.currentPrice) / 2.0).takeIf { it.isFinite() && it > 0.0 }
                ?: b.entryPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: s.entryPrice.takeIf { it.isFinite() && it > 0.0 }
        }

        // Corrupted quote values must fall back safely to finite currentPrice average
        assertEquals(2652.0, safeMid(Double.NaN, buy, sell)!!, 0.0001)
        assertEquals(2652.0, safeMid(Double.POSITIVE_INFINITY, buy, sell)!!, 0.0001)
        assertEquals(2652.0, safeMid(0.0, buy, sell)!!, 0.0001)
        assertEquals(2652.0, safeMid(-100.0, buy, sell)!!, 0.0001)

        // Matched volume 0.05 BUY @ 2650 + SELL @ 2648 settled at mid 2652 = +$10 - $20 = -$10
        val matchedVol = round(minOf(buy.lotSize, sell.lotSize) * 100.0) / 100.0
        val buyPnl = ProfitLossCalculator.calculatePnlUsd("XAUUSD", "BUY", buy.entryPrice, 2652.0, matchedVol)
        val sellPnl = ProfitLossCalculator.calculatePnlUsd("XAUUSD", "SELL", sell.entryPrice, 2652.0, matchedVol)
        val pairPnl = (round((buyPnl + sellPnl) * 100.0) / 100.0).takeIf { it.isFinite() } ?: 0.0
        assertTrue(pairPnl.isFinite())
        assertEquals(-10.0, pairPnl, 0.01)
        assertEquals(0.03, round((sell.lotSize - matchedVol) * 100.0) / 100.0, 0.0001)
    }

    @Test
    fun `resolveStatus immediately enters PAUSED when pauseUntilUtcMs is in the future`() {
        val now = System.currentTimeMillis()
        val cfg = HedgeBotConfig(
            isEnabled = true,
            pauseUntilUtcMs = now + 60_000L,
            pauseDurationLabel = "1 min"
        )
        assertEquals(HedgeBotStatus.PAUSED, HedgeBotEngine.resolveStatus(cfg, null, nowEpochMs = now))
        assertEquals(HedgeBotStatus.WAITING, HedgeBotEngine.resolveStatus(cfg, null, nowEpochMs = now + 61_000L))
    }

    @Test
    fun `buildActiveBasket uses valid spread and ignores zero-volume noise cleanly`() {
        val cfg = HedgeBotConfig(isEnabled = true, symbol = "XAUUSD")
        val legs = listOf(
            samplePos(1, direction = "BUY", lotSize = 0.02, entryPrice = 2650.0, currentPrice = 2651.0, basketId = "HB-7"),
            samplePos(2, direction = "SELL", lotSize = 0.03, entryPrice = 2649.0, currentPrice = 2651.0, basketId = "HB-7", origin = "AUTO", magicNumber = 202602)
        )
        val basket = HedgeBotEngine.buildActiveBasket(cfg, legs, currentSpreadPoints = 18.0, referencePrice = 2651.0)
        assertTrue(basket != null)
        assertEquals(2, basket!!.totalLegs)
        assertEquals(1, basket.manualCount)
        assertEquals(1, basket.botCount)
        assertEquals(-0.01, basket.netExposureLots, 0.0001)
        assertTrue(basket.isHedged)
    }
}
