package com.sidecandle.app.ematrendline

import com.sidecandle.app.customstrategy.OhlcvCandle
import kotlin.math.abs

enum class EmaTrendlineExecutionMode(val label: String, val badge: String) {
    PAPER("Paper Trading", "PAPER"),
    LIVE("Live Trading", "LIVE")
}

enum class StopLossBufferMode(val label: String, val unitHint: String) {
    ATR_FRACTION("ATR Fraction", "× ATR(14)"),
    PERCENT("Percentage", "% of Price"),
    FIXED_POINTS("Fixed Points", "price points")
}

enum class TrailingStopMode(val label: String, val shortLabel: String) {
    EMA_9_20("9 / 20 EMA Trail", "EMA Trail"),
    SWING_PIVOT("15m Pivot Swing Trail", "Pivot Trail")
}

enum class EmaTrailReference(val label: String) {
    EMA_9("9 EMA"),
    EMA_20("20 EMA"),
    EMA_9_20_CROSS("9/20 EMA Cross")
}

enum class TrendBias(val label: String) {
    BULLISH("BULLISH"),
    BEARISH("BEARISH"),
    CHOP("CHOP / NO TRADE"),
    WARMING_UP("WARMING UP")
}

enum class BotExecutionStatus(val label: String) {
    STOPPED("Stopped"),
    WARMING_UP("Warming Up"),
    WAITING_FOR_SETUP("Waiting for Setup"),
    MONITORING_BREAKOUT("Monitoring Breakout"),
    PENDING_1M_CONFIRM("Pending 1m Confirm"),
    IN_TRADE("In Trade"),
    PAUSED("Paused"),
    RISK_LOCKED("Risk Locked"),
    EMERGENCY_STOPPED("Emergency Stopped")
}

data class InstrumentContractSpec(
    val symbol: String = "XAUUSD",
    val contractSize: Double = 100.0,
    val tickSize: Double = 0.01,
    val tickValueUsd: Double = 1.0,
    val leverage: Double = 100.0,
    val minLot: Double = 0.01,
    val maxLot: Double = 50.0,
    val lotStep: Double = 0.01,
    val spreadPoints: Double = 25.0,
    val feePerLotUsd: Double = 7.0
) {
    val spreadPrice: Double get() = spreadPoints * tickSize

    companion object {
        fun forSymbol(symbol: String): InstrumentContractSpec {
            val s = symbol.trim().uppercase()
            return when {
                s.contains("XAU") -> InstrumentContractSpec(
                    symbol = s, contractSize = 100.0, tickSize = 0.01, tickValueUsd = 1.0,
                    leverage = 100.0, minLot = 0.01, maxLot = 20.0, lotStep = 0.01, spreadPoints = 25.0, feePerLotUsd = 7.0
                )
                s.contains("JPY") -> InstrumentContractSpec(
                    symbol = s, contractSize = 100_000.0, tickSize = 0.001, tickValueUsd = 0.67,
                    leverage = 100.0, minLot = 0.01, maxLot = 50.0, lotStep = 0.01, spreadPoints = 15.0, feePerLotUsd = 7.0
                )
                s.contains("EUR") || s.contains("GBP") || s.contains("AUD") || s.contains("NZD") || s.contains("CAD") || s.contains("CHF") ->
                    InstrumentContractSpec(
                        symbol = s, contractSize = 100_000.0, tickSize = 0.00001, tickValueUsd = 1.0,
                        leverage = 100.0, minLot = 0.01, maxLot = 50.0, lotStep = 0.01, spreadPoints = 12.0, feePerLotUsd = 7.0
                    )
                s.contains("BTC") -> InstrumentContractSpec(
                    symbol = s, contractSize = 1.0, tickSize = 0.1, tickValueUsd = 0.1,
                    leverage = 20.0, minLot = 0.01, maxLot = 10.0, lotStep = 0.01, spreadPoints = 150.0, feePerLotUsd = 10.0
                )
                s.contains("ETH") -> InstrumentContractSpec(
                    symbol = s, contractSize = 1.0, tickSize = 0.01, tickValueUsd = 0.01,
                    leverage = 20.0, minLot = 0.01, maxLot = 50.0, lotStep = 0.01, spreadPoints = 80.0, feePerLotUsd = 5.0
                )
                s.contains("US30") || s.contains("NAS") || s.contains("SPX") -> InstrumentContractSpec(
                    symbol = s, contractSize = 1.0, tickSize = 0.1, tickValueUsd = 0.1,
                    leverage = 50.0, minLot = 0.1, maxLot = 50.0, lotStep = 0.1, spreadPoints = 20.0, feePerLotUsd = 3.0
                )
                else -> InstrumentContractSpec(symbol = s)
            }
        }
    }
}

