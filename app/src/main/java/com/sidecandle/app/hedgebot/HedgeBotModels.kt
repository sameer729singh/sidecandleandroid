package com.sidecandle.app.hedgebot

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.marketdata.ChartTimeframe
import java.util.Locale

enum class HedgeBotMode(val label: String, val defaultMaxLegs: Int, val shortLabel: String) {
    DEFENSIVE_LOCK("Defensive Lock", 0, "Defensive Lock"),
    ZONE_RECOVERY("Zone Recovery", 0, "Zone Recovery");

    companion object {
        fun fromRaw(raw: String?): HedgeBotMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ZONE_RECOVERY
    }
}

enum class HedgeTriggerUnit(val label: String, val suffix: String) {
    POINTS("Points", "pts"),
    PIPS("Pips", "pips"),
    PRICE("Price ($)", "$");

    companion object {
        fun fromRaw(raw: String?): HedgeTriggerUnit =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: POINTS
    }
}

enum class HedgeAnchorMode(val label: String) {
    LATEST_LEG("From Latest Leg"),
    LEG_1_ZONE("From Leg 1 Zone");

    companion object {
        fun fromRaw(raw: String?): HedgeAnchorMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LATEST_LEG
    }
}

enum class HedgeLotBasis(val label: String) {
    PREVIOUS_LEG("Multiply Previous Leg"),
    MANUAL_LEG_1("Multiply Manual Leg 1");

    companion object {
        fun fromRaw(raw: String?): HedgeLotBasis =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PREVIOUS_LEG
    }
}

enum class ManualOrderFilter(val label: String) {
    ANY_ON_PAIR("Any Manual Trade on Pair"),
    APP_ONLY("Only Placed From App"),
    MANUAL_SELECT("Manual Ticket Select");

    companion object {
        fun fromRaw(raw: String?): ManualOrderFilter =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ANY_ON_PAIR
    }
}

enum class HedgeLotRatioPreset(val ratio: Double, val label: String) {
    FLAT_1X(1.0, "1.0x (Flat)"),
    RATIO_1_2X(1.2, "1.2x"),
    RATIO_1_5X(1.5, "1.5x"),
    RATIO_2_0X(2.0, "2.0x"),
    CUSTOM(2.0, "Custom");

    companion object {
        fun fromRaw(raw: String?): HedgeLotRatioPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: RATIO_2_0X
    }
}

enum class HedgeAutoPauseOption(val durationMs: Long, val label: String) {
    OFF(0L, "Off"),
    MIN_1(60_000L, "1 min"),
    MIN_5(300_000L, "5 min"),
    MIN_15(900_000L, "15 min"),
    HOUR_1(3_600_000L, "1 hour");

    companion object {
        fun fromRaw(raw: String?): HedgeAutoPauseOption =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OFF
    }
}

enum class HedgeBotStatus(val badgeLabel: String) {
    OFF("OFF"),
    WAITING("WAITING FOR MANUAL ENTRY"),
    ACTIVE_MANAGING("ACTIVE & MANAGING"),
    PAUSED("PAUSED")
}

/**
 * Dedicated close-all lifecycle state machine for a hedging cycle:
 * NORMAL -> PROFIT_TARGET_REACHED -> CLOSING_ALL -> VERIFYING -> COMPLETED
 */
enum class HedgeCloseState(val badgeLabel: String) {
    NORMAL("NORMAL"),
    PROFIT_TARGET_REACHED("PROFIT TARGET REACHED"),
    CLOSING_ALL("CLOSING ALL TRADES"),
    VERIFYING("VERIFYING"),
    COMPLETED("COMPLETED");

    val isClosingOrVerifying: Boolean
        get() = this == PROFIT_TARGET_REACHED || this == CLOSING_ALL || this == VERIFYING

