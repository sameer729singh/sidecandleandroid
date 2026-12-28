package com.sidecandle.app.ui.tradeflow

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TradeExecutionFlowTest {

    @Test
    fun initialUiStateMatchesReferenceSpec() {
        val state = TradeUiState()
        assertEquals("BTCUSDT", state.symbol)
        assertEquals(TradeSide.BUY, state.side)
        assertEquals(0.10, state.volumeLots, 0.0001)
        assertEquals(2.46, state.estimatedMarginUsd, 0.001)
        assertEquals("$9,797", state.formattedHeaderBalance)
        assertEquals("$9,797.30", state.formattedFreeMargin)
        assertEquals("Slide to BUY 0.10 BTCUSDT", state.slideLabel)
        assertEquals("BUY 0.10 BTCUSDT", state.chipLabel)
        assertEquals(TradeExecutionPhase.IDLE, state.executionPhase)
    }

    @Test
    fun executionLifecycleMorphsPreventsDoubleTriggerAndCommitsMargin() {
        val vm = TradeViewModel(autoStartTicker = false)

        val first = vm.beginTradeExecution()
        assertNotNull(first)
        assertEquals(TradeExecutionPhase.MORPHING_TO_CHIP, vm.uiState.value.executionPhase)
        assertEquals(0, vm.uiState.value.selectedTab)

        // Second trigger while in-flight is rejected
        assertNull(vm.beginTradeExecution())

        vm.advanceExecutionPhase(TradeExecutionPhase.GLIDING_TO_SLOT)
        assertEquals(TradeExecutionPhase.GLIDING_TO_SLOT, vm.uiState.value.executionPhase)

        vm.advanceExecutionPhase(TradeExecutionPhase.DOCKING_INTO_CARD)
        vm.commitDockedPosition()

        val after = vm.uiState.value
        assertEquals(TradeExecutionPhase.IDLE, after.executionPhase)
        assertNull(after.pendingDockPosition)
        assertEquals(1, after.openPositions.size)
        assertEquals(9_794.54, after.headerBalanceUsd, 0.01)
        assertEquals(9_794.84, after.exnessFreeMarginUsd, 0.01)
        assertEquals("+$0.00", after.openPositions.first().formattedPnl)
        assertTrue(after.openPositions.first().isProfit)
    }

    @Test
    fun cancelPendingExecutionLeavesBalanceAndPositionsUnchanged() {
        val vm = TradeViewModel(autoStartTicker = false)
        assertNotNull(vm.beginTradeExecution())
        vm.cancelPendingExecution()
        assertEquals(TradeExecutionPhase.IDLE, vm.uiState.value.executionPhase)
        assertNull(vm.uiState.value.pendingDockPosition)
        assertTrue(vm.uiState.value.openPositions.isEmpty())
        assertEquals(9_797.00, vm.uiState.value.headerBalanceUsd, 0.001)
        assertEquals(9_797.30, vm.uiState.value.exnessFreeMarginUsd, 0.001)
    }

    @Test
    fun pnlUpdatesTransitionBetweenProfitAndLossAndFormatCleanly() {
        val vm = TradeViewModel(autoStartTicker = false)
        vm.beginTradeExecution()
        vm.commitDockedPosition()

        vm.applyPnlDeltaToOpenPositions(1.85)
        var pos = vm.uiState.value.openPositions.single()
        assertEquals("+$1.85", pos.formattedPnl)
        assertTrue(pos.isProfit)

        vm.applyPnlDeltaToOpenPositions(-3.10)
        pos = vm.uiState.value.openPositions.single()
        assertEquals("-$1.25", pos.formattedPnl)
        assertFalse(pos.isProfit)
    }

    @Test
    fun rollingNumberDirectionDetectsIncreaseAndDecreaseCorrectly() {
        assertTrue(computeRollUpward("0", "1"))
        assertFalse(computeRollUpward("1", "0"))
        assertFalse(computeRollUpward("$9,797.30", "$9,794.84"))
        assertTrue(computeRollUpward("$9,794.84", "$9,797.30"))
        assertTrue(computeRollUpward("-$1.25", "+$0.50"))
        assertFalse(computeRollUpward("+$1.85", "-$0.10"))
    }

    @Test
    fun livePnlTickerFlowEmitsBoundedTicks() = runTest {
        val vm = TradeViewModel(autoStartTicker = false, tickerIntervalMs = 1L, random = Random(42))
        val ticks = vm.livePnlTickerFlow(intervalMs = 1L).take(5).toList()
        assertEquals(5, ticks.size)
        ticks.forEach { delta ->
            assertTrue("Expected non-zero bounded delta, got $delta", kotlin.math.abs(delta) in 0.12..2.00)
        }
    }

    @Test
    fun cubicBezierArcMatchesStartAndTargetEndpoints() {
        val p0 = Offset(100f, 500f)
        val p1 = Offset(160f, 600f)
        val p2 = Offset(80f, 750f)
        val p3 = Offset(100f, 820f)
        val start = cubicBezierOffset(0f, p0, p1, p2, p3)
        val end = cubicBezierOffset(1f, p0, p1, p2, p3)
        assertEquals(p0.x, start.x, 0.001f)
        assertEquals(p0.y, start.y, 0.001f)
        assertEquals(p3.x, end.x, 0.001f)
        assertEquals(p3.y, end.y, 0.001f)
    }
}