data class EmaTrendlineConfig(
    val botName: String = BOT_NAME,
    val symbol: String = "XAUUSD",
    val primaryTimeframe: String = "15m",
    val use1mConfirmation: Boolean = false,
    val confirm1mWindowBars: Int = 5,

    // Indicator lengths
    val emaFastPeriod: Int = 9,
    val emaMidPeriod: Int = 20,
    val emaTrendPeriod: Int = 200,
    val atrPeriod: Int = 14,

    // Sideways chop filter
    val enableChopFilter: Boolean = true,
    val emaSlopeLookbackBars: Int = 5,
    val minEma200SlopeAtrRatio: Double = 0.08, // |deltaEMA200| / ATR over lookback
    val minAtrPercentOfPrice: Double = 0.02,   // ATR / close * 100
    val minDistanceFromEma200Atr: Double = 0.35,
    val enableEmaSeparationFilter: Boolean = false,
    val minEma9To20SeparationAtr: Double = 0.10,

    // Pivot & Trendline detection (non-repainting wick-to-wick)
    val pivotLength: Int = 3,
    val minTrendlineTouches: Int = 2,
    val touchToleranceAtr: Double = 0.28,
    val minPivotDistanceBars: Int = 4,
    val maxTrendlineAgeBars: Int = 120,
    val maxTrendlineSteepnessAtrPerBar: Double = 1.25,

    // Entry quality filter
    val enableCandleStrengthFilter: Boolean = true,
    val minBreakoutBodyToRange: Double = 0.45,
    val minBreakoutBodyToAtr: Double = 0.35,

    // Stop loss, take profit & R:R
    val slBufferMode: StopLossBufferMode = StopLossBufferMode.ATR_FRACTION,
    val slBufferValue: Double = 0.25,
    val minRiskRewardRatio: Double = 2.0,
    val enablePartialTakeProfit: Boolean = true,
    val partialTakeProfitPercent: Double = 50.0,

    // Breakeven & trailing stop
    val enableBreakeven: Boolean = true,
    val breakevenTriggerR: Double = 1.0,
    val estimatedCostBufferPoints: Double = 15.0,
    val trailingMode: TrailingStopMode = TrailingStopMode.EMA_9_20,
    val emaTrailReference: EmaTrailReference = EmaTrailReference.EMA_9_20_CROSS,

    // Position sizing & risk protection (strictly separate allocation % vs risk %)
    val maxEquityAllocationPercent: Double = 25.0, // 25%–30% recommended cap
    val riskPercentPerTrade: Double = 1.0,
    val maxOpenPositions: Int = 1,
    val maxDailyLossPercent: Double = 3.0,
    val maxConsecutiveLosses: Int = 3,
    val maxDailyTrades: Int = 5,

    // Execution & chart overlays
    val executionMode: EmaTrendlineExecutionMode = EmaTrendlineExecutionMode.PAPER,
    val showChartOverlay: Boolean = true,
    val showEma20Overlay: Boolean = true,
    val showEma200Overlay: Boolean = true,
    val showTrendlinesOverlay: Boolean = true,
    val showPivotsOverlay: Boolean = true,
    val showTradeLevelsOverlay: Boolean = true
) {
    companion object {
        const val BOT_ID = "ema_200_trendline_breakout"
        const val BOT_NAME = "200 EMA Trendline Breakout"
    }

    fun sanitized(): EmaTrendlineConfig = copy(
        symbol = symbol.trim().uppercase().ifBlank { "XAUUSD" },
        primaryTimeframe = "15m",
        confirm1mWindowBars = confirm1mWindowBars.coerceIn(1, 15),
        emaFastPeriod = emaFastPeriod.coerceIn(3, 50),
        emaMidPeriod = emaMidPeriod.coerceIn(5, 100),
        emaTrendPeriod = emaTrendPeriod.coerceIn(50, 400),
        atrPeriod = atrPeriod.coerceIn(5, 50),
        emaSlopeLookbackBars = emaSlopeLookbackBars.coerceIn(2, 30),
        minEma200SlopeAtrRatio = minEma200SlopeAtrRatio.coerceIn(0.0, 5.0),
        minAtrPercentOfPrice = minAtrPercentOfPrice.coerceIn(0.0, 10.0),
        minDistanceFromEma200Atr = minDistanceFromEma200Atr.coerceIn(0.0, 10.0),
        minEma9To20SeparationAtr = minEma9To20SeparationAtr.coerceIn(0.0, 5.0),
        pivotLength = pivotLength.coerceIn(2, 10),
        minTrendlineTouches = minTrendlineTouches.coerceIn(2, 5),
        touchToleranceAtr = touchToleranceAtr.coerceIn(0.05, 2.0),
        minPivotDistanceBars = minPivotDistanceBars.coerceIn(2, 40),
        maxTrendlineAgeBars = maxTrendlineAgeBars.coerceIn(15, 300),
        maxTrendlineSteepnessAtrPerBar = maxTrendlineSteepnessAtrPerBar.coerceIn(0.1, 5.0),
        minBreakoutBodyToRange = minBreakoutBodyToRange.coerceIn(0.1, 0.95),
        minBreakoutBodyToAtr = minBreakoutBodyToAtr.coerceIn(0.05, 3.0),
        slBufferValue = slBufferValue.coerceIn(0.0, 1000.0),
        minRiskRewardRatio = minRiskRewardRatio.coerceIn(1.0, 10.0),
        partialTakeProfitPercent = partialTakeProfitPercent.coerceIn(10.0, 90.0),
        breakevenTriggerR = breakevenTriggerR.coerceIn(0.5, 5.0),
        estimatedCostBufferPoints = estimatedCostBufferPoints.coerceIn(0.0, 500.0),
        maxEquityAllocationPercent = maxEquityAllocationPercent.coerceIn(1.0, 100.0),
        riskPercentPerTrade = riskPercentPerTrade.coerceIn(0.1, 10.0),
        maxOpenPositions = maxOpenPositions.coerceIn(1, 5),
        maxDailyLossPercent = maxDailyLossPercent.coerceIn(0.5, 25.0),
        maxConsecutiveLosses = maxConsecutiveLosses.coerceIn(1, 15),
        maxDailyTrades = maxDailyTrades.coerceIn(1, 50)
    )
}

