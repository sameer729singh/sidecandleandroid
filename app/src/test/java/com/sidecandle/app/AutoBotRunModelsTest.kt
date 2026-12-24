package com.sidecandle.app

import com.sidecandle.app.autobotrun.AutoBotRunKeys
import com.sidecandle.app.autobotrun.AutoBotRunMapper
import com.sidecandle.app.autobotrun.AutoBotRunStatus
import com.sidecandle.app.autobotrun.BotPauseRecord
import com.sidecandle.app.autobotrun.formatCountdownMmSs
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoBotRunModelsTest {

    @Test
    fun formatCountdownMmSs_formatsAndClampsCleanly() {
        assertEquals("01:00", formatCountdownMmSs(60_000L))
        assertEquals("00:54", formatCountdownMmSs(53_400L))
        assertEquals("59:59", formatCountdownMmSs(3_599_000L))
        assertEquals("00:00", formatCountdownMmSs(0L))
        assertEquals("00:00", formatCountdownMmSs(-1_500L))
    }

    @Test
    fun buildUnifiedList_groupsStatusAndRespectsPauseTimers() {
        val now = 1_700_000_000_000L
        val customRunning = CustomStrategyEntity(
            id = 1L,
            name = "HeikinAshiScalper",
            instrumentsCsv = "XAUUSD",
            timeframe = "5m",
            code = "pass",
            isEnabled = true,
            isPaused = false,
            lotSize = 0.01
        )
        val customPausedByTimer = CustomStrategyEntity(
            id = 2L,
            name = "PrevDay SignalEA",
            instrumentsCsv = "BTCUSDT",
            timeframe = "15m",
            code = "pass",
            isEnabled = true,
            isPaused = true,
            lotSize = 0.02
        )
        val builtInOff = StrategyEntity(
            id = 10L,
            name = "RSI 14 Oversold",
            symbol = "ETHUSDT",
            timeframe = "5m",
            logicOperator = "AND",
            buyConditions = "",
            sellConditions = "",
            lotSize = 0.05,
            stopLossPoints = 100.0,
            takeProfitPoints = 200.0,
            directionPermission = "BOTH",
            isEnabled = false
        )
        val pauseTimers = mapOf(
            AutoBotRunKeys.custom(2L) to BotPauseRecord(
                pauseUntilUtcMs = now + 54_000L,
                durationLabel = "1m",
                pausedAtUtcMs = now - 6_000L
            )
        )

        val list = AutoBotRunMapper.buildUnifiedList(
            customStrategies = listOf(customPausedByTimer, customRunning),
            builtInStrategies = listOf(builtInOff),
            emaTrendlineState = EmaTrendlineRuntimeState(isEnabled = false),
            pauseTimers = pauseTimers,
            paperTrades = emptyList(),
            closedBrokerPositions = emptyList(),
            nowEpochMs = now
        )

        assertEquals(4, list.size)
        assertEquals("HeikinAshiScalper", list[0].name)
        assertEquals(AutoBotRunStatus.RUNNING, list[0].status)
        assertEquals("PrevDay SignalEA", list[1].name)
        assertEquals(AutoBotRunStatus.PAUSED, list[1].status)
        assertEquals(now + 54_000L, list[1].pauseUntilUtcMs)
        assertEquals(AutoBotRunStatus.OFF, list[2].status)
        assertEquals(AutoBotRunStatus.OFF, list[3].status)
    }
}
