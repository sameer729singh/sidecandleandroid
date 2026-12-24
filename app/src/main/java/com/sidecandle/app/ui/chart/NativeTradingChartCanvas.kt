package com.sidecandle.app.ui.chart

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.sidecandle.app.ui.components.MotionTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.SourceCodeProFontFamily
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.customstrategy.StrategyBacktester
import com.sidecandle.app.data.prefs.ChartWorkspacePreferences
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.ChartDrawingEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.ematrendline.EmaTrendlineOverlaySnapshot
import com.sidecandle.app.ematrendline.TrendBias
import com.sidecandle.app.ematrendline.TrendlineSegment
import com.sidecandle.app.marketdata.ChartDrawingType
import com.sidecandle.app.marketdata.ChartIndicatorEngine
import com.sidecandle.app.marketdata.ChartSignalMarker
import com.sidecandle.app.marketdata.ChartStyle
import com.sidecandle.app.marketdata.IndicatorPoint
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.marketdata.MarketCandleTransforms
import com.sidecandle.app.marketdata.MarketDataSnapshot
import com.sidecandle.app.marketdata.MarketDataValidator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Deep Obsidian & Light-Mode adaptive tokens (legacy fallbacks kept for non-composable helpers)
private val ChartBg = Color(0xFF0B0E14)
private val AxisPaneBg = Color(0xFF0E131B)
private val GridLineColor = Color(0xFF1A2230)
private val VerticalGridColor = Color(0xFF131923)
private val AxisBorderColor = Color(0x14FFFFFF)
private val BullColor = Color(0xFF10B981)
private val BearColor = Color(0xFFEF4444)
private val Ema9Color = Color(0xFF7BD0FF)
private val Ema21Color = Color(0xFFF59E0B)
private val Ema50Color = Color(0xFFA78BFA)
private val Ema200Color = Color(0xFFFF8A9B)
private val SmaColor = Color(0xFF43ED9E)
private val VwapColor = Color(0xFFE879F9)
private val BbColor = Color(0x998B98AB)
private val CrosshairColor = Color(0xFF7BD0FF)
private val BidLineColor = Color(0xFF10B981)
private val AskLineColor = Color(0xFFEF4444)
private val ClosedMarkerColor = Color(0xFFF59E0B)
private val BotBuyEntryColor = Color(0xFF38BDF8)
private val BotSellEntryColor = Color(0xFFF472B6)
private val BotProtectedSlColor = Color(0xFFFBBF24)

/**
 * 100% Native Jetpack Compose 60fps Interactive Trading Chart styled with the Forest-Obsidian system.
 */
