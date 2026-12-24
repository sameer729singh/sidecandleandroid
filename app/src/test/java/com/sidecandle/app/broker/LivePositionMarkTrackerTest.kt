package com.sidecandle.app.broker

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.exnessapi.ExnessQuote
import com.sidecandle.app.marketdata.LiveQuoteTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePositionMarkTrackerTest {

    @Test
    fun xauusdBuyAndSellHedgeBotManualEntryUseBidAndAskWith100OzContractSize() {
        var now = 10_000L
        val tracker = LivePositionMarkTracker(persistThrottleMs = 2_500L, clockMs = { now })

        val buyHedgePos = BrokerPositionEntity(
            id = 1L,
            brokerOrderId = "EX-100",
            idempotencyKey = "idem-1",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.01,
            entryPrice = 3616.03,
            currentPrice = 3616.03,
            floatingPnlUsd = 0.0,
            strategyName = "HedgeBot Manual Entry",
            executionMethod = BrokerExecutionMode.EXNESS_API.name,
            accountMode = "DEMO",
            executionStatus = "OPEN",
            basketId = "HB-1001",
            origin = "MANUAL",
            magicNumber = 0,
            updatedAtEpochMs = now
        )
        val sellPos = buyHedgePos.copy(
            id = 2L,
            brokerOrderId = "EX-101",
            idempotencyKey = "idem-2",
            direction = "SELL",
            entryPrice = 3616.03,
            strategyName = "Manual Trade",
            basketId = null
        )

        tracker.syncBasePositions(listOf(buyHedgePos, sellPos))

        // First tick: BUY moves up $2.50 on Bid -> +$2.50; SELL uses Ask (3619.03) -> -$3.00
        now += 100L
        val firstDue = tracker.applyLiveQuotes(
            exnessQuoteProvider = { null },
            chartTickProvider = {
                LiveQuoteTick(
                    symbol = "XAUUSD",
                    bid = 3618.53,
                    ask = 3619.03,
                    lastPrice = 3618.78,
                    timestampEpochMs = now,
                    providerId = "chart"
                )
            }
        )
        // Both persist on first mark
        assertEquals(2, firstDue.size)

        val liveAfter1 = tracker.livePositions.value.associateBy { it.id }
        val buy1 = liveAfter1[1L]!!
        val sell1 = liveAfter1[2L]!!
        assertEquals(3618.53, buy1.currentPrice, 0.0001)
        assertEquals(2.50, buy1.floatingPnlUsd, 0.001)
        assertEquals(3619.03, sell1.currentPrice, 0.0001)
        assertEquals(-3.00, sell1.floatingPnlUsd, 0.001)

        // Second tick within throttle window: UI updates instantaneously, DB write is throttled
        now += 500L
        val secondDue = tracker.applyLiveQuotes(
            exnessQuoteProvider = {
                ExnessQuote(
                    instrument = "XAUUSDm",
                    bid = "3614.03",
                    ask = "3614.23",
                    spreadPoints = "20",
                    timestampMs = now
                )
            },
            chartTickProvider = {
                LiveQuoteTick(
                    symbol = "XAUUSD",
                    bid = 3699.00, // Ignored because Exness quote takes priority!
                    ask = 3699.50,
                    lastPrice = 3699.25,
                    timestampEpochMs = now,
                    providerId = "chart"
                )
            }
        )
        assertTrue(secondDue.isEmpty())
        val liveAfter2 = tracker.livePositions.value.associateBy { it.id }
        assertEquals(3614.03, liveAfter2[1L]!!.currentPrice, 0.0001)
        assertEquals(-2.00, liveAfter2[1L]!!.floatingPnlUsd, 0.001)
        assertEquals(3614.23, liveAfter2[2L]!!.currentPrice, 0.0001)
        assertEquals(1.80, liveAfter2[2L]!!.floatingPnlUsd, 0.001)

        // Third tick after throttle window expires: persists to DB
        now += 3_000L
        val thirdDue = tracker.applyLiveQuotes(
            exnessQuoteProvider = {
                ExnessQuote(
                    instrument = "XAUUSDm",
                    bid = "3620.03",
                    ask = "3620.23",
                    spreadPoints = "20",
                    timestampMs = now
                )
            },
            chartTickProvider = { null }
        )
        assertEquals(2, thirdDue.size)
        val liveAfter3 = tracker.livePositions.value.associateBy { it.id }
        assertEquals(4.00, liveAfter3[1L]!!.floatingPnlUsd, 0.001)
        assertEquals(-4.20, liveAfter3[2L]!!.floatingPnlUsd, 0.001)
    }

    @Test
    fun syncBasePositionsPreservesFresherLiveMarkAndApplyLiveEquityUpdatesTotals() {
        var now = 20_000L
        val tracker = LivePositionMarkTracker(persistThrottleMs = 2_500L, clockMs = { now })

        val initial = BrokerPositionEntity(
            id = 7L,
            brokerOrderId = "EX-700",
            idempotencyKey = "idem-7",
            symbol = "XAUUSD",
            direction = "BUY",
            lotSize = 0.02,
            entryPrice = 3600.00,
            currentPrice = 3600.00,
            floatingPnlUsd = 0.0,
            strategyName = "HedgeBot Manual Entry",
            executionMethod = BrokerExecutionMode.EXNESS_API.name,
            accountMode = "DEMO",
            executionStatus = "OPEN",
            basketId = "HB-700",
            updatedAtEpochMs = now
        )
        tracker.syncBasePositions(listOf(initial))

        now += 200L
        tracker.applyLiveQuotes(
            exnessQuoteProvider = {
                ExnessQuote("XAUUSD", "3605.00", "3605.20", "20", now)
            },
            chartTickProvider = { null }
        )
        // Room emits stale row with older timestamp -> live mark is preserved
        val synced = tracker.syncBasePositions(listOf(initial.copy(stopLoss = 3590.0)))
        assertEquals(3605.00, synced.first().currentPrice, 0.0001)
        assertEquals(10.00, synced.first().floatingPnlUsd, 0.001)
        assertEquals(3590.0, synced.first().stopLoss!!, 0.001)

        // Account equity & free margin track live floating P&L accurately
        val baseAccount = BrokerAccountSnapshot(
            accountId = "EX-1",
            balance = 1_000.0,
            equity = 1_000.0,
            usedMargin = 100.0,
            freeMargin = 900.0,
            connected = true
        )
        val liveAccount = tracker.applyLiveEquity(baseAccount, synced)
        assertEquals(10.00, liveAccount.floatingPnlUsd, 0.001)
        assertEquals(1_010.00, liveAccount.equity, 0.001)
        assertEquals(910.00, liveAccount.freeMargin, 0.001)
        assertEquals(1_010.0, liveAccount.marginLevel!!, 0.01)
    }

    @Test
    fun otherSupportedSymbolsComputeExpectedFloatingPnl() {
        val eurBuy = BrokerPositionEntity(
            id = 10L,
            brokerOrderId = "EX-10",
            idempotencyKey = "k-10",
            symbol = "EURUSD",
            direction = "BUY",
            lotSize = 0.10,
            entryPrice = 1.10000,
            currentPrice = 1.10000,
            strategyName = "Manual Trade",
            executionMethod = BrokerExecutionMode.EXNESS_API.name,
            accountMode = "DEMO",
            executionStatus = "OPEN"
        )
        val markedEur = LivePositionMarkTracker.markPosition(eurBuy, bid = 1.10100, ask = 1.10110)
        assertEquals(1.10100, markedEur.currentPrice, 0.000001)
        assertEquals(10.00, markedEur.floatingPnlUsd, 0.01)

        val btcSell = eurBuy.copy(
            id = 11L,
            symbol = "BTCUSD",
            direction = "SELL",
            lotSize = 0.50,
            entryPrice = 95_000.0,
            currentPrice = 95_000.0
        )
        val markedBtc = LivePositionMarkTracker.markPosition(btcSell, bid = 94_800.0, ask = 94_900.0)
        assertEquals(94_900.0, markedBtc.currentPrice, 0.01)
        assertEquals(50.00, markedBtc.floatingPnlUsd, 0.01)
    }
}
