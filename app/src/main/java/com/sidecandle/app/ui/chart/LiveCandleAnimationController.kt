package com.sidecandle.app.ui.chart

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.sidecandle.app.marketdata.MarketCandle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp

/**
 * Full Double-precision live candle & Y-axis frame interpolator.
 * Reads occur inside Canvas DrawScope so surrounding UI performs zero recompositions per tick.
 * The frame loop runs strictly while interpolating (~160ms settle time) and sleeps when idle.
 */
@Stable
class LiveCandleAnimationState {
    var displayedOpen by mutableDoubleStateOf(0.0)
        private set
    var displayedHigh by mutableDoubleStateOf(0.0)
        private set
    var displayedLow by mutableDoubleStateOf(0.0)
        private set
    var displayedClose by mutableDoubleStateOf(0.0)
        private set
    var displayedVolume by mutableDoubleStateOf(0.0)
        private set

    /** 0f = bearish coral (#EF4444), 1f = bullish emerald (#10B981). */
    var colorBlend by mutableFloatStateOf(1f)
        private set

    var displayedBid by mutableDoubleStateOf(0.0)
        private set
    var displayedAsk by mutableDoubleStateOf(0.0)
        private set

    /** Brief 200ms pulse glow on live price pill (1f -> 0f). */
    var flashAlpha by mutableFloatStateOf(0f)
        private set
    var flashIsBull by mutableStateOf(true)
        private set

    /** Smoothly eased Y-axis scale bounds (Double precision). */
    var displayedMinP by mutableDoubleStateOf(Double.NaN)
        private set
    var displayedMaxP by mutableDoubleStateOf(Double.NaN)
        private set

    var targetOpen = 0.0
        private set
    var targetHigh = 0.0
        private set
    var targetLow = 0.0
        private set
    var targetClose = 0.0
        private set
    var targetVolume = 0.0
        private set
    var targetColorBlend = 1f
        private set
    var targetBid = 0.0
        private set
    var targetAsk = 0.0
        private set
    var targetMinP = Double.NaN
        private set
    var targetMaxP = Double.NaN
        private set

    var activeSeriesKey by mutableStateOf("")
        private set
    var activeBarOpenMs by mutableLongStateOf(-1L)
        private set
    var animationSignal by mutableIntStateOf(0)
        private set

    private var prevTickClose = 0.0

