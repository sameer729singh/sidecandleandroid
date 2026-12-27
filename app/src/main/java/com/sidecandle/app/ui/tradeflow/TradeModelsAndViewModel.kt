package com.sidecandle.app.ui.tradeflow

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Execution lifecycle for the slider-to-position liquid-glass docking choreography.
 */
enum class TradeExecutionPhase {
    /** Slider is idle and ready for drag gestures. */
    IDLE,

    /** 0ms–220ms: Pill contracts into a compact frosted emerald glass chip with animated checkmark. */
    MORPHING_TO_CHIP,

    /** 220ms–580ms: Detached glass chip glides along a cubic-bezier arc toward the Open list top slot. */
    GLIDING_TO_SLOT,

    /** 580ms–820ms: Chip expands and settles into the full-width white LivePositionCard. */
    DOCKING_INTO_CARD
}

enum class TradeSide(val label: String) {
    BUY("BUY"),
    SELL("SELL")
}

@Immutable
data class LivePosition(
    val id: String = UUID.randomUUID().toString(),
    val symbol: String,
    val side: TradeSide,
    val volumeLots: Double,
    val entryPrice: Double,
    val marginUsedUsd: Double,
    val pnlUsd: Double = 0.0,
    val openedAtMs: Long = System.currentTimeMillis()
) {
    val formattedVolume: String
        get() = formatLots(volumeLots)

    val formattedEntryPrice: String
        get() = formatCurrency(entryPrice, showDecimals = true)

    val formattedPnl: String
        get() = formatSignedCurrency(pnlUsd)

    val isProfit: Boolean
        get() = pnlUsd >= 0.0
}

@Immutable
data class TradeUiState(
    val symbol: String = "BTCUSDT",
    val baseAsset: String = "BTC",
    val side: TradeSide = TradeSide.BUY,
    val volumeLots: Double = 0.10,
    val marketPrice: Double = 97_973.00,
    val estimatedMarginUsd: Double = 2.46,
    val headerBalanceUsd: Double = 9_797.00,
    val exnessFreeMarginUsd: Double = 9_797.30,
    val autoProtectHedgeBot: Boolean = false,
    val isLiveConnected: Boolean = true,
    val accountLabel: String = "Exness Account",
    val accountSubtitle: String = "EXNESS LIVE · WS Live",
    val selectedTab: Int = 0, // 0 = Open, 1 = Pending
    val openPositions: List<LivePosition> = emptyList(),
    val pendingCount: Int = 0,
    val executionPhase: TradeExecutionPhase = TradeExecutionPhase.IDLE,
    val pendingDockPosition: LivePosition? = null,
    val isStopLossExpanded: Boolean = false,
    val stopLossInput: String = "",
    val takeProfitInput: String = ""
) {
    val lotPresets: List<Double>
        get() = listOf(0.01, 0.05, 0.10, 0.50, 1.00)

    val formattedVolume: String
        get() = formatLots(volumeLots)

    val formattedMargin: String
        get() = formatCurrency(estimatedMarginUsd, showDecimals = true)

    val formattedHeaderBalance: String
        get() = formatCurrency(headerBalanceUsd, showDecimals = false)

    val formattedFreeMargin: String
        get() = formatCurrency(exnessFreeMarginUsd, showDecimals = true)

    val slideLabel: String
        get() = "Slide to ${side.label} $formattedVolume $symbol"

    val chipLabel: String
        get() = "${side.label} $formattedVolume $symbol"
}

/**
 * Formatting helpers producing stable, locale-independent strings suited for tabular odometer rolls.
 */
fun formatLots(lots: Double): String =
    String.format(Locale.US, "%.2f", lots.coerceAtLeast(0.01))

fun formatCurrency(amount: Double, showDecimals: Boolean = true): String {
    val pattern = if (showDecimals) "#,##0.00" else "#,##0"
    val formatter = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US))
    val sign = if (amount < -0.004) "-" else ""
    return "$sign$${formatter.format(abs(amount))}"
}

fun formatSignedCurrency(amount: Double): String {
    val formatter = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
    val rounded = (amount * 100.0).roundToInt() / 100.0
    val sign = if (rounded < 0.0) "-" else "+"
    return "$sign$${formatter.format(abs(rounded))}"
}

