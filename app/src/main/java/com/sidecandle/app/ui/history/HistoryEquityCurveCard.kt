package com.sidecandle.app.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.analytics.EquityTimeframe
import com.sidecandle.app.analytics.PortfolioAnalyticsSummary
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.SkeletonShimmerBox
import com.sidecandle.app.ui.components.rememberCountUpDouble
import com.sidecandle.app.ui.components.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun HistoryEquityCurveCard(
    summary: PortfolioAnalyticsSummary,
    selectedTimeframe: EquityTimeframe,
    onSelectTimeframe: (EquityTimeframe) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    // 0 = Equity Curve, 1 = Drawdown
    var chartMode by remember { mutableIntStateOf(0) }
    var scrubbedIndex by remember(selectedTimeframe, summary.points.size) { mutableStateOf<Int?>(null) }

    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault())
    }
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
        label = "equity_card_chevron"
    )
    val netColor = if (summary.netPnlUsd >= 0.0) BullishEmerald else BearishCrimson
    val netText = if (summary.netPnlUsd >= 0.0) {
        String.format(Locale.US, "+$%.2f", summary.netPnlUsd)
    } else {
        String.format(Locale.US, "-$%.2f", abs(summary.netPnlUsd))
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("history_equity_curve_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row (tap to collapse/expand)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .testTag("history_equity_collapse_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ShowChart,
                        contentDescription = "Equity and drawdown chart",
                        tint = if (chartMode == 0) BullishEmerald else BearishCrimson,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (chartMode == 0) "Equity Curve" else "Drawdown",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (summary.netPnlUsd >= 0.0) BullishEmeraldContainer else BearishCrimsonContainer,
                        shape = CircleShape
                    ) {
                        Text(
                            text = netText,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = netColor,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse chart" else "Expand chart",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(chevronRot)
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)) +
                    expandVertically(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)),
                exit = fadeOut(tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve)) +
                    shrinkVertically(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve))
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Controls: Timeframe pills (sliding emerald indicator) + Equity/Drawdown toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SlidingEmeraldTimeframePills(
                            selected = selectedTimeframe,
                            onSelect = {
                                scrubbedIndex = null
                                onSelectTimeframe(it)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(3.dp)
                        ) {
                            listOf(0 to "Equity", 1 to "DD %").forEach { (idx, label) ->
                                val active = chartMode == idx
                                val activeBg = if (idx == 0) BullishEmeraldContainer else BearishCrimsonContainer
                                val activeFg = if (idx == 0) BullishEmerald else BearishCrimson
                                Surface(
                                    onClick = {
                                        chartMode = idx
                                        scrubbedIndex = null
                                    },
                                    shape = CircleShape,
                                    color = if (active) activeBg else Color.Transparent,
                                    modifier = Modifier.testTag("equity_mode_$idx")
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) activeFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Interactive Chart Canvas with Skeleton Shimmer fallback
                    if (isLoading) {
                        SkeletonShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(156.dp),
                            cornerRadius = 12.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(158.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(com.example.ui.theme.SideCandleTheme.palette.inputSurface)
                        ) {
                            val points = summary.points
                            val linePath = remember { Path() }
                            val fillPath = remember { Path() }
                            val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp, vertical = 14.dp)
                                    .pointerInput(points.size) {
                                        if (points.isEmpty()) return@pointerInput
                                        detectTapGestures(
                                            onPress = { offset ->
                                                val ratio = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                scrubbedIndex = ((points.size - 1) * ratio).roundToInt()
                                                tryAwaitRelease()
                                                scrubbedIndex = null
                                            }
                                        )
                                    }
                                    .pointerInput(points.size) {
                                        if (points.isEmpty()) return@pointerInput
                                        detectHorizontalDragGestures(
                                            onDragStart = { offset ->
                                                val ratio = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                scrubbedIndex = ((points.size - 1) * ratio).roundToInt()
                                            },
                                            onDragEnd = { scrubbedIndex = null },
                                            onDragCancel = { scrubbedIndex = null },
                                            onHorizontalDrag = { change, _ ->
                                                val ratio = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                scrubbedIndex = ((points.size - 1) * ratio).roundToInt()
                                            }
                                        )
                                    }
                            ) {
                                val w = size.width
                                val h = size.height
                                if (w <= 2f || h <= 2f) return@Canvas

                                // Subtle horizontal grid lines
                                val gridColor = Color.White.copy(alpha = 0.055f)
                                for (step in 1..3) {
                                    val gy = h * step / 4f
                                    drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                                }

                                if (points.size < 2) {
                                    val midY = if (chartMode == 0) h * 0.55f else 6f
                                    drawLine(
                                        color = (if (chartMode == 0) BullishEmerald else BearishCrimson).copy(alpha = 0.5f),
                                        start = Offset(0f, midY),
                                        end = Offset(w, midY),
                                        strokeWidth = 2.4f,
                                        pathEffect = dashEffect
                                    )
                                    return@Canvas
                                }

                                linePath.reset()
                                fillPath.reset()

                                val maxIdx = (points.size - 1).coerceAtLeast(1)
                                if (chartMode == 0) {
                                    var minV = points.minOf { it.equityUsd }
                                    var maxV = points.maxOf { it.equityUsd }
                                    val span = (maxV - minV).takeIf { it > 0.001 } ?: 10.0
                                    minV -= span * 0.08
                                    maxV += span * 0.08
                                    val range = (maxV - minV).coerceAtLeast(0.01)

                                    points.forEachIndexed { idx, pt ->
                                        val x = w * idx / maxIdx
                                        val y = h - (((pt.equityUsd - minV) / range).toFloat() * h)
                                        if (idx == 0) {
                                            linePath.moveTo(x, y)
                                            fillPath.moveTo(x, h)
                                            fillPath.lineTo(x, y)
                                        } else {
                                            linePath.lineTo(x, y)
                                            fillPath.lineTo(x, y)
                                        }
                                    }
                                    fillPath.lineTo(w, h)
                                    fillPath.close()

                                    drawPath(
                                        path = fillPath,
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                BullishEmerald.copy(alpha = 0.28f),
                                                BullishEmerald.copy(alpha = 0.01f)
                                            ),
                                            startY = 0f,
                                            endY = h
                                        )
                                    )
                                    drawPath(
                                        path = linePath,
                                        color = BullishEmerald,
                                        style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )

                                    scrubbedIndex?.coerceIn(0, maxIdx)?.let { sel ->
                                        val pt = points[sel]
                                        val cx = w * sel / maxIdx
                                        val cy = h - (((pt.equityUsd - minV) / range).toFloat() * h)
                                        drawLine(Color.White.copy(alpha = 0.35f), Offset(cx, 0f), Offset(cx, h), strokeWidth = 1.4f, pathEffect = dashEffect)
                                        drawCircle(BullishEmerald.copy(alpha = 0.28f), radius = 12f, center = Offset(cx, cy))
                                        drawCircle(BullishEmerald, radius = 5.5f, center = Offset(cx, cy))
                                    }
                                } else {
                                    // Inverted Drawdown % area chart (0% at top, deeper dips go downward)
                                    val maxDd = points.maxOf { it.drawdownPercent }.coerceAtLeast(1.0) * 1.15
                                    points.forEachIndexed { idx, pt ->
                                        val x = w * idx / maxIdx
                                        val y = ((pt.drawdownPercent / maxDd).toFloat() * h).coerceIn(2f, h)
                                        if (idx == 0) {
                                            linePath.moveTo(x, y)
                                            fillPath.moveTo(x, 0f)
                                            fillPath.lineTo(x, y)
                                        } else {
                                            linePath.lineTo(x, y)
                                            fillPath.lineTo(x, y)
                                        }
                                    }
                                    fillPath.lineTo(w, 0f)
                                    fillPath.close()

                                    drawPath(
                                        path = fillPath,
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                BearishCrimson.copy(alpha = 0.04f),
                                                BearishCrimson.copy(alpha = 0.32f)
                                            ),
                                            startY = 0f,
                                            endY = h
                                        )
                                    )
                                    drawPath(
                                        path = linePath,
                                        color = BearishCrimson,
                                        style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )

                                    scrubbedIndex?.coerceIn(0, maxIdx)?.let { sel ->
                                        val pt = points[sel]
                                        val cx = w * sel / maxIdx
                                        val cy = ((pt.drawdownPercent / maxDd).toFloat() * h).coerceIn(2f, h)
                                        drawLine(Color.White.copy(alpha = 0.35f), Offset(cx, 0f), Offset(cx, h), strokeWidth = 1.4f, pathEffect = dashEffect)
                                        drawCircle(BearishCrimson.copy(alpha = 0.28f), radius = 12f, center = Offset(cx, cy))
                                        drawCircle(BearishCrimson, radius = 5.5f, center = Offset(cx, cy))
                                    }
                                }
                            }

                            // Floating Crosshair Tooltip
                            val activePoint = scrubbedIndex?.let { summary.points.getOrNull(it.coerceIn(0, (summary.points.size - 1).coerceAtLeast(0))) }
                            if (activePoint != null) {
                                Surface(
                                    color = Color(0xEE131822),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(0.9.dp, Color.White.copy(alpha = 0.14f)),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = dateFormatter.format(Instant.ofEpochMilli(activePoint.timestampEpochMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "Equity $${String.format(Locale.US, "%,.2f", activePoint.equityUsd)}",
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val pnlTxt = if (activePoint.cumulativePnlUsd >= 0.0) {
                                            String.format(Locale.US, "+$%.2f", activePoint.cumulativePnlUsd)
                                        } else {
                                            String.format(Locale.US, "-$%.2f", abs(activePoint.cumulativePnlUsd))
                                        }
                                        Text(
                                            text = "Net $pnlTxt · DD -${String.format(Locale.US, "%.2f%%", activePoint.drawdownPercent)}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = if (activePoint.cumulativePnlUsd >= 0.0) BullishEmerald else BearishCrimson
                                        )
                                    }
                                }
                            } else if (summary.totalTrades == 0) {
                                Text(
                                    text = "Close trades to plot your live equity & drawdown curve",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            } else {
                                Text(
                                    text = "Drag to inspect",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.8.dp)

                    // Key Metrics Footer: Profit Factor | Max Drawdown (%) | Avg Risk:Reward
                    val animPf = rememberCountUpDouble(summary.profitFactor)
                    val animDd = rememberCountUpDouble(summary.maxDrawdownPercent)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FooterStatCell(
                            label = "Profit Factor",
                            value = if (summary.totalTrades == 0) "--" else String.format(Locale.US, "%.2f", animPf),
                            valueColor = if (summary.profitFactor >= 1.2) BullishEmerald else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(0.8.dp)
                                .height(28.dp)
                                .background(Color.White.copy(alpha = 0.08f))
                        )
                        FooterStatCell(
                            label = "Max Drawdown",
                            value = if (summary.totalTrades == 0) "--" else String.format(Locale.US, "%.2f%%", animDd),
                            valueColor = if (summary.maxDrawdownPercent > 5.0) BearishCrimson else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .width(0.8.dp)
                                .height(28.dp)
                                .background(Color.White.copy(alpha = 0.08f))
                        )
                        FooterStatCell(
                            label = "Avg Risk:Reward",
                            value = summary.avgRiskReward?.let { String.format(Locale.US, "1:%.2f", it) } ?: "--",
                            valueColor = if ((summary.avgRiskReward ?: 0.0) >= 1.5) BullishEmerald else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FooterStatCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.tabular(),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1
        )
    }
}

@Composable
private fun SlidingEmeraldTimeframePills(
    selected: EquityTimeframe,
    onSelect: (EquityTimeframe) -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = EquityTimeframe.entries
    val selectedIdx = entries.indexOf(selected).coerceAtLeast(0)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp)
    ) {
        val segWidthDp = maxWidth / entries.size
        val targetTxPx = with(density) { (segWidthDp * selectedIdx).toPx() }
        val tx = animateFloatAsState(
            targetValue = targetTxPx,
            animationSpec = MotionTokens.interactiveFloatSpring(),
            label = "equity_tf_slide"
        )
        Box(
            modifier = Modifier
                .width(segWidthDp)
                .fillMaxHeight()
                .graphicsLayer { translationX = tx.value }
                .clip(CircleShape)
                .background(BullishEmerald)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            entries.forEach { tf ->
                val isActive = tf == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable { onSelect(tf) }
                        .testTag("equity_tf_${tf.label}")
                ) {
                    Text(
                        text = tf.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) OnBullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