data class ConfirmedPivot(
    val barIndex: Int,
    val timeEpochSec: Long,
    val price: Double,
    val isHigh: Boolean,
    val confirmedAtBarIndex: Int
)

data class TrendlineSegment(
    val id: String,
    val isResistance: Boolean, // true = descending resistance (long setup), false = ascending support (short setup)
    val anchor1BarIndex: Int,
    val anchor1TimeSec: Long,
    val anchor1Price: Double,
    val anchor2BarIndex: Int,
    val anchor2TimeSec: Long,
    val anchor2Price: Double,
    val slopePerBar: Double,
    val touchCount: Int,
    val currentProjectedPrice: Double,
    val ageBars: Int,
    val steepnessAtrPerBar: Double
) {
    fun priceAtBar(barIndex: Int): Double =
        anchor1Price + slopePerBar * (barIndex - anchor1BarIndex)

    val label: String
        get() = if (isResistance) "RES ${touchCount}T" else "SUP ${touchCount}T"
}

data class SizingResult(
    val accepted: Boolean,
    val lotSize: Double,
    val riskAmountUsd: Double,
    val notionalUsd: Double,
    val marginRequiredUsd: Double,
    val allocationPercentUsed: Double,
    val rejectReason: String? = null
)

data class BreakoutSignalCandidate(
    val setupKey: String,
    val direction: String, // "BUY" or "SELL"
    val symbol: String,
    val timeframe: String,
    val barIndex: Int,
    val barTimeMs: Long,
    val entryPrice: Double,
    val initialStopLoss: Double,
    val firstTakeProfit: Double,
    val projectedRiskReward: Double,
    val trendline: TrendlineSegment,
    val ema9: Double,
    val ema20: Double,
    val ema200: Double,
    val atr: Double,
    val reason: String,
    val sizing: SizingResult
)