/**
 * Deterministic margin estimate scaled linearly from the reference 0.10 BTCUSDT -> $2.46 margin.
 */
fun estimateMarginFor(symbol: String, volumeLots: Double, price: Double): Double {
    val upper = symbol.uppercase(Locale.US)
    val leverage = when {
        upper.startsWith("BTC") || upper.startsWith("ETH") -> 3_982.64 // matches $2.46 at 0.10 lot @ $97,973
        upper.startsWith("XAU") -> 500.0
        else -> 1_000.0
    }
    val contractSize = when {
        upper.startsWith("XAU") -> 100.0
        upper.startsWith("BTC") || upper.startsWith("ETH") -> 1.0
        else -> 100_000.0
    }
    val raw = (volumeLots * contractSize * price) / leverage
    return ((raw * 100.0).roundToInt() / 100.0).coerceAtLeast(0.01)
}

/**
 * Production ViewModel driving the liquid-glass trade execution flow and simulated live P&L ticker.
 *
 * All coroutines are scoped to [viewModelScope] and cleanly cancellable on lifecycle teardown.
 */
class TradeViewModel(
    initialState: TradeUiState = TradeUiState(),
    private val autoStartTicker: Boolean = true,
    private val tickerIntervalMs: Long = 1_100L,
    private val random: Random = Random.Default
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState)
    val uiState: StateFlow<TradeUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null

    init {
        if (autoStartTicker) {
            startLivePnlTicker()
        }
    }

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index.coerceIn(0, 1)) }
    }

    fun toggleHedgeBot(enabled: Boolean) {
        _uiState.update { it.copy(autoProtectHedgeBot = enabled) }
    }

    fun toggleStopLossExpanded() {
        _uiState.update { it.copy(isStopLossExpanded = !it.isStopLossExpanded) }
    }

    fun updateStopLoss(value: String) {
        _uiState.update { it.copy(stopLossInput = value) }
    }

    fun updateTakeProfit(value: String) {
        _uiState.update { it.copy(takeProfitInput = value) }
    }

    fun setVolume(lots: Double) {
        val clamped = ((lots.coerceIn(0.01, 100.0)) * 100.0).roundToInt() / 100.0
        _uiState.update { st ->
            st.copy(
                volumeLots = clamped,
                estimatedMarginUsd = estimateMarginFor(st.symbol, clamped, st.marketPrice)
            )
        }
    }

    fun stepVolume(delta: Double) {
        setVolume(_uiState.value.volumeLots + delta)
    }

    fun selectSymbol(symbol: String) {
        val upper = symbol.trim().uppercase(Locale.US)
        val (base, price) = when {
            upper.startsWith("ETH") -> "ETH" to 3_482.50
            upper.startsWith("XAU") -> "XAU" to 2_654.20
            else -> "BTC" to 97_973.00
        }
        _uiState.update { st ->
            st.copy(
                symbol = upper,
                baseAsset = base,
                marketPrice = price,
                estimatedMarginUsd = estimateMarginFor(upper, st.volumeLots, price)
            )
        }
    }

    fun setSide(side: TradeSide) {
        _uiState.update { it.copy(side = side) }
    }

    /**
     * Begins the execution choreography at >= 85% drag confirmation:
     * 1. Creates the new [LivePosition] snapshot (without yet inserting it into [TradeUiState.openPositions]).
     * 2. Immediately switches to Open tab and transitions phase to [TradeExecutionPhase.MORPHING_TO_CHIP].
     *
     * @return the created [LivePosition] if accepted, or null if an execution is already animating.
     */
    fun beginTradeExecution(): LivePosition? {
        val current = _uiState.value
        if (current.executionPhase != TradeExecutionPhase.IDLE) return null
        if (current.exnessFreeMarginUsd < current.estimatedMarginUsd) return null

        val position = LivePosition(
            symbol = current.symbol,
            side = current.side,
            volumeLots = current.volumeLots,
            entryPrice = current.marketPrice,
            marginUsedUsd = current.estimatedMarginUsd,
            pnlUsd = 0.0
        )
        _uiState.update {
            it.copy(
                selectedTab = 0,
                executionPhase = TradeExecutionPhase.MORPHING_TO_CHIP,
                pendingDockPosition = position
            )
        }
        return position
    }

    fun advanceExecutionPhase(phase: TradeExecutionPhase) {
        _uiState.update { it.copy(executionPhase = phase) }
    }

    /**
     * Atomically commits the docked position into [TradeUiState.openPositions], rolls balance &
     * Exness free margin down by the used margin, and returns the slider to [TradeExecutionPhase.IDLE].
     */
    fun commitDockedPosition() {
        _uiState.update { st ->
            val docked = st.pendingDockPosition ?: return@update st.copy(
                executionPhase = TradeExecutionPhase.IDLE
            )
            val updatedHeader = (st.headerBalanceUsd - docked.marginUsedUsd).coerceAtLeast(0.0)
            val updatedFree = (st.exnessFreeMarginUsd - docked.marginUsedUsd).coerceAtLeast(0.0)
            st.copy(
                headerBalanceUsd = updatedHeader,
                exnessFreeMarginUsd = updatedFree,
                openPositions = listOf(docked) + st.openPositions,
                pendingDockPosition = null,
                executionPhase = TradeExecutionPhase.IDLE
            )
        }
        if (tickerJob == null || tickerJob?.isActive != true) {
            if (autoStartTicker) startLivePnlTicker()
        }
    }

    /** Cancels an in-flight visual choreography safely (e.g. on configuration change or disposal). */
    fun cancelPendingExecution() {
        _uiState.update { st ->
            if (st.executionPhase == TradeExecutionPhase.IDLE) st
            else st.copy(executionPhase = TradeExecutionPhase.IDLE, pendingDockPosition = null)
        }
    }

    /**
     * Cold Flow emitting realistic live P&L deltas for testing and real-time rolling odometer updates.
     */
    fun livePnlTickerFlow(intervalMs: Long = tickerIntervalMs): Flow<Double> = flow {
        while (true) {
            delay(intervalMs)
            // Biased slightly toward smooth ±$0.12 .. ±$1.95 moves so profit/loss color flips stay readable
            val magnitude = 0.12 + random.nextDouble() * 1.83
            val signedDelta = if (random.nextBoolean()) magnitude else -magnitude
            emit(((signedDelta * 100.0).roundToInt()) / 100.0)
        }
    }

    fun startLivePnlTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            livePnlTickerFlow(tickerIntervalMs).collect { delta ->
                if (!isActive) return@collect
                applyPnlDeltaToOpenPositions(delta)
            }
        }
    }

    fun stopLivePnlTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    /** Applies a tick delta directly (also used deterministically by unit tests). */
    fun applyPnlDeltaToOpenPositions(baseDelta: Double) {
        _uiState.update { st ->
            if (st.openPositions.isEmpty()) return@update st
            val updated = st.openPositions.mapIndexed { index, pos ->
                // Vary per-row sign/scale slightly so multiple positions tick organically
                val factor = if (index % 2 == 0) 1.0 else -0.65
                val step = baseDelta * factor * (pos.volumeLots / 0.10).coerceIn(0.25, 4.0)
                val nextPnl = ((pos.pnlUsd + step) * 100.0).roundToInt() / 100.0
                pos.copy(pnlUsd = nextPnl.coerceIn(-99.99, 99.99))
            }
            st.copy(openPositions = updated)
        }
    }

    fun closePosition(positionId: String) {
        _uiState.update { st ->
            val target = st.openPositions.firstOrNull { it.id == positionId } ?: return@update st
            st.copy(
                openPositions = st.openPositions.filterNot { it.id == positionId },
                headerBalanceUsd = (st.headerBalanceUsd + target.marginUsedUsd + target.pnlUsd).coerceAtLeast(0.0),
                exnessFreeMarginUsd = (st.exnessFreeMarginUsd + target.marginUsedUsd + target.pnlUsd).coerceAtLeast(0.0)
            )
        }
    }

    fun refreshMockBalance() {
        _uiState.update { st ->
            val totalPnl = st.openPositions.sumOf { it.pnlUsd }
            val usedMargin = st.openPositions.sumOf { it.marginUsedUsd }
            st.copy(
                exnessFreeMarginUsd = (9_797.30 - usedMargin + totalPnl).coerceAtLeast(0.0)
            )
        }
    }

    override fun onCleared() {
        stopLivePnlTicker()
        super.onCleared()
    }
}