    fun syncSeriesAndCandle(
        seriesKey: String,
        candle: MarketCandle?,
        bid: Double?,
        ask: Double?
    ) {
        if (candle == null) {
            if (activeSeriesKey != seriesKey) {
                activeSeriesKey = seriesKey
                activeBarOpenMs = -1L
                displayedOpen = 0.0
                displayedHigh = 0.0
                displayedLow = 0.0
                displayedClose = 0.0
                displayedVolume = 0.0
                displayedBid = 0.0
                displayedAsk = 0.0
                displayedMinP = Double.NaN
                displayedMaxP = Double.NaN
                targetMinP = Double.NaN
                targetMaxP = Double.NaN
                prevTickClose = 0.0
            }
            return
        }

        val safeClose = candle.close
        val safeOpen = candle.open
        val safeHigh = maxOf(candle.high, safeOpen, safeClose)
        val safeLow = minOf(candle.low, safeOpen, safeClose)
        val safeVol = candle.volume.coerceAtLeast(0.0)
        val safeBid = bid?.takeIf { it.isFinite() && it > 0.0 } ?: safeClose
        val safeAsk = ask?.takeIf { it.isFinite() && it > 0.0 } ?: safeClose
        val isBull = safeClose >= safeOpen

        val isSeriesSwitch = activeSeriesKey != seriesKey
        val isNewBar = activeBarOpenMs != candle.openTimeEpochMs

        if (isSeriesSwitch) {
            activeSeriesKey = seriesKey
            activeBarOpenMs = candle.openTimeEpochMs
            displayedOpen = safeOpen
            displayedHigh = safeHigh
            displayedLow = safeLow
            displayedClose = safeClose
            displayedVolume = safeVol
            displayedBid = safeBid
            displayedAsk = safeAsk
            colorBlend = if (isBull) 1f else 0f
            targetOpen = safeOpen
            targetHigh = safeHigh
            targetLow = safeLow
            targetClose = safeClose
            targetVolume = safeVol
            targetBid = safeBid
            targetAsk = safeAsk
            targetColorBlend = colorBlend
            displayedMinP = Double.NaN
            displayedMaxP = Double.NaN
            targetMinP = Double.NaN
            targetMaxP = Double.NaN
            flashAlpha = 0f
            prevTickClose = safeClose
            return
        }

        if (isNewBar) {
            // Seamlessly spawn the new candle emerging from its open line and glide toward target close
            activeBarOpenMs = candle.openTimeEpochMs
            displayedOpen = safeOpen
            displayedHigh = safeOpen
            displayedLow = safeOpen
            displayedClose = safeOpen
            displayedVolume = 0.0
            targetOpen = safeOpen
            targetHigh = safeHigh
            targetLow = safeLow
            targetClose = safeClose
            targetVolume = safeVol
            targetBid = safeBid
            targetAsk = safeAsk
            targetColorBlend = if (isBull) 1f else 0f
            if (prevTickClose > 0.0 && abs(safeClose - prevTickClose) > 1e-12) {
                flashIsBull = safeClose >= prevTickClose
                flashAlpha = 1f
            }
            prevTickClose = safeClose
            animationSignal++
            return
        }

        // Same forming bar: batch update targets and trigger smooth ~160ms lerp
        val moved = abs(safeClose - targetClose) > 1e-12 ||
            abs(safeHigh - targetHigh) > 1e-12 ||
            abs(safeLow - targetLow) > 1e-12 ||
            abs(safeVol - targetVolume) > 1e-9 ||
            abs(safeBid - targetBid) > 1e-12 ||
            abs(safeAsk - targetAsk) > 1e-12

        if (moved) {
            if (prevTickClose > 0.0 && abs(safeClose - prevTickClose) > 1e-12) {
                flashIsBull = safeClose >= prevTickClose
                flashAlpha = 1f
            }
            prevTickClose = safeClose
            targetOpen = safeOpen
            targetHigh = safeHigh
            targetLow = safeLow
            targetClose = safeClose
            targetVolume = safeVol
            targetBid = safeBid
            targetAsk = safeAsk
            targetColorBlend = if (isBull) 1f else 0f
            animationSignal++
        }
    }

    fun updateYScaleTarget(minP: Double, maxP: Double, snapImmediately: Boolean = false) {
        if (!minP.isFinite() || !maxP.isFinite() || maxP <= minP) return
        if (snapImmediately || !displayedMinP.isFinite() || !displayedMaxP.isFinite()) {
            displayedMinP = minP
            displayedMaxP = maxP
            targetMinP = minP
            targetMaxP = maxP
            return
        }
        val relTol = ((maxP - minP) * 0.002).coerceAtLeast(1e-9)
        if (abs(minP - targetMinP) > relTol || abs(maxP - targetMaxP) > relTol) {
            targetMinP = minP
            targetMaxP = maxP
            animationSignal++
        }
    }

    fun hasPendingAnimation(): Boolean {
        val priceEps = (abs(targetClose).coerceAtLeast(1.0)) * 1e-7
        val scaleEps = if (targetMaxP.isFinite() && targetMinP.isFinite()) {
            ((targetMaxP - targetMinP) * 0.0015).coerceAtLeast(1e-8)
        } else 1.0
        val candleDirty =
            abs(displayedClose - targetClose) > priceEps ||
                abs(displayedHigh - targetHigh) > priceEps ||
                abs(displayedLow - targetLow) > priceEps ||
                abs(displayedOpen - targetOpen) > priceEps ||
                abs(displayedVolume - targetVolume) > 1e-4 ||
                abs(displayedBid - targetBid) > priceEps ||
                abs(displayedAsk - targetAsk) > priceEps ||
                abs(colorBlend - targetColorBlend) > 0.008f
        val flashDirty = flashAlpha > 0.01f
        val scaleDirty = targetMinP.isFinite() && targetMaxP.isFinite() &&
            displayedMinP.isFinite() && displayedMaxP.isFinite() &&
            (abs(displayedMinP - targetMinP) > scaleEps || abs(displayedMaxP - targetMaxP) > scaleEps)
        return candleDirty || flashDirty || scaleDirty
    }