data class Pending1mSetup(
    val setupKey: String,
    val direction: String,
    val breakoutLevel: Double,
    val sourceBarTimeMs: Long,
    val expiresAfterBarTimeMs: Long,
    val initialStopLoss: Double,
    val firstTakeProfit: Double,
    val projectedRiskReward: Double,
    val trendlineLabel: String,
    val barsElapsed1m: Int = 0
)

data class EmaTrendlineTrade(
    val id: String,
    val setupKey: String,
    val symbol: String,
    val timeframe: String,
    val direction: String, // "BUY" or "SELL"
    val mode: EmaTrendlineExecutionMode,
    val status: String, // "OPEN" or "CLOSED"
    val openedAtMs: Long,
    val closedAtMs: Long? = null,
    val entryPrice: Double,
    val initialLotSize: Double,
    val remainingLotSize: Double,
    val initialHardStopLoss: Double,
    val activeStopLoss: Double,
    val firstTakeProfit: Double,
    val exitPrice: Double? = null,
    val breakevenMoved: Boolean = false,
    val partialClosed: Boolean = false,
    val partialClosePrice: Double? = null,
    val partialRealizedPnlUsd: Double = 0.0,
    val realizedPnlUsd: Double = 0.0,
    val feesUsd: Double = 0.0,
    val rMultiple: Double = 0.0,
    val trailingMode: TrailingStopMode = TrailingStopMode.EMA_9_20,
    val entryReason: String = "",
    val exitReason: String = ""
) {
    val isBuy: Boolean get() = direction.equals("BUY", ignoreCase = true)
    val initialRiskDistance: Double get() = abs(entryPrice - initialHardStopLoss).coerceAtLeast(1e-9)
}

data class DecisionLogEntry(
    val timestampMs: Long,
    val barTimeMs: Long,
    val symbol: String,
    val category: String, // "SIGNAL", "REJECTED", "WAITING", "TRADE", "RISK", "SYSTEM"
    val message: String
)

data class EmaTrendlineChartSignal(
    val timeEpochSec: Long,
    val price: Double,
    val direction: String, // "BUY" or "SELL"
    val label: String
)

data class EmaTrendlineOverlaySnapshot(
    val symbol: String = "XAUUSD",
    val timeframe: String = "15m",
    val bias: TrendBias = TrendBias.WARMING_UP,
    val ema9: Double? = null,
    val ema20: Double? = null,
    val ema200: Double? = null,
    val atr: Double? = null,
    val ema200SlopeRatio: Double = 0.0,
    val ema20Series: List<Pair<Long, Double>> = emptyList(),
    val ema200Series: List<Pair<Long, Double>> = emptyList(),
    val pivots: List<ConfirmedPivot> = emptyList(),
    val activeResistance: TrendlineSegment? = null,
    val activeSupport: TrendlineSegment? = null,
    val signals: List<EmaTrendlineChartSignal> = emptyList(),
    val activeEntry: Double? = null,
    val activeStopLoss: Double? = null,
    val activeTakeProfit: Double? = null,
    val activeBreakeven: Double? = null,
    val activeIsLong: Boolean = true,
    val showEma20: Boolean = true,
    val showEma200: Boolean = true,
    val showTrendlines: Boolean = true,
    val showPivots: Boolean = true,
    val showTradeLevels: Boolean = true,
    val statusLine: String = "Waiting for candles"
)

data class DailyRiskStats(
    val dayKeyUtc: String = "",
    val realizedPnlUsd: Double = 0.0,
    val tradesTaken: Int = 0,
    val consecutiveLosses: Int = 0
)