    companion object {
        fun fromRaw(raw: String?): HedgeCloseState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

data class HedgeCycleCompletionSummary(
    val basketId: String,
    val symbol: String,
    val closeReason: String,
    val closedLegsCount: Int,
    val targetProfitUsd: Double,
    val finalRealizedPnlUsd: Double,
    val completedAtEpochMs: Long = System.currentTimeMillis()
)

data class HedgePersistedCycleState(
    val activeClosingBasketId: String? = null,
    val activeClosingReason: String? = null,
    val closeState: HedgeCloseState = HedgeCloseState.NORMAL,
    val closeAttempts: Int = 0,
    val lastCompletedCycle: HedgeCycleCompletionSummary? = null
)

enum class BrokerAccountMarginMode(val label: String) {
    HEDGING("Hedging Mode"),
    NETTING("Netting Mode")
}

data class BrokerVolumeSpec(
    val minLot: Double = HedgeBotDefaults.MIN_LOT,
    val maxLot: Double = HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING,
    val step: Double = HedgeBotDefaults.LOT_STEP
)

object HedgeBotDefaults {
    const val BOT_KEY = "hedgebot:main"
    const val BOT_NAME = "HedgeBot"
    const val DEFAULT_MAGIC_NUMBER = 202602
    const val DEFAULT_BASKET_TP_USD = 2.0
    const val DEFAULT_LOT_MULTIPLIER = 2.0
    const val DEFAULT_MAX_RATIO_CEILING = 10.0
    const val DEFAULT_MAX_HEDGE_LEGS = 5
    const val UNLIMITED_LEGS_VALUE = 0
    const val DEFAULT_MAX_TOTAL_LOTS = 2.00
    const val DEFAULT_MAX_TOTAL_LOTS_CEILING = 50.0
    const val DEFAULT_MAX_OPEN_POSITIONS = 0 // 0 = unlimited, subject only to broker/platform limits
    const val LOT_STEP = 0.01
    const val MIN_LOT = 0.01
    val QUICK_PROFIT_TARGETS_USD = listOf(1.0, 2.0, 5.0, 10.0)
    val SUPPORTED_SYMBOLS = listOf("XAUUSD", "BTCUSDT", "ETHUSDT", "EURUSD", "GBPUSD", "USDJPY")
    val SUPPORTED_TIMEFRAMES = listOf(
        ChartTimeframe.M1,
        ChartTimeframe.M5,
        ChartTimeframe.M15,
        ChartTimeframe.M30,
        ChartTimeframe.H1,
        ChartTimeframe.H4
    )
}

data class HedgeBotConfig(
    val isEnabled: Boolean = false,
    val pauseUntilUtcMs: Long? = null,
    val pauseDurationLabel: String? = null,
    val symbol: String = "XAUUSD",
    val timeframe: String = "5m",
    val hedgeMode: HedgeBotMode = HedgeBotMode.ZONE_RECOVERY,
    val hedgeTriggerDistance: Double = 250.0,
    val triggerUnit: HedgeTriggerUnit = HedgeTriggerUnit.POINTS,
    val anchorMode: HedgeAnchorMode = HedgeAnchorMode.LATEST_LEG,
    val maxHedgeLegs: Int = HedgeBotDefaults.DEFAULT_MAX_HEDGE_LEGS,
    val basketTpUsd: Double = HedgeBotDefaults.DEFAULT_BASKET_TP_USD,
    val basketMaxLossUsd: Double = 100.0,
    val lotRatioPreset: HedgeLotRatioPreset = HedgeLotRatioPreset.RATIO_2_0X,
    val customLotRatio: Double = HedgeBotDefaults.DEFAULT_LOT_MULTIPLIER,
    val lotBasis: HedgeLotBasis = HedgeLotBasis.PREVIOUS_LEG,
    val maxTotalBasketLots: Double = HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS,
    val maxOpenPositions: Int = HedgeBotDefaults.DEFAULT_MAX_OPEN_POSITIONS,
    val maxAllowedSpreadPts: Double = 50.0,
    val autoDetectManualOrder: Boolean = true,
    val manualOrderFilter: ManualOrderFilter = ManualOrderFilter.ANY_ON_PAIR,
    val closeByOffsetting: Boolean = true,
    val includeSwapsAndCommissions: Boolean = true,
    val autoPauseAfterClose: HedgeAutoPauseOption = HedgeAutoPauseOption.OFF,
    val magicNumber: Int = HedgeBotDefaults.DEFAULT_MAGIC_NUMBER,
    val lastUpdatedEpochMs: Long = 0L
) {
    val effectiveLotRatio: Double
        get() = when (lotRatioPreset) {
            HedgeLotRatioPreset.CUSTOM -> customLotRatio.coerceIn(1.0, HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING)
            else -> lotRatioPreset.ratio
        }

    val isUnlimitedLegs: Boolean
        get() = maxHedgeLegs <= HedgeBotDefaults.UNLIMITED_LEGS_VALUE

    val effectiveMaxLegs: Int
        get() = if (maxHedgeLegs <= HedgeBotDefaults.UNLIMITED_LEGS_VALUE) {
            Int.MAX_VALUE
        } else {
            maxHedgeLegs.coerceAtLeast(2)
        }

    fun formatMaxLegsLabel(): String =
        if (isUnlimitedLegs) "∞" else effectiveMaxLegs.toString()

    fun formatTriggerLabel(): String {
        val valueStr = when (triggerUnit) {
            HedgeTriggerUnit.PRICE -> String.format(Locale.US, "%.2f", hedgeTriggerDistance)
            HedgeTriggerUnit.PIPS -> if (hedgeTriggerDistance % 1.0 == 0.0) {
                String.format(Locale.US, "%.0f", hedgeTriggerDistance)
            } else {
                String.format(Locale.US, "%.1f", hedgeTriggerDistance)
            }
            HedgeTriggerUnit.POINTS -> String.format(Locale.US, "%.0f", hedgeTriggerDistance)
        }
        return "$valueStr ${triggerUnit.suffix}"
    }
}

data class HedgeBotPreset(
    val id: String,
    val name: String,
    val config: HedgeBotConfig,
    val savedAtEpochMs: Long = System.currentTimeMillis()
)

data class HedgeTrackedLeg(
    val positionId: Long,
    val ticketId: String,
    val symbol: String,
    val direction: String,
    val lotSize: Double,
    val entryPrice: Double,
    val currentPrice: Double,
    val floatingPnlUsd: Double,
    val swapUsd: Double,
    val commissionUsd: Double,
    val openedAtEpochMs: Long,
    val parentTradeId: String,
    val originalTradeId: String,
    val groupId: String,
    val legNumber: Int,
    val origin: String,
    val magicNumber: Int
)

data class HedgeActiveBasket(
    val basketId: String,
    val symbol: String,
    val legs: List<BrokerPositionEntity>,
    val manualLeg: BrokerPositionEntity?,
    val botLegs: List<BrokerPositionEntity>,
    val buyLots: Double,
    val sellLots: Double,
    val netExposureLots: Double,
    val totalOpenLots: Double,
    val floatingPnlUsd: Double,
    val totalSwapUsd: Double,
    val totalCommissionUsd: Double,
    val netBasketPnlUsd: Double,
    val spreadPoints: Double,
    val spreadSafe: Boolean,
    val upperLockPrice: Double?,
    val lowerTriggerPrice: Double?,
    val nextTriggerPrice: Double?,
    val nextDirection: String?,
    val nextLotSize: Double,
    val tpProgressFraction: Float,
    val lossProgressFraction: Float,
    val originalLotSize: Double = manualLeg?.lotSize ?: legs.firstOrNull()?.lotSize ?: 0.0,
    val currentLegNumber: Int = legs.size,
    val totalAccountOpenPositions: Int = legs.size,
    val closedLegsRealizedPnlUsd: Double = 0.0,
    val closedLegsCount: Int = 0,
    val accountCurrency: String = "USD",
    val currencyToUsdRate: Double = 1.0,
    val remainingProfitToTargetUsd: Double = 0.0,
    val originalTradeId: String = manualLeg?.brokerOrderId ?: legs.firstOrNull()?.brokerOrderId.orEmpty(),
    val trackedLegs: List<HedgeTrackedLeg> = emptyList(),
    val currentMaxLegNumber: Int = legs.size
) {
    val groupId: String get() = basketId
    val totalLegs: Int get() = legs.size
    val manualCount: Int get() = legs.count { it.origin.equals("MANUAL", ignoreCase = true) || it.magicNumber == 0 }
    val botCount: Int get() = totalLegs - manualCount
    val isHedged: Boolean get() = buyLots > 0.0 && sellLots > 0.0
}

data class HedgeWorstCasePreview(
    val legLots: List<Double>,
    val totalWorstCaseLots: Double,
    val maxNetExposureLots: Double,
    val estimatedUnhedgedMarginUsd: Double,
    val exceedsLotCap: Boolean
)

data class HedgeBotChartLegLine(
    val ticketId: String,
    val direction: String,
    val lotSize: Double,
    val entryPrice: Double,
    val isManual: Boolean
)

data class HedgeBotChartOverlay(
    val symbol: String,
    val basketId: String?,
    val legLines: List<HedgeBotChartLegLine>,
    val nextTriggerPrice: Double?,
    val nextDirection: String?,
    val zoneHighPrice: Double?,
    val zoneLowPrice: Double?,
    val triggerLabel: String
)

data class HedgeBotRuntimeState(
    val config: HedgeBotConfig = HedgeBotConfig(),
    val presets: List<HedgeBotPreset> = emptyList(),
    val status: HedgeBotStatus = HedgeBotStatus.OFF,
    val activeBasket: HedgeActiveBasket? = null,
    val activeBaskets: List<HedgeActiveBasket> = emptyList(),
    val allTrackedLegs: List<HedgeTrackedLeg> = emptyList(),
    val unattachedOpenPositions: List<BrokerPositionEntity> = emptyList(),
    val marginMode: BrokerAccountMarginMode = BrokerAccountMarginMode.HEDGING,
    val liveModeBlockedReason: String? = null,
    val duplicateMagicWarning: String? = null,
    val lastUndoConfig: HedgeBotConfig? = null,
    val lastSettingToast: String? = null,
    val lastEventMessage: String? = null,
    val isApplyingSetting: Boolean = false,
    val chartOverlay: HedgeBotChartOverlay? = null,
    val closeState: HedgeCloseState = HedgeCloseState.NORMAL,
    val activeClosingBasketId: String? = null,
    val closeReason: String? = null,
    val closeStatusMessage: String? = null,
    val closeAttempts: Int = 0,
    val remainingOpenLegsToClose: Int = 0,
    val lastCompletedCycle: HedgeCycleCompletionSummary? = null,
    val lastProfitLogSummary: String? = null
)

sealed interface HedgeBasketDecision {
    data object None : HedgeBasketDecision
    data class OpenHedgeLeg(
        val basketId: String,
        val symbol: String,
        val direction: String,
        val lotSize: Double,
        val triggerPrice: Double,
        val reason: String,
        val legNumber: Int = 2,
        val uniqueLegId: String = "${basketId}-L${legNumber}"
    ) : HedgeBasketDecision
    data class CloseBasket(
        val basketId: String,
        val closeReason: String,
        val netPnlUsd: Double
    ) : HedgeBasketDecision
    data class Skip(val reason: String) : HedgeBasketDecision
}

sealed interface HedgeEditValidation {
    data class Allowed(
        val sanitizedConfig: HedgeBotConfig,
        val changeSummary: String,
        val advisoryNote: String? = null
    ) : HedgeEditValidation

    data class Blocked(val reason: String) : HedgeEditValidation

    data class ConfirmThresholdCrossed(
        val sanitizedConfig: HedgeBotConfig,
        val currentPnlUsd: Double,
        val isTpCross: Boolean,
        val thresholdUsd: Double,
        val message: String
    ) : HedgeEditValidation

    data class ConfirmRiskIncrease(
        val sanitizedConfig: HedgeBotConfig,
        val previousWorstCaseLots: Double,
        val newWorstCaseLots: Double,
        val requiresLiveBiometric: Boolean,
        val message: String
    ) : HedgeEditValidation
}