    fun stepFrame(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0.001f, 0.064f)
        // Exponential smoothing calibrated so ~95% settles in ~160ms
        val candleFactor = (1.0 - exp((-dt * 18.0))).toDouble()
        val colorFactor = (1.0f - exp((-dt * 18.0f)))
        val scaleFactor = (1.0 - exp((-dt * 12.0))).toDouble()

        displayedOpen += (targetOpen - displayedOpen) * candleFactor
        displayedHigh += (targetHigh - displayedHigh) * candleFactor
        displayedLow += (targetLow - displayedLow) * candleFactor
        displayedClose += (targetClose - displayedClose) * candleFactor
        displayedVolume += (targetVolume - displayedVolume) * candleFactor
        displayedBid += (targetBid - displayedBid) * candleFactor
        displayedAsk += (targetAsk - displayedAsk) * candleFactor
        colorBlend += (targetColorBlend - colorBlend) * colorFactor

        if (targetMinP.isFinite() && targetMaxP.isFinite() &&
            displayedMinP.isFinite() && displayedMaxP.isFinite()
        ) {
            displayedMinP += (targetMinP - displayedMinP) * scaleFactor
            displayedMaxP += (targetMaxP - displayedMaxP) * scaleFactor
        }

        // Decay 200ms pulse glow linearly
        if (flashAlpha > 0f) {
            flashAlpha = (flashAlpha - dt / 0.20f).coerceAtLeast(0f)
        }

        if (!hasPendingAnimation()) {
            displayedOpen = targetOpen
            displayedHigh = targetHigh
            displayedLow = targetLow
            displayedClose = targetClose
            displayedVolume = targetVolume
            displayedBid = targetBid
            displayedAsk = targetAsk
            colorBlend = targetColorBlend
            flashAlpha = 0f
            if (targetMinP.isFinite() && targetMaxP.isFinite()) {
                displayedMinP = targetMinP
                displayedMaxP = targetMaxP
            }
        }
    }

    fun blendedColor(bullColor: Color, bearColor: Color): Color =
        lerp(bearColor, bullColor, colorBlend.coerceIn(0f, 1f))
}

@Composable
fun rememberLiveCandleAnimationState(
    seriesKey: String,
    latestCandle: MarketCandle?,
    bid: Double?,
    ask: Double?
): LiveCandleAnimationState {
    val state = remember { LiveCandleAnimationState() }

    LaunchedEffect(
        seriesKey,
        latestCandle?.openTimeEpochMs,
        latestCandle?.open,
        latestCandle?.high,
        latestCandle?.low,
        latestCandle?.close,
        latestCandle?.volume,
        bid,
        ask
    ) {
        state.syncSeriesAndCandle(
            seriesKey = seriesKey,
            candle = latestCandle,
            bid = bid,
            ask = ask
        )
    }

    LaunchedEffect(state.animationSignal) {
        if (!state.hasPendingAnimation()) return@LaunchedEffect
        var lastNanos = 0L
        while (state.hasPendingAnimation()) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                } else {
                    val dtSec = (frameNanos - lastNanos) / 1_000_000_000f
                    lastNanos = frameNanos
                    state.stepFrame(dtSec)
                }
            }
        }
    }

    return state
}

fun formatCompactVolume(volume: Double): String {
    if (!volume.isFinite() || volume <= 0.0) return "0"
    return when {
        volume >= 1_000_000_000.0 -> String.format(Locale.US, "%.2fB", volume / 1_000_000_000.0)
        volume >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", volume / 1_000_000.0)
        volume >= 1_000.0 -> String.format(Locale.US, "%.1fK", volume / 1_000.0)
        volume >= 10.0 -> String.format(Locale.US, "%.0f", volume)
        else -> String.format(Locale.US, "%.2f", volume)
    }
}