data class EmaTrendlinePerformanceStats(
    val totalTrades: Int = 0,
    val winningTrades: Int = 0,
    val losingTrades: Int = 0,
    val winRatePercent: Double = 0.0,
    val netProfitUsd: Double = 0.0,
    val grossProfitUsd: Double = 0.0,
    val grossLossUsd: Double = 0.0,
    val profitFactor: Double = 0.0,
    val maxDrawdownUsd: Double = 0.0,
    val maxDrawdownPercent: Double = 0.0,
    val expectancyUsd: Double = 0.0,
    val avgRMultiple: Double = 0.0
)

data class BacktestParams(
    val startTimeMs: Long? = null,
    val endTimeMs: Long? = null,
    val startingEquityUsd: Double = 10_000.0,
    val spreadPoints: Double = 25.0,
    val commissionPerLotUsd: Double = 7.0,
    val slippagePoints: Double = 5.0
)

data class EmaTrendlineBacktestReport(
    val symbol: String,
    val timeframe: String,
    val datasetLabel: String,
    val barsEvaluated: Int,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startingEquityUsd: Double,
    val endingEquityUsd: Double,
    val stats: EmaTrendlinePerformanceStats,
    val equityCurve: List<Double>,
    val trades: List<EmaTrendlineTrade>,
    val rejectionSummary: Map<String, Int> = emptyMap(),
    val warnings: List<String> = emptyList(),
    val errorMessage: String? = null
)

data class EmaTrendlineIndicatorSnapshot(
    val ema9: Double = 0.0,
    val ema20: Double = 0.0,
    val ema200: Double = 0.0,
    val atr: Double = 0.0,
    val ema200SlopeAtrRatio: Double = 0.0,
    val distanceFromEma200Atr: Double = 0.0,
    val ema9To20SeparationAtr: Double = 0.0,
    val latestClose: Double = 0.0
)

data class EmaTrendlineRuntimeState(
    val config: EmaTrendlineConfig = EmaTrendlineConfig(),
    val isEnabled: Boolean = false,
    val isPaused: Boolean = false,
    val emergencyStopped: Boolean = false,
    val liveModeConfirmed: Boolean = false,
    val status: BotExecutionStatus = BotExecutionStatus.STOPPED,
    val bias: TrendBias = TrendBias.WARMING_UP,
    val statusReason: String = "Bot is stopped. Start in Paper mode to monitor 15m setups.",
    val indicators: EmaTrendlineIndicatorSnapshot? = null,
    val overlaySnapshot: EmaTrendlineOverlaySnapshot? = null,
    val pending1mSetup: Pending1mSetup? = null,
    val openTrades: List<EmaTrendlineTrade> = emptyList(),
    val closedTrades: List<EmaTrendlineTrade> = emptyList(),
    val decisionLogs: List<DecisionLogEntry> = emptyList(),
    val dailyStats: DailyRiskStats = DailyRiskStats(),
    val stats: EmaTrendlinePerformanceStats = EmaTrendlinePerformanceStats(),
    val lastProcessed15mBarMs: Long = 0L,
    val lastEvaluatedAtMs: Long = 0L,
    val candleCountLoaded: Int = 0,
    val isBacktesting: Boolean = false,
    val latestBacktest: EmaTrendlineBacktestReport? = null,
    val backtestError: String? = null
)

data class BarEvaluationResult(
    val bias: TrendBias,
    val status: BotExecutionStatus,
    val reason: String,
    val indicators: EmaTrendlineIndicatorSnapshot?,
    val confirmedPivots: List<ConfirmedPivot>,
    val activeResistance: TrendlineSegment?,
    val activeSupport: TrendlineSegment?,
    val candidate: BreakoutSignalCandidate?,
    val overlay: EmaTrendlineOverlaySnapshot,
    val pending1m: Pending1mSetup? = null
)

internal fun List<OhlcvCandle>.sortedUniqueByTime(): List<OhlcvCandle> =
    this.sortedBy { it.timestampMs }
        .distinctBy { it.timestampMs }