@Composable
fun NativeTradingChartCanvas(
    market: MarketDataSnapshot,
    prefs: ChartWorkspacePreferences,
    drawings: List<ChartDrawingEntity>,
    openPositions: List<BrokerPositionEntity>,
    closedPositions: List<BrokerPositionEntity>,
    signalMarkers: List<ChartSignalMarker>,
    fitContentTrigger: Int,
    modifier: Modifier = Modifier,
    openBotTrades: List<PaperTradeEntity> = emptyList(),
    closedBotTrades: List<PaperTradeEntity> = emptyList(),
    emaTrendlineOverlay: EmaTrendlineOverlaySnapshot? = null,
    hedgeBotOverlay: com.sidecandle.app.hedgebot.HedgeBotChartOverlay? = null
) {
    val palette = SideCandleTheme.palette
    val chartBg = if (palette.isDark) ChartBg else Color(0xFFFFFFFF)
    val axisPaneBg = if (palette.isDark) AxisPaneBg else Color(0xFFF8FAFC)
    val gridLineColor = if (palette.isDark) GridLineColor else Color(0xFFE2E8F0)
    val verticalGridColor = if (palette.isDark) VerticalGridColor else Color(0xFFF1F5F9)
    val axisBorderColor = if (palette.isDark) AxisBorderColor else Color(0xFFE2E8F0)
    val rawCandles = market.candles
    val chartStyle = remember(prefs.chartStyle) { ChartStyle.fromRaw(prefs.chartStyle) }
    val isHeikinAshi = chartStyle == ChartStyle.HEIKIN_ASHI
    val candles = remember(rawCandles, isHeikinAshi) {
        if (isHeikinAshi) MarketCandleTransforms.toHeikinAshi(rawCandles) else rawCandles
    }
    val precision = market.pricePrecision.coerceIn(0, 5)

    val indicators = remember(
        rawCandles,
        prefs.smaPeriod,
        prefs.rsiPeriod,
        prefs.bollingerPeriod,
        prefs.atrPeriod
    ) {
        if (rawCandles.isEmpty()) null
        else ChartIndicatorEngine.computeAll(
            candles = rawCandles,
            smaPeriod = prefs.smaPeriod,
            rsiPeriod = prefs.rsiPeriod,
            bollingerPeriod = prefs.bollingerPeriod,
            atrPeriod = prefs.atrPeriod
        )
    }

    val activeDrawings = remember(drawings, market.symbol) {
        drawings.filter { it.isVisible && it.symbol.equals(market.symbol, ignoreCase = true) }
    }
    val preparedDrawings = remember(activeDrawings) {
        activeDrawings.map { d ->
            val color = runCatching { Color(android.graphics.Color.parseColor(d.colorHex)) }.getOrDefault(Ema9Color)
            val fibs = if (d.drawingType == ChartDrawingType.FIB_RETRACEMENT.name && d.endPrice != null) {
                ChartIndicatorEngine.computeFibonacciLevels(d.startPrice, d.endPrice)
            } else {
                emptyList()
            }
            PreparedDrawing(d, color, fibs)
        }
    }
    val bollingerUpperPoints = remember(indicators) {
        indicators?.bollinger?.map { IndicatorPoint(it.timeEpochSec, it.upper) }.orEmpty()
    }
    val bollingerLowerPoints = remember(indicators) {
        indicators?.bollinger?.map { IndicatorPoint(it.timeEpochSec, it.lower) }.orEmpty()
    }
    val drawRes = remember { ChartDrawResources() }
    val activeOpenPositions = remember(openPositions, market.symbol) {
        openPositions.filter { InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol) }
    }
    val activeOpenBotTrades = remember(openBotTrades, market.symbol) {
        openBotTrades.filter {
            it.status.equals("OPEN", ignoreCase = true) &&
                InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol)
        }
    }
    val activeMarkers = remember(signalMarkers, closedPositions, closedBotTrades, candles, market.symbol, market.timeframe.code) {
        val out = mutableListOf<ChartSignalMarker>()
        signalMarkers
            .filter { InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol) && it.timeframeCode == market.timeframe.code }
            .forEach { out += it }
        if (candles.isNotEmpty()) {
            val firstSec = candles.first().openTimeEpochSec
            closedPositions
                .filter { InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol) && it.closedAtEpochMs != null }
                .take(15)
                .forEach { pos ->
                    val closeSec = (pos.closedAtEpochMs ?: 0L) / 1000L
                    if (closeSec >= firstSec) {
                        val nearest = candles.minByOrNull { abs(it.openTimeEpochSec - closeSec) }
                        if (nearest != null) {
                            val pnl = pos.realizedPnlUsd ?: 0.0
                            val pnlTag = if (pnl >= 0) {
                                "+$${String.format(Locale.US, "%.2f", pnl)}"
                            } else {
                                "-$${String.format(Locale.US, "%.2f", -pnl)}"
                            }
                            out += ChartSignalMarker(
                                id = "CLOSED-${pos.id}",
                                symbol = pos.symbol,
                                timeframeCode = market.timeframe.code,
                                candleTimeEpochSec = nearest.openTimeEpochSec,
                                direction = "CLOSED",
                                price = pos.exitPrice ?: nearest.close,
                                label = "CLOSED $pnlTag",
                                strategyName = pos.strategyName,
                                isConfirmedClose = true
                            )
                        }
                    }
                }
            closedBotTrades
                .filter {
                    it.status.equals("CLOSED", ignoreCase = true) &&
                        InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol) &&
                        it.closedAtEpochMs != null
                }
                .take(15)
                .forEach { trade ->
                    val closeSec = (trade.closedAtEpochMs ?: 0L) / 1000L
                    if (closeSec >= firstSec) {
                        val nearest = candles.minByOrNull { abs(it.openTimeEpochSec - closeSec) }
                        if (nearest != null) {
                            val pnl = trade.profitLossUsd ?: 0.0
                            val pnlTag = if (pnl >= 0) {
                                "+$${String.format(Locale.US, "%.2f", pnl)}"
                            } else {
                                "-$${String.format(Locale.US, "%.2f", -pnl)}"
                            }
                            out += ChartSignalMarker(
                                id = "BOT-CLOSED-${trade.id}",
                                symbol = trade.symbol,
                                timeframeCode = market.timeframe.code,
                                candleTimeEpochSec = nearest.openTimeEpochSec,
                                direction = "CLOSED",
                                price = trade.exitPrice ?: nearest.close,
                                label = "BOT $pnlTag",
                                strategyName = trade.strategyName,
                                isConfirmedClose = true
                            )
                        }
                    }
                }
        }
        out
    }

    var visibleBars by remember { mutableFloatStateOf(52f) }
    var rightOffsetBars by remember { mutableFloatStateOf(0f) }
    var crosshairBarIndex by remember { mutableIntStateOf(-1) }
    var crosshairY by remember { mutableFloatStateOf(-1f) }
    var lastSeriesKey by remember { mutableStateOf("") }
    var lastKnownBarOpenMs by remember { mutableLongStateOf(-1L) }
    var lastHandledFitTrigger by remember { mutableIntStateOf(fitContentTrigger) }
    val coroutineScope = rememberCoroutineScope()

    val seriesKey = "${market.symbol}|${market.timeframe.code}"
    val isSeriesSwitchPending = seriesKey != lastSeriesKey
    val latestBarOpenMs = candles.lastOrNull()?.openTimeEpochMs ?: -1L
    LaunchedEffect(seriesKey, fitContentTrigger, latestBarOpenMs) {
        val fitPressed = fitContentTrigger != lastHandledFitTrigger
        if (seriesKey != lastSeriesKey || fitPressed) {
            lastSeriesKey = seriesKey
            lastHandledFitTrigger = fitContentTrigger
            lastKnownBarOpenMs = latestBarOpenMs
            visibleBars = candles.size.coerceIn(28, 64).toFloat()
            rightOffsetBars = 0f
            crosshairBarIndex = -1
            crosshairY = -1f
        } else if (lastKnownBarOpenMs > 0L && latestBarOpenMs > lastKnownBarOpenMs) {
            // New candle spawned while viewing history: lock viewport in place so inspected bars never jump
            if (rightOffsetBars > 0.5f) {
                val maxOff = (candles.size - visibleBars.coerceIn(14f, candles.size.coerceAtLeast(18).coerceAtMost(220).toFloat())).coerceAtLeast(0f)
                rightOffsetBars = (rightOffsetBars + 1f).coerceIn(0f, maxOff)
            }
            lastKnownBarOpenMs = latestBarOpenMs
        } else if (latestBarOpenMs > 0L && lastKnownBarOpenMs <= 0L) {
            lastKnownBarOpenMs = latestBarOpenMs
        }
    }

    // Full Double-precision live candle & Y-axis interpolator (~160ms exponential settling, color fade & 200ms tick glow)
    val lastRawCandle = candles.lastOrNull()
    val candleAnim = rememberLiveCandleAnimationState(
        seriesKey = seriesKey,
        latestCandle = lastRawCandle,
        bid = market.latestQuote?.bid,
        ask = market.latestQuote?.ask
    )

    // Lightweight 1s local ticker for the live candle-close countdown timer inside the right-axis price pill
    var countdownNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(seriesKey) {
        countdownNowMs = System.currentTimeMillis()
        while (true) {
            delay(1_000L)
            countdownNowMs = System.currentTimeMillis()
        }
    }
    val countdownLabel = remember(market.timeframe, countdownNowMs) {
        MarketDataValidator.formatCandleCountdown(market.timeframe, countdownNowMs)
    }

    // Pop newly arrived signal dots with spring scale (0 -> 1.2 -> 1) + expanding ripple ping
    var knownMarkerIds by remember(seriesKey) { mutableStateOf<Set<String>>(emptySet()) }
    var initializedMarkers by remember(seriesKey) { mutableStateOf(false) }
    var latestPopMarkerId by remember(seriesKey) { mutableStateOf<String?>(null) }
    val popScaleAnim = remember(seriesKey) { Animatable(1f) }
    val rippleAnim = remember(seriesKey) { Animatable(1f) }
    LaunchedEffect(activeMarkers.size, activeMarkers.lastOrNull()?.id) {
        val currentIds = activeMarkers.map { it.id }.toSet()
        if (!initializedMarkers) {
            knownMarkerIds = currentIds
            initializedMarkers = true
        } else {
            val newest = activeMarkers.lastOrNull { it.id !in knownMarkerIds }
            if (newest != null) {
                latestPopMarkerId = newest.id
                knownMarkerIds = currentIds
                launch {
                    popScaleAnim.snapTo(0f)
                    popScaleAnim.animateTo(1.22f, tween(130, easing = MotionTokens.EaseOutCurve))
                    popScaleAnim.animateTo(1f, MotionTokens.interactiveFloatSpring())
                }
                launch {
                    rippleAnim.snapTo(0f)
                    rippleAnim.animateTo(1f, tween(650, easing = MotionTokens.EaseOutCurve))
                }
            }
        }
    }

    val maxVisible = candles.size.coerceAtLeast(18).coerceAtMost(220).toFloat()
    val clampedVisible = visibleBars.coerceIn(14f, maxVisible)
    val maxRightOffset = (candles.size - clampedVisible).coerceAtLeast(0f)
    val clampedRightOffset = rightOffsetBars.coerceIn(0f, maxRightOffset)

    val endIdx = (candles.size - floor(clampedRightOffset).toInt()).coerceIn(0, candles.size)
    val startIdx = (endIdx - ceil(clampedVisible).toInt()).coerceIn(0, endIdx)

    val inspectedIdx = when {
        candles.isEmpty() -> -1
        crosshairBarIndex in startIdx until endIdx -> crosshairBarIndex
        else -> (endIdx - 1).coerceAtLeast(0)
    }
    val inspectedCandle = candles.getOrNull(inspectedIdx)

    // Smoothly auto-fit Y-axis target bounds whenever visible slice or pair/timeframe changes
    val lastCandleHigh = lastRawCandle?.high
    val lastCandleLow = lastRawCandle?.low
    val liveBid = market.latestQuote?.bid
    val liveAsk = market.latestQuote?.ask
    LaunchedEffect(
        seriesKey,
        startIdx,
        endIdx,
        candles.size,
        lastCandleHigh,
        lastCandleLow,
        liveBid,
        liveAsk,
        activeOpenPositions,
        activeOpenBotTrades
    ) {
        if (candles.isNotEmpty() && endIdx > startIdx) {
            val bounds = computeYScaleBounds(
                visibleSlice = candles.subList(startIdx, endIdx),
                activeOpenPositions = activeOpenPositions,
                activeOpenBotTrades = activeOpenBotTrades,
                bid = liveBid,
                ask = liveAsk
            )
            if (bounds != null) {
                candleAnim.updateYScaleTarget(
                    minP = bounds.first,
                    maxP = bounds.second,
                    snapImmediately = isSeriesSwitchPending || !candleAnim.displayedMinP.isFinite()
                )
            }
        }
    }

    val ema9Map = remember(indicators) { indicators?.ema9?.associate { it.timeEpochSec to it.value }.orEmpty() }
    val ema21Map = remember(indicators) { indicators?.ema21?.associate { it.timeEpochSec to it.value }.orEmpty() }
    val ema50Map = remember(indicators) { indicators?.ema50?.associate { it.timeEpochSec to it.value }.orEmpty() }
    val ema200Map = remember(indicators) { indicators?.ema200?.associate { it.timeEpochSec to it.value }.orEmpty() }
    val rsiMap = remember(indicators) { indicators?.rsi?.associate { it.timeEpochSec to it.value }.orEmpty() }

    val showRsi = prefs.showRsi && indicators != null && indicators.rsi.isNotEmpty()
    val showMacd = !showRsi && prefs.showMacd && indicators != null && indicators.macd.isNotEmpty()
    val showAtr = !showRsi && !showMacd && prefs.showAtr && indicators != null && indicators.atr.isNotEmpty()
    val showOscPane = showRsi || showMacd || showAtr

    val timeFormatter = remember(market.timeframe) {
        val pattern = when {
            market.timeframe.durationMs >= 86_400_000L -> "MM-dd"
            else -> "HH:mm"
        }
        DateTimeFormatter.ofPattern(pattern).withZone(ZoneId.systemDefault())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(chartBg)
            .testTag("native_compose_chart_root")
    ) {
        // Integrated OHLCV Header Bar (Light/Dark adaptive)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(axisPaneBg)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${market.symbol} • ${market.timeframe.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    if (isHeikinAshi) {
                        Text(
                            text = "HA",
                            color = BotBuyEntryColor,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SourceCodeProFontFamily,
                            modifier = Modifier
                                .background(BotBuyEntryColor.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                .testTag("chart_heikin_ashi_badge")
                        )
                    }
                    if (activeOpenBotTrades.isNotEmpty()) {
                        Text(
                            text = "${activeOpenBotTrades.size} BOT",
                            color = BullColor,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SourceCodeProFontFamily,
                            modifier = Modifier
                                .background(BullColor.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                .testTag("chart_active_bot_overlay_badge")
                        )
                    }
                }
                if (inspectedCandle != null) {
                    val isBull = inspectedCandle.close >= inspectedCandle.open
                    val pctChange = if (inspectedCandle.open > 0.0) {
                        ((inspectedCandle.close - inspectedCandle.open) / inspectedCandle.open) * 100.0
                    } else 0.0
                    Text(
                        text = String.format(Locale.US, "%+.2f%%", pctChange),
                        color = if (isBull) BullColor else BearColor,
                        fontSize = 10.sp,
                        fontFamily = SourceCodeProFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
            if (inspectedCandle != null) {
                val closeColor = if (inspectedCandle.close >= inspectedCandle.open) BullColor else BearColor
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OhlcHeaderToken("O", MarketDataValidator.formatPrice(inspectedCandle.open, precision), MaterialTheme.colorScheme.onSurfaceVariant)
                    OhlcHeaderToken("H", MarketDataValidator.formatPrice(inspectedCandle.high, precision), BullColor)
                    OhlcHeaderToken("L", MarketDataValidator.formatPrice(inspectedCandle.low, precision), BearColor)
                    OhlcHeaderToken("C", MarketDataValidator.formatPrice(inspectedCandle.close, precision), closeColor)
                    OhlcHeaderToken("Vol", formatCompactVolume(inspectedCandle.volume), Color(0xFF94A3B8))
                }
            }
        }
        HorizontalDivider(color = axisBorderColor, thickness = 1.dp)

        // Main Price Chart Area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(candles.size) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            var totalPanX = 0f
                            val plotW = (size.width - 82.dp.toPx()).coerceAtLeast(60f)

                            do {
                                val event = awaitPointerEvent()
                                val activePointers = event.changes.count { it.pressed }
                                if (activePointers >= 2) {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    if (abs(zoom - 1f) > 0.005f) {
                                        moved = true
                                        visibleBars = (visibleBars / zoom).coerceIn(14f, maxVisible)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                    if (abs(pan.x) > 1f) {
                                        moved = true
                                        val barsPerPx = visibleBars / plotW
                                        rightOffsetBars = (rightOffsetBars + pan.x * barsPerPx)
                                            .coerceIn(0f, (candles.size - visibleBars).coerceAtLeast(0f))
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } else if (activePointers == 1) {
                                    val pan = event.calculatePan()
                                    totalPanX += abs(pan.x)
                                    if (abs(pan.x) > abs(pan.y) * 0.8f && abs(pan.x) > 1.5f) {
                                        moved = true
                                        val barsPerPx = visibleBars / plotW
                                        rightOffsetBars = (rightOffsetBars + pan.x * barsPerPx)
                                            .coerceIn(0f, (candles.size - visibleBars).coerceAtLeast(0f))
                                        crosshairBarIndex = -1
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            if (!moved && totalPanX < 12f && candles.isNotEmpty()) {
                                val tapX = down.position.x
                                val tapY = down.position.y
                                val curEnd = (candles.size - floor(rightOffsetBars.coerceIn(0f, maxRightOffset)).toInt()).coerceIn(0, candles.size)
                                val curStart = (curEnd - ceil(visibleBars.coerceIn(14f, maxVisible)).toInt()).coerceIn(0, curEnd)
                                val visibleCount = (curEnd - curStart).coerceAtLeast(1)
                                if (tapX in 0f..plotW) {
                                    val relIdx = ((tapX / plotW) * visibleCount).toInt().coerceIn(0, visibleCount - 1)
                                    val tappedBar = curStart + relIdx
                                    if (crosshairBarIndex == tappedBar) {
                                        crosshairBarIndex = -1
                                        crosshairY = -1f
                                    } else {
                                        crosshairBarIndex = tappedBar
                                        crosshairY = tapY
                                    }
                                } else {
                                    crosshairBarIndex = -1
                                    crosshairY = -1f
                                }
                            }
                        }
                    }
            ) {
                val rightAxisW = 82.dp.toPx()
                val bottomAxisH = 24.dp.toPx()
                val topPad = 24.dp.toPx()
                // Guard against zero or collapsed container dimensions (e.g., tab switch / rotation)
                if (size.width <= rightAxisW + 24f || size.height <= bottomAxisH + topPad + 24f) {
                    return@Canvas
                }
                val plotW = size.width - rightAxisW
                val plotH = size.height - bottomAxisH - topPad

                // Sync axis paint text colors for Light vs Dark mode
                val axisTextInt = if (palette.isDark) android.graphics.Color.parseColor("#BACBBD") else android.graphics.Color.parseColor("#475569")
                drawRes.axisTextPaint.color = axisTextInt
                drawRes.oscLabelPaint.color = axisTextInt
                drawRes.priceTagPaint.color = if (palette.isDark) android.graphics.Color.parseColor("#0B0E14") else android.graphics.Color.WHITE

                // Plot Background + Shaded Axis Panes
                drawRect(chartBg, Offset.Zero, size)
                drawRect(axisPaneBg, Offset(plotW, 0f), Size(rightAxisW, size.height - bottomAxisH))
                drawRect(axisPaneBg, Offset(0f, size.height - bottomAxisH), Size(size.width, bottomAxisH))
                drawLine(axisBorderColor, Offset(plotW, 0f), Offset(plotW, size.height - bottomAxisH), 1.dp.toPx())
                drawLine(axisBorderColor, Offset(0f, size.height - bottomAxisH), Offset(size.width, size.height - bottomAxisH), 1.dp.toPx())

                if (candles.isEmpty() || endIdx <= startIdx) return@Canvas

                val visibleSlice = candles.subList(startIdx, endIdx)
                val count = visibleSlice.size
                val stepX = plotW / count.coerceAtLeast(1)

                // Read smoothly eased Double-precision Y-axis scale bounds (fallback to instant computation)
                val easedMinP = candleAnim.displayedMinP
                val easedMaxP = candleAnim.displayedMaxP
                val (minP, maxP) = if (easedMinP.isFinite() && easedMaxP.isFinite() && easedMaxP > easedMinP) {
                    easedMinP to easedMaxP
                } else {
                    computeYScaleBounds(
                        visibleSlice = visibleSlice,
                        activeOpenPositions = activeOpenPositions,
                        activeOpenBotTrades = activeOpenBotTrades,
                        bid = market.latestQuote?.bid,
                        ask = market.latestQuote?.ask
                    ) ?: return@Canvas
                }
                val priceRange = (maxP - minP).coerceAtLeast(1e-6)

                fun priceToY(p: Double): Float {
                    val norm = ((p - minP) / priceRange).toFloat()
                    return topPad + plotH * (1f - norm)
                }

                fun barCenterX(localIdx: Int): Float = localIdx * stepX + stepX * 0.5f

                // Read live Double-precision animated forming candle & quote states inside DrawScope (zero recomposition per frame)
                val liveAnimValid = candleAnim.activeSeriesKey == seriesKey && candleAnim.displayedClose > 0.0
                val liveOpen = if (liveAnimValid) candleAnim.displayedOpen else (lastRawCandle?.open ?: 0.0)
                val liveClose = if (liveAnimValid) candleAnim.displayedClose else (lastRawCandle?.close ?: 0.0)
                val liveHigh = if (liveAnimValid) maxOf(candleAnim.displayedHigh, liveOpen, liveClose) else (lastRawCandle?.high ?: 0.0)
                val liveLow = if (liveAnimValid) minOf(candleAnim.displayedLow, liveOpen, liveClose) else (lastRawCandle?.low ?: 0.0)
                val liveVol = if (liveAnimValid) candleAnim.displayedVolume else (lastRawCandle?.volume ?: 0.0)
                val liveColor = candleAnim.blendedColor(BullColor, BearColor)
                val animBidNow = if (liveAnimValid && candleAnim.displayedBid > 0.0) candleAnim.displayedBid else (market.latestQuote?.bid ?: liveClose)
                val animAskNow = if (liveAnimValid && candleAnim.displayedAsk > 0.0) candleAnim.displayedAsk else (market.latestQuote?.ask ?: liveClose)
                val liveFlashAlpha = candleAnim.flashAlpha
                val liveFlashColor = if (candleAnim.flashIsBull) BullColor else BearColor

                // Faint horizontal gridlines first (right-axis labels are drawn after pill reservation so they never collide)
                val gridCount = 4
                val textPaint = drawRes.axisTextPaint
                textPaint.textSize = 9.2.sp.toPx()
                val gridDash = drawRes.gridDashEffect
                for (g in 0..gridCount) {
                    val frac = g.toFloat() / gridCount
                    val y = topPad + plotH * frac
                    drawLine(gridLineColor, Offset(0f, y), Offset(plotW, y), 1f, pathEffect = gridDash)
                }

                // Vertical Time Gridlines & Bottom Time Axis
                val timeSteps = 4.coerceAtMost(count)
                if (timeSteps >= 2) {
                    for (t in 0 until timeSteps) {
                        val localIdx = ((t.toFloat() / (timeSteps - 1)) * (count - 1)).roundToInt()
                        val x = barCenterX(localIdx)
                        drawLine(verticalGridColor, Offset(x, 0f), Offset(x, size.height - bottomAxisH), 1f)
                        val label = timeFormatter.format(Instant.ofEpochMilli(visibleSlice[localIdx].openTimeEpochMs))
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            (x - 16.dp.toPx()).coerceIn(6.dp.toPx(), plotW - 36.dp.toPx()),
                            size.height - 7.dp.toPx(),
                            textPaint
                        )
                    }
                }

                val timeToLocalIdx = drawRes.mainTimeToIdx
                timeToLocalIdx.clear()
                for (idx in 0 until count) {
                    timeToLocalIdx[visibleSlice[idx].openTimeEpochSec] = idx
                }

                // Subtle Bottom Volume Histogram (occupies lower ~18% of plot, behind EMAs & candles)
                var maxVol = 0.0
                for (i in 0 until count) {
                    val isLive = (startIdx + i) == candles.lastIndex && liveAnimValid
                    val v = if (isLive) liveVol else visibleSlice[i].volume
                    if (v.isFinite() && v > maxVol) maxVol = v
                }
                if (maxVol > 0.0) {
                    val volMaxH = plotH * 0.18f
                    val volBottomY = topPad + plotH
                    val volBarW = (stepX * 0.62f).coerceIn(1.5f, 14f)
                    for (i in 0 until count) {
                        val c = visibleSlice[i]
                        val isLive = (startIdx + i) == candles.lastIndex && liveAnimValid
                        val v = (if (isLive) liveVol else c.volume).coerceAtLeast(0.0)
                        if (v <= 0.0) continue
                        val h = ((v / maxVol).toFloat() * volMaxH).coerceAtLeast(1.5f)
                        val x = barCenterX(i)
                        val barCol = if (isLive) {
                            liveColor.copy(alpha = 0.28f)
                        } else if (c.close >= c.open) {
                            BullColor.copy(alpha = 0.20f)
                        } else {
                            BearColor.copy(alpha = 0.20f)
                        }
                        drawRect(
                            color = barCol,
                            topLeft = Offset(x - volBarW / 2f, volBottomY - h),
                            size = Size(volBarW, h)
                        )
                    }
                }

                // Technical Indicator Overlays (zero allocations, reused Path & PathEffect)
                val dashedEffect = drawRes.gridDashEffect
                val linePathBuf = drawRes.reusableLinePath
                if (indicators != null) {
                    if (prefs.showEma21) drawIndicatorLine(indicators.ema21, timeToLocalIdx, ::barCenterX, ::priceToY, Ema21Color.copy(alpha = 0.85f), 1.5.dp.toPx(), null, linePathBuf)
                    if (prefs.showEma9) drawIndicatorLine(indicators.ema9, timeToLocalIdx, ::barCenterX, ::priceToY, Ema9Color.copy(alpha = 0.92f), 1.5.dp.toPx(), null, linePathBuf)
                    if (prefs.showEma50) drawIndicatorLine(indicators.ema50, timeToLocalIdx, ::barCenterX, ::priceToY, Ema50Color, 1.5.dp.toPx(), null, linePathBuf)
                    if (prefs.showEma200) drawIndicatorLine(indicators.ema200, timeToLocalIdx, ::barCenterX, ::priceToY, Ema200Color, 2.dp.toPx(), null, linePathBuf)
                    if (prefs.showSma) drawIndicatorLine(indicators.sma, timeToLocalIdx, ::barCenterX, ::priceToY, SmaColor, 1.4.dp.toPx(), dashedEffect, linePathBuf)
                    if (prefs.showVwap) drawIndicatorLine(indicators.vwap, timeToLocalIdx, ::barCenterX, ::priceToY, VwapColor, 1.4.dp.toPx(), dashedEffect, linePathBuf)
                    if (prefs.showBollinger && bollingerUpperPoints.isNotEmpty()) {
                        drawIndicatorLine(bollingerUpperPoints, timeToLocalIdx, ::barCenterX, ::priceToY, BbColor, 1.dp.toPx(), dashedEffect, linePathBuf)
                        drawIndicatorLine(bollingerLowerPoints, timeToLocalIdx, ::barCenterX, ::priceToY, BbColor, 1.dp.toPx(), dashedEffect, linePathBuf)
                    }
                    // Non-destructive 200 EMA Trendline Breakout overlay: EMA 20 & EMA 200
                    val activeEtb = emaTrendlineOverlay?.takeIf {
                        InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol)
                    }
                    if (activeEtb != null) {
                        if (activeEtb.showEma20 && indicators.ema20.isNotEmpty()) {
                            drawIndicatorLine(indicators.ema20, timeToLocalIdx, ::barCenterX, ::priceToY, Color(0xFF2DD4BF), 1.8.dp.toPx(), null, linePathBuf)
                        }
                        if (activeEtb.showEma200 && !prefs.showEma200 && indicators.ema200.isNotEmpty()) {
                            drawIndicatorLine(indicators.ema200, timeToLocalIdx, ::barCenterX, ::priceToY, Ema200Color, 2.dp.toPx(), null, linePathBuf)
                        }
                    }
                }

                // Main Price Series (Candlestick / Heikin Ashi / Line / Area) — crisp above gridlines & volume
                when (chartStyle) {
                    ChartStyle.CANDLESTICK, ChartStyle.HEIKIN_ASHI -> {
                        val bodyW = (stepX * 0.66f).coerceIn(2.5f, 16f)
                        val wickW = (stepX * 0.16f).coerceIn(1.3f, 2.4f)
                        val bodyRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
                        for (i in 0 until count) {
                            val c = visibleSlice[i]
                            val isLatestLiveBar = (startIdx + i) == candles.lastIndex && liveAnimValid
                            val effectiveOpen = if (isLatestLiveBar) liveOpen else c.open
                            val effectiveClose = if (isLatestLiveBar) liveClose else c.close
                            val effectiveHigh = if (isLatestLiveBar) maxOf(liveHigh, effectiveOpen, effectiveClose) else c.high
                            val effectiveLow = if (isLatestLiveBar) minOf(liveLow, effectiveOpen, effectiveClose) else c.low
                            val x = barCenterX(i)
                            val color = if (isLatestLiveBar) liveColor else if (effectiveClose >= effectiveOpen) BullColor else BearColor
                            val yHigh = priceToY(effectiveHigh)
                            val yLow = priceToY(effectiveLow)
                            val yOpen = priceToY(effectiveOpen)
                            val yClose = priceToY(effectiveClose)

                            if (isLatestLiveBar && liveFlashAlpha > 0.02f) {
                                val topGlow = minOf(yOpen, yClose)
                                val hGlow = abs(yClose - yOpen).coerceAtLeast(2f)
                                drawRoundRect(
                                    color = liveFlashColor.copy(alpha = liveFlashAlpha * 0.28f),
                                    topLeft = Offset(x - bodyW / 2f - 2.5.dp.toPx(), topGlow - 2.5.dp.toPx()),
                                    size = Size(bodyW + 5.dp.toPx(), hGlow + 5.dp.toPx()),
                                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                )
                            }

                            drawLine(color, Offset(x, yHigh), Offset(x, yLow), strokeWidth = wickW)
                            val top = minOf(yOpen, yClose)
                            val bodyH = abs(yClose - yOpen).coerceAtLeast(1.8f)
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(x - bodyW / 2f, top),
                                size = Size(bodyW, bodyH),
                                cornerRadius = bodyRadius
                            )
                        }
                    }

                    ChartStyle.LINE, ChartStyle.AREA -> {
                        val linePath = drawRes.reusableAreaPath
                        linePath.reset()
                        visibleSlice.forEachIndexed { i, c ->
                            val isLatestLiveBar = (startIdx + i) == candles.lastIndex && liveAnimValid
                            val x = barCenterX(i)
                            val y = priceToY(if (isLatestLiveBar) liveClose else c.close)
                            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                        }
                        if (chartStyle == ChartStyle.AREA && count >= 2) {
                            val areaPath = drawRes.reusableLinePath
                            areaPath.reset()
                            areaPath.addPath(linePath)
                            areaPath.lineTo(barCenterX(count - 1), topPad + plotH)
                            areaPath.lineTo(barCenterX(0), topPad + plotH)
                            areaPath.close()
                            drawPath(
                                path = areaPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(BullColor.copy(alpha = 0.28f), BullColor.copy(alpha = 0.02f)),
                                    startY = topPad,
                                    endY = topPad + plotH
                                )
                            )
                        }
                        drawPath(linePath, color = BullColor, style = Stroke(width = 2.dp.toPx()))
                        if (endIdx == candles.size && count > 0) {
                            val lastX = barCenterX(count - 1)
                            val lastY = priceToY(if (liveAnimValid) liveClose else visibleSlice.last().close)
                            drawCircle(liveColor, radius = 3.2.dp.toPx(), center = Offset(lastX, lastY))
                        }
                    }
                }

                // Track occupied right-axis pill Y coordinates for collision-free Y-axis labels
                val occupiedPillYs = drawRes.occupiedPillYs
                val occupiedPillClearance = drawRes.occupiedPillClearance
                var occupiedCount = 0
                val liveLinePrice = if (liveAnimValid) liveClose else visibleSlice.last().close
                val livePillCenterY = priceToY(liveLinePrice).coerceIn(topPad + 12.dp.toPx(), topPad + plotH - 12.dp.toPx())
                if (occupiedCount < occupiedPillYs.size) {
                    occupiedPillYs[occupiedCount] = livePillCenterY
                    occupiedPillClearance[occupiedCount] = 22.dp.toPx()
                    occupiedCount++
                }
                fun recordPillY(y: Float, clearancePx: Float) {
                    if (occupiedCount < occupiedPillYs.size) {
                        occupiedPillYs[occupiedCount] = y
                        occupiedPillClearance[occupiedCount] = clearancePx
                        occupiedCount++
                    }
                }
                fun isCollidingWithLivePill(y: Float): Boolean =
                    abs(y - livePillCenterY) < 20.dp.toPx()

                // Helper to draw horizontal tag lines while avoiding pill overlap with the primary live price+countdown pill
                val pillClearPx = 15.dp.toPx()
                fun drawTaggedLevel(
                    price: Double,
                    color: Color,
                    tag: String,
                    dashed: Boolean,
                    strokeWidth: Float = 1.1f
                ) {
                    if (price < minP || price > maxP) return
                    val y = priceToY(price)
                    val skipPill = isCollidingWithLivePill(y)
                    drawHorizontalPriceTag(
                        price = price,
                        minP = minP,
                        maxP = maxP,
                        priceToY = ::priceToY,
                        plotW = plotW,
                        color = color,
                        tag = tag,
                        precision = precision,
                        dashed = dashed,
                        strokeWidth = strokeWidth,
                        res = drawRes,
                        drawRightAxisPill = !skipPill
                    )
                    if (!skipPill) recordPillY(y, pillClearPx)
                }

                // PDH / PDL Lines
                if (prefs.showPdhPdl) {
                    market.previousDayHigh?.let { pdh ->
                        drawTaggedLevel(pdh, BullColor.copy(alpha = 0.80f), "PDH", dashed = true)
                    }
                    market.previousDayLow?.let { pdl ->
                        drawTaggedLevel(pdl, BearColor.copy(alpha = 0.80f), "PDL", dashed = true)
                    }
                }

                // Auto Support / Resistance
                if (prefs.showSupportResistance && indicators != null) {
                    indicators.supportResistance.forEach { lv ->
                        drawTaggedLevel(
                            price = lv.price,
                            color = if (lv.isResistance) BearColor.copy(alpha = 0.62f) else BullColor.copy(alpha = 0.62f),
                            tag = lv.label,
                            dashed = true
                        )
                    }
                }

                // User Drawings (pre-parsed colors & Fib levels)
                preparedDrawings.forEach { pd ->
                    val d = pd.entity
                    val drawColor = pd.color
                    if (pd.fibLevels.isNotEmpty()) {
                        pd.fibLevels.forEach { (pct, lvl) ->
                            drawTaggedLevel(lvl, drawColor.copy(alpha = 0.85f), "Fib $pct", dashed = true)
                        }
                    } else {
                        drawTaggedLevel(d.startPrice, drawColor, d.label.take(10), dashed = false)
                        d.endPrice?.let { ep ->
                            drawTaggedLevel(ep, drawColor.copy(alpha = 0.7f), "${d.label.take(7)} End", dashed = true)
                        }
                    }
                }

                // Live Bid / Ask dashed lines (pills omitted if overlapping primary live price+countdown pill)
                val quote = market.latestQuote
                if (quote != null) {
                    drawTaggedLevel(animAskNow, AskLineColor.copy(alpha = 0.72f), "ASK", dashed = true)
                    drawTaggedLevel(animBidNow, BidLineColor.copy(alpha = 0.72f), "BID", dashed = false)
                }

                // Live Open Positions: Entry, SL, TP lines
                activeOpenPositions.forEach { pos ->
                    val isBuy = pos.direction.equals("BUY", ignoreCase = true)
                    val entryColor = if (isBuy) BullColor else BearColor
                    val pnlStr = String.format(Locale.US, "%+.2f$", pos.floatingPnlUsd)
                    drawTaggedLevel(
                        price = pos.entryPrice,
                        color = entryColor,
                        tag = "${pos.direction} ${pos.lotSize} ($pnlStr)",
                        dashed = false,
                        strokeWidth = 2.dp.toPx()
                    )
                    pos.stopLoss?.takeIf { it > 0.0 }?.let { sl ->
                        drawTaggedLevel(sl, BearColor, "SL", dashed = true)
                    }
                    pos.takeProfit?.takeIf { it > 0.0 }?.let { tp ->
                        drawTaggedLevel(tp, BullColor, "TP", dashed = true)
                    }
                }

                // Live Paper Bot Trades: Entry, Protected/Standard SL, and TP lines
                val liveMarkPrice = market.currentPrice ?: rawCandles.lastOrNull()?.close
                activeOpenBotTrades.forEach { trade ->
                    val isBuy = trade.direction.equals("BUY", ignoreCase = true)
                    val entryColor = if (isBuy) BotBuyEntryColor else BotSellEntryColor
                    val livePnl = if (liveMarkPrice != null) {
                        val mult = StrategyBacktester.computePnlMultiplier(trade.symbol, trade.lotSize)
                        StrategyBacktester.computeTradePnl(trade.direction, trade.entryPrice, liveMarkPrice, mult)
                    } else {
                        trade.profitLossUsd ?: 0.0
                    }
                    val pnlStr = String.format(Locale.US, "%+.2f$", livePnl)
                    drawTaggedLevel(
                        price = trade.entryPrice,
                        color = entryColor,
                        tag = "BOT ${trade.direction} ${trade.lotSize} ($pnlStr)",
                        dashed = false,
                        strokeWidth = 2.dp.toPx()
                    )
                    trade.stopLossPrice?.takeIf { it > 0.0 }?.let { sl ->
                        val isProtected = (isBuy && sl >= trade.entryPrice) || (!isBuy && sl <= trade.entryPrice)
                        val slColor = if (isProtected) BotProtectedSlColor else BearColor
                        val slTag = if (isProtected) "BOT SL (LOCKED)" else "BOT SL"
                        drawTaggedLevel(sl, slColor, slTag, dashed = true, strokeWidth = 1.4.dp.toPx())
                    }
                    trade.takeProfitPrice?.takeIf { it > 0.0 }?.let { tp ->
                        drawTaggedLevel(tp, BullColor, "BOT TP", dashed = true, strokeWidth = 1.4.dp.toPx())
                    }
                }

                // Signal & Closed Trade Markers (reusing Path buffer)
                val markerPath = drawRes.reusableMarkerPath
                activeMarkers.forEach { m ->
                    val localIdx = timeToLocalIdx[m.candleTimeEpochSec] ?: return@forEach
                    val bar = visibleSlice[localIdx]
                    val x = barCenterX(localIdx)
                    val dir = m.direction.uppercase(Locale.US)
                    val isPopTarget = m.id == latestPopMarkerId
                    val popScale = if (isPopTarget) popScaleAnim.value else 1f
                    val arrowSize = 6.dp.toPx() * popScale
                    when (dir) {
                        "BUY" -> {
                            val y = (priceToY(bar.low) + 12.dp.toPx()).coerceAtMost(topPad + plotH - 6.dp.toPx())
                            if (isPopTarget && rippleAnim.value < 0.99f) {
                                drawCircle(
                                    color = BullColor.copy(alpha = (1f - rippleAnim.value) * 0.5f),
                                    radius = 6.dp.toPx() + 14.dp.toPx() * rippleAnim.value,
                                    center = Offset(x, y),
                                    style = Stroke(width = 1.6.dp.toPx())
                                )
                            }
                            markerPath.reset()
                            markerPath.moveTo(x, y - arrowSize)
                            markerPath.lineTo(x - arrowSize, y + arrowSize * 0.7f)
                            markerPath.lineTo(x + arrowSize, y + arrowSize * 0.7f)
                            markerPath.close()
                            drawPath(markerPath, BullColor)
                        }
                        "SELL" -> {
                            val y = (priceToY(bar.high) - 12.dp.toPx()).coerceAtLeast(topPad + 6.dp.toPx())
                            if (isPopTarget && rippleAnim.value < 0.99f) {
                                drawCircle(
                                    color = BearColor.copy(alpha = (1f - rippleAnim.value) * 0.5f),
                                    radius = 6.dp.toPx() + 14.dp.toPx() * rippleAnim.value,
                                    center = Offset(x, y),
                                    style = Stroke(width = 1.6.dp.toPx())
                                )
                            }
                            markerPath.reset()
                            markerPath.moveTo(x, y + arrowSize)
                            markerPath.lineTo(x - arrowSize, y - arrowSize * 0.7f)
                            markerPath.lineTo(x + arrowSize, y - arrowSize * 0.7f)
                            markerPath.close()
                            drawPath(markerPath, BearColor)
                        }
                        else -> {
                            val y = (priceToY(bar.high) - 10.dp.toPx()).coerceAtLeast(topPad + 6.dp.toPx())
                            drawCircle(ClosedMarkerColor, radius = 4.5.dp.toPx() * popScale, center = Offset(x, y))
                        }
                    }
                }

                // Non-destructive HedgeBot Overlays (Hedge Zone Band, Manual/Bot Legs, Live Trigger Line)
                val matchingHedge = hedgeBotOverlay?.takeIf {
                    InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol)
                }
                if (matchingHedge != null) {
                    val zHigh = matchingHedge.zoneHighPrice
                    val zLow = matchingHedge.zoneLowPrice
                    if (zHigh != null && zLow != null && zHigh > zLow) {
                        val yTop = priceToY(zHigh).coerceIn(topPad, topPad + plotH)
                        val yBot = priceToY(zLow).coerceIn(topPad, topPad + plotH)
                        if (yBot > yTop) {
                            drawRect(
                                color = Color(0xFFF59E0B).copy(alpha = 0.08f),
                                topLeft = Offset(0f, yTop),
                                size = androidx.compose.ui.geometry.Size(plotW, yBot - yTop)
                            )
                        }
                    }
                    matchingHedge.legLines.forEach { leg ->
                        val legColor = when {
                            leg.direction.equals("BUY", ignoreCase = true) -> Color(0xFF10B981)
                            else -> Color(0xFFEF4444)
                        }
                        val tag = if (leg.isManual) {
                            "MANUAL ${leg.direction} ${String.format(Locale.US, "%.2f", leg.lotSize)}"
                        } else {
                            "HEDGE ${leg.direction} ${String.format(Locale.US, "%.2f", leg.lotSize)}"
                        }
                        drawHorizontalPriceTag(
                            price = leg.entryPrice,
                            minP = minP,
                            maxP = maxP,
                            priceToY = ::priceToY,
                            plotW = plotW,
                            color = legColor,
                            tag = tag,
                            precision = precision,
                            dashed = true,
                            strokeWidth = if (leg.isManual) 1.8.dp.toPx() else 1.4.dp.toPx(),
                            res = drawRes
                        )
                    }
                    matchingHedge.nextTriggerPrice?.let { trigger ->
                        drawHorizontalPriceTag(
                            price = trigger,
                            minP = minP,
                            maxP = maxP,
                            priceToY = ::priceToY,
                            plotW = plotW,
                            color = Color(0xFFF59E0B),
                            tag = "NEXT HEDGE ${matchingHedge.nextDirection ?: ""}".trim(),
                            precision = precision,
                            dashed = true,
                            strokeWidth = 1.6.dp.toPx(),
                            res = drawRes
                        )
                    }
                }

                // Non-destructive 200 EMA Trendline Breakout Overlays (Pivots, Trendlines, Levels, Signals)
                val matchingEtb = emaTrendlineOverlay?.takeIf {
                    InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol)
                }
                if (matchingEtb != null) {
                    if (matchingEtb.showPivots) {
                        matchingEtb.pivots.forEach { pv ->
                            val localIdx = timeToLocalIdx[pv.timeEpochSec] ?: return@forEach
                            val x = barCenterX(localIdx)
                            val y = priceToY(pv.price)
                            if (y in topPad..(topPad + plotH)) {
                                drawCircle(
                                    color = if (pv.isHigh) Color(0xFFFBBF24) else Color(0xFF2DD4BF),
                                    radius = 3.2.dp.toPx(),
                                    center = Offset(x, y)
                                )
                            }
                        }
                    }
                    if (matchingEtb.showTrendlines) {
                        matchingEtb.activeResistance?.let { line ->
                            drawEtbTrendline(line, visibleSlice, timeToLocalIdx, ::barCenterX, ::priceToY, plotW, Color(0xFFF59E0B), drawRes)
                        }
                        matchingEtb.activeSupport?.let { line ->
                            drawEtbTrendline(line, visibleSlice, timeToLocalIdx, ::barCenterX, ::priceToY, plotW, Color(0xFF38BDF8), drawRes)
                        }
                    }
                    if (matchingEtb.showTradeLevels) {
                        matchingEtb.activeEntry?.let { entry ->
                            drawHorizontalPriceTag(entry, minP, maxP, ::priceToY, plotW, Color(0xFF38BDF8), "BOT ENTRY", precision, dashed = false, strokeWidth = 1.6.dp.toPx(), res = drawRes)
                        }
                        matchingEtb.activeStopLoss?.let { sl ->
                            val isBe = matchingEtb.activeBreakeven != null
                            drawHorizontalPriceTag(sl, minP, maxP, ::priceToY, plotW, if (isBe) Color(0xFFFBBF24) else BearColor, if (isBe) "BE / TRAIL SL" else "HARD SL", precision, dashed = true, strokeWidth = 1.5.dp.toPx(), res = drawRes)
                        }
                        matchingEtb.activeTakeProfit?.let { tp ->
                            drawHorizontalPriceTag(tp, minP, maxP, ::priceToY, plotW, BullColor, "TP1 SWING", precision, dashed = true, strokeWidth = 1.5.dp.toPx(), res = drawRes)
                        }
                    }
                    matchingEtb.signals.forEach { sig ->
                        val localIdx = timeToLocalIdx[sig.timeEpochSec] ?: return@forEach
                        val bar = visibleSlice[localIdx]
                        val x = barCenterX(localIdx)
                        val isBuy = sig.direction.equals("BUY", ignoreCase = true)
                        val arrow = 7.dp.toPx()
                        val y = if (isBuy) {
                            (priceToY(bar.low) + 14.dp.toPx()).coerceAtMost(topPad + plotH - 8.dp.toPx())
                        } else {
                            (priceToY(bar.high) - 14.dp.toPx()).coerceAtLeast(topPad + 8.dp.toPx())
                        }
                        markerPath.reset()
                        if (isBuy) {
                            markerPath.moveTo(x, y - arrow)
                            markerPath.lineTo(x - arrow, y + arrow * 0.8f)
                            markerPath.lineTo(x + arrow, y + arrow * 0.8f)
                        } else {
                            markerPath.moveTo(x, y + arrow)
                            markerPath.lineTo(x - arrow, y - arrow * 0.8f)
                            markerPath.lineTo(x + arrow, y - arrow * 0.8f)
                        }
                        markerPath.close()
                        drawPath(markerPath, if (isBuy) BullColor else BearColor)
                    }
                }

                // Draw collision-free Y-axis grid labels (skip any colliding with live price pill or active level pills)
                for (g in 0..gridCount) {
                    val frac = g.toFloat() / gridCount
                    val y = topPad + plotH * frac
                    var blocked = false
                    for (k in 0 until occupiedCount) {
                        if (abs(y - occupiedPillYs[k]) < occupiedPillClearance[k]) {
                            blocked = true
                            break
                        }
                    }
                    if (!blocked) {
                        val priceVal = maxP - priceRange * frac
                        drawContext.canvas.nativeCanvas.drawText(
                            MarketDataValidator.formatPrice(priceVal, precision),
                            plotW + 6.dp.toPx(),
                            y + 3.5.dp.toPx(),
                            textPaint
                        )
                    }
                }

                // Live Price Dashed Line + 2-Line Right-Axis Badge (Price + Candle Close Countdown + 200ms Tick Glow)
                val liveLineY = priceToY(liveLinePrice)
                if (liveLineY in topPad..(topPad + plotH)) {
                    drawLine(
                        color = liveColor.copy(alpha = 0.85f),
                        start = Offset(0f, liveLineY),
                        end = Offset(plotW, liveLineY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = drawRes.tagDashEffect
                    )
                }
                val livePillH = 29.dp.toPx()
                val livePillW = (size.width - plotW - 6.dp.toPx()).coerceAtLeast(62f)
                val livePillTop = livePillCenterY - livePillH / 2f
                if (liveFlashAlpha > 0.02f) {
                    drawRoundRect(
                        color = liveFlashColor.copy(alpha = liveFlashAlpha * 0.42f),
                        topLeft = Offset(plotW + 1.dp.toPx(), livePillTop - 2.dp.toPx()),
                        size = Size(livePillW + 4.dp.toPx(), livePillH + 4.dp.toPx()),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }
                drawRoundRect(
                    color = liveColor,
                    topLeft = Offset(plotW + 3.dp.toPx(), livePillTop),
                    size = Size(livePillW, livePillH),
                    cornerRadius = CornerRadius(4.5.dp.toPx(), 4.5.dp.toPx())
                )
                val livePricePaint = drawRes.livePricePaint
                livePricePaint.textSize = 9.2.sp.toPx()
                drawContext.canvas.nativeCanvas.drawText(
                    MarketDataValidator.formatPrice(liveLinePrice, precision),
                    plotW + 7.dp.toPx(),
                    livePillTop + 12.dp.toPx(),
                    livePricePaint
                )
                val countdownPaint = drawRes.countdownPaint
                countdownPaint.textSize = 7.8.sp.toPx()
                drawContext.canvas.nativeCanvas.drawText(
                    countdownLabel,
                    plotW + 7.dp.toPx(),
                    livePillTop + 23.5.dp.toPx(),
                    countdownPaint
                )

                // Interactive Crosshair (reuses cached PathEffect)
                if (crosshairBarIndex in startIdx until endIdx) {
                    val localIdx = crosshairBarIndex - startIdx
                    val cx = barCenterX(localIdx)
                    val bar = visibleSlice[localIdx]
                    val isLiveCross = crosshairBarIndex == candles.lastIndex && liveAnimValid
                    val crossClose = if (isLiveCross) liveClose else bar.close
                    val cy = if (crosshairY in topPad..(topPad + plotH)) crosshairY else priceToY(crossClose)
                    val crossDash = drawRes.crossDashEffect
                    drawLine(CrosshairColor, Offset(cx, 0f), Offset(cx, size.height - bottomAxisH), 1.2f, pathEffect = crossDash)
                    drawLine(CrosshairColor, Offset(0f, cy), Offset(plotW, cy), 1.2f, pathEffect = crossDash)
                    drawCircle(CrosshairColor, radius = 3.5.dp.toPx(), center = Offset(cx, priceToY(crossClose)))
                }
            }

            // Compact Indicator Values Overlay (Top-Left of Plot)
            if (inspectedCandle != null) {
                val tSec = inspectedCandle.openTimeEpochSec
                val parts = buildList {
                    if (prefs.showEma9) ema9Map[tSec]?.let { add("E9 ${MarketDataValidator.formatPrice(it, precision)}" to Ema9Color) }
                    if (prefs.showEma21) ema21Map[tSec]?.let { add("E21 ${MarketDataValidator.formatPrice(it, precision)}" to Ema21Color) }
                    if (prefs.showEma50) ema50Map[tSec]?.let { add("E50 ${MarketDataValidator.formatPrice(it, precision)}" to Ema50Color) }
                    if (prefs.showEma200) ema200Map[tSec]?.let { add("E200 ${MarketDataValidator.formatPrice(it, precision)}" to Ema200Color) }
                    if (prefs.showRsi) rsiMap[tSec]?.let { add("RSI ${String.format(Locale.US, "%.1f", it)}" to SmaColor) }
                }
                if (parts.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 6.dp, top = 4.dp, end = 80.dp)
                            .background(ChartBg.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        parts.take(3).forEach { (label, clr) ->
                            Text(
                                text = label,
                                color = clr,
                                fontSize = 9.5.sp,
                                fontFamily = SourceCodeProFontFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Compact 200 EMA Bot Bias Badge (Top-Right of Plot)
            emaTrendlineOverlay?.takeIf {
                InstrumentSymbolResolver.isSameInstrument(it.symbol, market.symbol)
            }?.let { etb ->
                val badgeColor = when (etb.bias) {
                    TrendBias.BULLISH -> BullColor
                    TrendBias.BEARISH -> BearColor
                    TrendBias.CHOP -> Color(0xFFF59E0B)
                    TrendBias.WARMING_UP -> Color(0xFF94A3B8)
                }
                Text(
                    text = "200E: ${etb.bias.label}",
                    color = badgeColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SourceCodeProFontFamily,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 88.dp, top = 4.dp)
                        .background(chartBg.copy(alpha = 0.88f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("chart_etb_bias_badge")
                )
            }

            // Floating "→ Live" Jump Pill when scrolled left viewing historical candles
            androidx.compose.animation.AnimatedVisibility(
                visible = clampedRightOffset > 1f,
                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.9f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 90.dp, bottom = 32.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.cardSurface.copy(alpha = 0.95f),
                    border = BorderStroke(1.dp, BullColor.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable {
                            crosshairBarIndex = -1
                            crosshairY = -1f
                            val startOffset = rightOffsetBars
                            coroutineScope.launch {
                                Animatable(startOffset).animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(260, easing = MotionTokens.EaseOutCurve)
                                ) {
                                    rightOffsetBars = value
                                }
                            }
                        }
                        .testTag("chart_jump_to_live_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "→ Live",
                            color = BullColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = SourceCodeProFontFamily,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Synchronized Lower Oscillator Pane (RSI / MACD / ATR)
        if (showOscPane && candles.isNotEmpty() && endIdx > startIdx) {
            val activeIndicators = indicators ?: return
            val visibleSlice = candles.subList(startIdx, endIdx)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .background(chartBg)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val rightAxisW = 82.dp.toPx()
                    val topPad = 14.dp.toPx()
                    val botPad = 6.dp.toPx()
                    if (size.width <= rightAxisW + 24f || size.height <= topPad + botPad + 12f) {
                        return@Canvas
                    }
                    val plotW = size.width - rightAxisW
                    val plotH = size.height - topPad - botPad
                    val count = visibleSlice.size
                    val stepX = plotW / count.coerceAtLeast(1)

                    drawRect(axisPaneBg, Offset(plotW, 0f), Size(rightAxisW, size.height))
                    drawLine(axisBorderColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                    drawLine(axisBorderColor, Offset(plotW, 0f), Offset(plotW, size.height), 1.dp.toPx())

                    val timeToLocalIdx = drawRes.oscTimeToIdx
                    timeToLocalIdx.clear()
                    for (idx in 0 until count) {
                        timeToLocalIdx[visibleSlice[idx].openTimeEpochSec] = idx
                    }
                    fun xOf(localIdx: Int): Float = localIdx * stepX + stepX * 0.5f

                    val labelPaint = drawRes.oscLabelPaint
                    labelPaint.textSize = 8.5.sp.toPx()
                    val dash = drawRes.oscDashEffect
                    val oscPath = drawRes.reusableOscPath

                    when {
                        showRsi -> {
                            fun yOf(v: Double): Float = topPad + plotH * (1f - (v.coerceIn(0.0, 100.0) / 100.0).toFloat())
                            val y70 = yOf(70.0)
                            val y30 = yOf(30.0)
                            drawLine(BearColor.copy(alpha = 0.45f), Offset(0f, y70), Offset(plotW, y70), 1f, pathEffect = dash)
                            drawLine(BullColor.copy(alpha = 0.45f), Offset(0f, y30), Offset(plotW, y30), 1f, pathEffect = dash)
                            drawContext.canvas.nativeCanvas.drawText("70", plotW + 6.dp.toPx(), y70 + 3.dp.toPx(), labelPaint)
                            drawContext.canvas.nativeCanvas.drawText("30", plotW + 6.dp.toPx(), y30 + 3.dp.toPx(), labelPaint)
                            drawIndicatorLine(activeIndicators.rsi, timeToLocalIdx, ::xOf, ::yOf, Ema9Color, 1.6.dp.toPx(), null, oscPath)
                        }

                        showMacd -> {
                            val visMacd = activeIndicators.macd.filter { timeToLocalIdx.containsKey(it.timeEpochSec) }
                            if (visMacd.isNotEmpty()) {
                                val maxAbs = visMacd.maxOf { maxOf(abs(it.macd), abs(it.signal), abs(it.histogram)) }.coerceAtLeast(1e-6)
                                fun yOf(v: Double): Float = topPad + plotH * (0.5f - (v / (maxAbs * 2.2)).toFloat())
                                val yZero = yOf(0.0)
                                drawLine(axisBorderColor, Offset(0f, yZero), Offset(plotW, yZero), 1f)
                                val barW = (stepX * 0.55f).coerceIn(1.5f, 10f)
                                visMacd.forEach { m ->
                                    val idx = timeToLocalIdx[m.timeEpochSec] ?: return@forEach
                                    val x = xOf(idx)
                                    val y = yOf(m.histogram)
                                    val col = if (m.histogram >= 0) BullColor.copy(alpha = 0.55f) else BearColor.copy(alpha = 0.55f)
                                    drawRect(col, Offset(x - barW / 2f, minOf(y, yZero)), Size(barW, abs(y - yZero).coerceAtLeast(1f)))
                                }
                                drawSeriesLine(visMacd.size, { visMacd[it].timeEpochSec }, { visMacd[it].macd }, timeToLocalIdx, ::xOf, ::yOf, Ema9Color, 1.5.dp.toPx(), oscPath)
                                drawSeriesLine(visMacd.size, { visMacd[it].timeEpochSec }, { visMacd[it].signal }, timeToLocalIdx, ::xOf, ::yOf, Ema21Color, 1.2.dp.toPx(), oscPath)
                            }
                        }

                        showAtr -> {
                            val visAtr = activeIndicators.atr.filter { timeToLocalIdx.containsKey(it.timeEpochSec) }
                            if (visAtr.isNotEmpty()) {
                                val minA = visAtr.minOf { it.value }
                                val maxA = visAtr.maxOf { it.value }
                                val spanA = (maxA - minA).coerceAtLeast(1e-6)
                                fun yOf(v: Double): Float = topPad + plotH * (1f - ((v - minA) / spanA).toFloat())
                                drawIndicatorLine(visAtr, timeToLocalIdx, ::xOf, ::yOf, Ema21Color, 1.6.dp.toPx(), null, oscPath)
                                drawContext.canvas.nativeCanvas.drawText(
                                    MarketDataValidator.formatPrice(visAtr.last().value, precision),
                                    plotW + 6.dp.toPx(),
                                    topPad + 12.dp.toPx(),
                                    labelPaint
                                )
                            }
                        }
                    }
                }

                Text(
                    text = when {
                        showRsi -> "RSI (${prefs.rsiPeriod})"
                        showMacd -> "MACD (12, 26, 9)"
                        else -> "ATR (${prefs.atrPeriod})"
                    },
                    color = Color(0xFF8B98AB),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = SourceCodeProFontFamily,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 6.dp, top = 2.dp)
                )
            }
        }
    }
}

private data class PreparedDrawing(
    val entity: ChartDrawingEntity,
    val color: Color,
    val fibLevels: List<Pair<String, Double>>
)

private class ChartDrawResources {
    val axisTextPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.parseColor("#BACBBD")
        isAntiAlias = true
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val oscLabelPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.parseColor("#BACBBD")
        isAntiAlias = true
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val priceTagPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.parseColor("#0B0E14")
        isAntiAlias = true
        isFakeBoldText = true
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val livePricePaint = android.graphics.Paint().apply {
        color = android.graphics.Color.WHITE
        isAntiAlias = true
        isFakeBoldText = true
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val countdownPaint = android.graphics.Paint().apply {
        color = android.graphics.Color.argb(230, 255, 255, 255)
        isAntiAlias = true
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val dynamicLabelPaint = android.graphics.Paint().apply {
        isAntiAlias = true
        isFakeBoldText = true
        typeface = android.graphics.Typeface.MONOSPACE
    }
    val gridDashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
    val tagDashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
    val crossDashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
    val oscDashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f)
    val trendDashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 6f), 0f)
    val reusableLinePath = Path()
    val reusableAreaPath = Path()
    val reusableMarkerPath = Path()
    val reusableOscPath = Path()
    val mainTimeToIdx = HashMap<Long, Int>(128)
    val oscTimeToIdx = HashMap<Long, Int>(128)
    val occupiedPillYs = FloatArray(32)
    val occupiedPillClearance = FloatArray(32)
}

@Composable
private fun OhlcHeaderToken(label: String, value: String, valueColor: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color(0xFF64748B),
            fontSize = 10.sp,
            fontFamily = SourceCodeProFontFamily,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 10.sp,
            fontFamily = SourceCodeProFontFamily,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

private fun computeYScaleBounds(
    visibleSlice: List<com.sidecandle.app.marketdata.MarketCandle>,
    activeOpenPositions: List<BrokerPositionEntity>,
    activeOpenBotTrades: List<PaperTradeEntity>,
    bid: Double?,
    ask: Double?
): Pair<Double, Double>? {
    if (visibleSlice.isEmpty()) return null
    var minP = Double.POSITIVE_INFINITY
    var maxP = Double.NEGATIVE_INFINITY
    for (c in visibleSlice) {
        if (c.low.isFinite() && c.low > 0.0 && c.low < minP) minP = c.low
        if (c.high.isFinite() && c.high > 0.0 && c.high > maxP) maxP = c.high
    }
    if (!minP.isFinite() || !maxP.isFinite()) return null
    val baseSpan = (maxP - minP).takeIf { it > 1e-9 } ?: (maxP * 0.005).coerceAtLeast(0.5)
    val rangeExpandLimit = baseSpan * 1.8
    val midP = (minP + maxP) * 0.5
    for (pos in activeOpenPositions) {
        val ep = pos.entryPrice
        if (ep.isFinite() && ep > 0.0 && abs(ep - midP) <= rangeExpandLimit + baseSpan) {
            if (ep < minP) minP = ep
            if (ep > maxP) maxP = ep
        }
        pos.stopLoss?.let { lvl ->
            if (lvl.isFinite() && lvl > 0.0 && abs(lvl - midP) <= rangeExpandLimit + baseSpan) {
                if (lvl < minP) minP = lvl
                if (lvl > maxP) maxP = lvl
            }
        }
        pos.takeProfit?.let { lvl ->
            if (lvl.isFinite() && lvl > 0.0 && abs(lvl - midP) <= rangeExpandLimit + baseSpan) {
                if (lvl < minP) minP = lvl
                if (lvl > maxP) maxP = lvl
            }
        }
    }
    for (botTrade in activeOpenBotTrades) {
        val ep = botTrade.entryPrice
        if (ep.isFinite() && ep > 0.0 && abs(ep - midP) <= rangeExpandLimit + baseSpan) {
            if (ep < minP) minP = ep
            if (ep > maxP) maxP = ep
        }
        botTrade.stopLossPrice?.let { lvl ->
            if (lvl.isFinite() && lvl > 0.0 && abs(lvl - midP) <= rangeExpandLimit + baseSpan) {
                if (lvl < minP) minP = lvl
                if (lvl > maxP) maxP = lvl
            }
        }
        botTrade.takeProfitPrice?.let { lvl ->
            if (lvl.isFinite() && lvl > 0.0 && abs(lvl - midP) <= rangeExpandLimit + baseSpan) {
                if (lvl < minP) minP = lvl
                if (lvl > maxP) maxP = lvl
            }
        }
    }
    if (bid != null && bid.isFinite() && bid > 0.0 && bid < minP && abs(bid - minP) < baseSpan) minP = bid
    if (ask != null && ask.isFinite() && ask > 0.0 && ask > maxP && abs(ask - maxP) < baseSpan) maxP = ask
    val pad = ((maxP - minP) * 0.14).coerceAtLeast(baseSpan * 0.09)
    return (minP - pad) to (maxP + pad)
}

private inline fun DrawScope.drawSeriesLine(
    count: Int,
    timeAt: (Int) -> Long,
    valueAt: (Int) -> Double,
    timeToLocalIdx: Map<Long, Int>,
    barCenterX: (Int) -> Float,
    priceToY: (Double) -> Float,
    color: Color,
    strokeWidth: Float,
    path: Path
) {
    if (count == 0) return
    path.reset()
    var started = false
    for (i in 0 until count) {
        val localIdx = timeToLocalIdx[timeAt(i)] ?: continue
        val x = barCenterX(localIdx)
        val y = priceToY(valueAt(i))
        if (!started) {
            path.moveTo(x, y)
            started = true
        } else {
            path.lineTo(x, y)
        }
    }
    if (started) {
        drawPath(path, color = color, style = Stroke(width = strokeWidth))
    }
}

private fun DrawScope.drawIndicatorLine(
    points: List<IndicatorPoint>,
    timeToLocalIdx: Map<Long, Int>,
    barCenterX: (Int) -> Float,
    priceToY: (Double) -> Float,
    color: Color,
    strokeWidth: Float,
    pathEffect: PathEffect?,
    path: Path
) {
    if (points.isEmpty()) return
    path.reset()
    var started = false
    for (pt in points) {
        val localIdx = timeToLocalIdx[pt.timeEpochSec] ?: continue
        val x = barCenterX(localIdx)
        val y = priceToY(pt.value)
        if (!started) {
            path.moveTo(x, y)
            started = true
        } else {
            path.lineTo(x, y)
        }
    }
    if (started) {
        drawPath(path, color = color, style = Stroke(width = strokeWidth, pathEffect = pathEffect))
    }
}

private fun DrawScope.drawHorizontalPriceTag(
    price: Double,
    minP: Double,
    maxP: Double,
    priceToY: (Double) -> Float,
    plotW: Float,
    color: Color,
    tag: String,
    precision: Int,
    dashed: Boolean,
    strokeWidth: Float = 1.1f,
    res: ChartDrawResources,
    drawRightAxisPill: Boolean = true
) {
    if (!price.isFinite() || price < minP || price > maxP) return
    val y = priceToY(price)
    val effect = if (dashed) res.tagDashEffect else null
    drawLine(color, Offset(0f, y), Offset(plotW, y), strokeWidth = strokeWidth, pathEffect = effect)

    if (drawRightAxisPill) {
        val pillH = 15.dp.toPx()
        val pillW = (size.width - plotW - 6.dp.toPx()).coerceAtLeast(54f)
        drawRoundRect(
            color = color.copy(alpha = 0.94f),
            topLeft = Offset(plotW + 3.dp.toPx(), y - pillH / 2f),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        val pricePaint = res.priceTagPaint
        pricePaint.textSize = 8.4.sp.toPx()
        drawContext.canvas.nativeCanvas.drawText(
            MarketDataValidator.formatPrice(price, precision),
            plotW + 6.dp.toPx(),
            y + 2.8.dp.toPx(),
            pricePaint
        )
    }

    if (tag.isNotBlank()) {
        val tagPaint = res.dynamicLabelPaint
        tagPaint.color = android.graphics.Color.argb(
            (color.alpha * 255).toInt(),
            (color.red * 255).toInt(),
            (color.green * 255).toInt(),
            (color.blue * 255).toInt()
        )
        tagPaint.textSize = 8.5.sp.toPx()
        drawContext.canvas.nativeCanvas.drawText(
            tag,
            6.dp.toPx(),
            (y - 3.dp.toPx()).coerceAtLeast(10.dp.toPx()),
            tagPaint
        )
    }
}

private fun DrawScope.drawEtbTrendline(
    segment: TrendlineSegment,
    visibleSlice: List<com.sidecandle.app.marketdata.MarketCandle>,
    timeToLocalIdx: Map<Long, Int>,
    barCenterX: (Int) -> Float,
    priceToY: (Double) -> Float,
    plotW: Float,
    color: Color,
    res: ChartDrawResources
) {
    val startIdx = timeToLocalIdx[segment.anchor1TimeSec]
        ?: visibleSlice.indexOfFirst { it.openTimeEpochSec >= segment.anchor1TimeSec }.takeIf { it >= 0 }
        ?: return
    val endIdx = (timeToLocalIdx[segment.anchor2TimeSec] ?: visibleSlice.lastIndex).coerceAtLeast(startIdx + 1)

    val anchor1Price = if (timeToLocalIdx.containsKey(segment.anchor1TimeSec)) {
        segment.anchor1Price
    } else {
        val totalSpan = (segment.anchor2TimeSec - segment.anchor1TimeSec).coerceAtLeast(1L).toDouble()
        val frac = (visibleSlice[startIdx].openTimeEpochSec - segment.anchor1TimeSec).toDouble() / totalSpan
        segment.anchor1Price + (segment.anchor2Price - segment.anchor1Price) * frac
    }

    val x1 = barCenterX(startIdx)
    val y1 = priceToY(anchor1Price)
    val x2 = barCenterX(endIdx)
    val y2 = priceToY(segment.anchor2Price)
    val dx = (x2 - x1).takeIf { abs(it) > 1e-3f } ?: return
    val slopePx = (y2 - y1) / dx
    val xEnd = plotW
    val yEnd = y1 + slopePx * (xEnd - x1)

    drawLine(
        color = color.copy(alpha = 0.92f),
        start = Offset(x1, y1),
        end = Offset(xEnd, yEnd),
        strokeWidth = 2.dp.toPx(),
        pathEffect = res.trendDashEffect
    )
    drawCircle(color = color, radius = 3.5.dp.toPx(), center = Offset(x1, y1))
    drawCircle(color = color, radius = 3.5.dp.toPx(), center = Offset(x2, y2))

    val labelPaint = res.dynamicLabelPaint
    labelPaint.color = android.graphics.Color.argb(
        245,
        (color.red * 255).toInt(),
        (color.green * 255).toInt(),
        (color.blue * 255).toInt()
    )
    labelPaint.textSize = 9.sp.toPx()
    drawContext.canvas.nativeCanvas.drawText(
        segment.label,
        (xEnd - 44.dp.toPx()).coerceAtLeast(x1),
        (yEnd - 5.dp.toPx()).coerceAtLeast(14.dp.toPx()),
        labelPaint
    )
}

