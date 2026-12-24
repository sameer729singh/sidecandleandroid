package com.sidecandle.app.ui.autobotresult

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Interactive Forest-Obsidian Equity Curve & Pro Analytics card.
 * Supports tap and horizontal drag scrubbing along every trade point.
 */
@Composable
fun BotEquityCurveCard(
    title: String,
    subtitle: String,
    metrics: BotPerformanceMetrics,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "bot_equity_curve"
) {
    val isPositive = metrics.netProfitLossUsd >= 0.0
    val lineAccent = if (isPositive) BullishEmerald else BearishCrimson
    val points = metrics.points
    var selectedIdx by remember(points) { mutableIntStateOf(-1) }
    val activePoint = points.getOrNull(selectedIdx)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row + interactive scrub callout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (activePoint != null && activePoint.tradeIndex > 0) {
                            "#${activePoint.tradeIndex} ${activePoint.symbol} • ${formatSignedCurrency(activePoint.tradePnlUsd)} • ${activePoint.label}"
                        } else {
                            subtitle
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = if (activePoint != null && activePoint.tradeIndex > 0) JetBrainsMonoFontFamily else null,
                        color = if (activePoint != null && activePoint.tradeIndex > 0) DiagnosticCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    val shownEquity = activePoint?.cumulativeEquityUsd ?: metrics.endingEquityUsd
                    Text(
                        text = "$${String.format(Locale.US, "%,.2f", shownEquity)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (activePoint != null) DiagnosticCyan else lineAccent
                    )
                    val returnPct = if (metrics.startingEquityUsd > 0.0) {
                        ((shownEquity - metrics.startingEquityUsd) / metrics.startingEquityUsd) * 100.0
                    } else {
                        0.0
                    }
                    Text(
                        text = String.format(Locale.US, "%+.2f%%", returnPct),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = if (returnPct >= 0.0) BullishEmerald else BearishCrimson
                    )
                }
            }

            // Interactive Canvas Equity Curve
            if (metrics.totalTrades == 0 || points.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerLowest,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Equity curve appears automatically as soon as bots record trades.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                val minEq = remember(points) { points.minOf { it.cumulativeEquityUsd } }
                val maxEq = remember(points) { points.maxOf { it.cumulativeEquityUsd } }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .background(
                            com.example.ui.theme.SideCandleTheme.palette.inputSurface,
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .testTag("${testTagPrefix}_canvas")
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(points) {
                                detectTapGestures { offset ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val idx = ((offset.x / w) * (points.lastIndex))
                                        .roundToInt()
                                        .coerceIn(0, points.lastIndex)
                                    selectedIdx = if (selectedIdx == idx) -1 else idx
                                }
                            }
                            .pointerInput(points) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val idx = ((change.position.x / w) * (points.lastIndex))
                                            .roundToInt()
                                            .coerceIn(0, points.lastIndex)
                                        selectedIdx = idx
                                    }
                                )
                            }
                    ) {
                        val padTop = 10.dp.toPx()
                        val padBottom = 10.dp.toPx()
                        val plotH = (size.height - padTop - padBottom).coerceAtLeast(16f)
                        val plotW = size.width.coerceAtLeast(16f)

                        val span = (maxEq - minEq).takeIf { it > 1e-4 } ?: (abs(maxEq) * 0.02).coerceAtLeast(25.0)
                        val lowBound = minEq - span * 0.12
                        val highBound = maxEq + span * 0.12
                        val range = (highBound - lowBound).coerceAtLeast(1e-4)

                        fun xOf(index: Int): Float =
                            if (points.size <= 1) plotW / 2f else (index.toFloat() / points.lastIndex) * plotW

                        fun yOf(eq: Double): Float {
                            val norm = ((eq - lowBound) / range).toFloat()
                            return padTop + plotH * (1f - norm)
                        }

                        // Subtle horizontal gridlines
                        val gridColor = Color(0xFF1A2330)
                        for (g in 0..2) {
                            val gy = padTop + plotH * (g / 2f)
                            drawLine(gridColor, Offset(0f, gy), Offset(plotW, gy), strokeWidth = 1f)
                        }

                        // Baseline dashed line at starting equity
                        val baseY = yOf(metrics.startingEquityUsd)
                        drawLine(
                            color = Color(0xFF5A677A),
                            start = Offset(0f, baseY),
                            end = Offset(plotW, baseY),
                            strokeWidth = 1.2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                        )

                        // Equity line & vertical gradient fill
                        val linePath = Path()
                        points.forEachIndexed { idx, pt ->
                            val x = xOf(idx)
                            val y = yOf(pt.cumulativeEquityUsd)
                            if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                        }
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(xOf(points.lastIndex), padTop + plotH)
                            lineTo(xOf(0), padTop + plotH)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(lineAccent.copy(alpha = 0.30f), Color.Transparent),
                                startY = padTop,
                                endY = padTop + plotH
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = lineAccent,
                            style = Stroke(
                                width = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        // End point dot
                        val lastX = xOf(points.lastIndex)
                        val lastY = yOf(points.last().cumulativeEquityUsd)
                        drawCircle(lineAccent.copy(alpha = 0.28f), radius = 6.dp.toPx(), center = Offset(lastX, lastY))
                        drawCircle(lineAccent, radius = 3.dp.toPx(), center = Offset(lastX, lastY))

                        // Active scrub crosshair
                        if (selectedIdx in points.indices) {
                            val pt = points[selectedIdx]
                            val cx = xOf(selectedIdx)
                            val cy = yOf(pt.cumulativeEquityUsd)
                            drawLine(
                                color = DiagnosticCyan.copy(alpha = 0.85f),
                                start = Offset(cx, 0f),
                                end = Offset(cx, size.height),
                                strokeWidth = 1.4f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                            )
                            drawCircle(DiagnosticCyan.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = Offset(cx, cy))
                            drawCircle(DiagnosticCyan, radius = 3.8.dp.toPx(), center = Offset(cx, cy))
                        }
                    }

                    // Compact High / Low corner labels
                    Text(
                        text = "Hi $${String.format(Locale.US, "%,.0f", maxEq)}",
                        fontSize = 9.sp,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFF8B98AB),
                        modifier = Modifier.align(Alignment.TopEnd)
                    )
                    Text(
                        text = "Lo $${String.format(Locale.US, "%,.0f", minEq)}",
                        fontSize = 9.sp,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFF8B98AB),
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }

            // Pro Analytics 2x2 Metric Grid
            val pfColor = when {
                metrics.totalTrades == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                metrics.profitFactor >= 1.5 -> BullishEmerald
                metrics.profitFactor >= 1.0 -> GoldAmber
                else -> BearishCrimson
            }
            val ddColor = when {
                metrics.maxDrawdownPercent <= 2.0 -> BullishEmerald
                metrics.maxDrawdownPercent <= 8.0 -> GoldAmber
                else -> BearishCrimson
            }
            val expColor = if (metrics.expectancyUsd >= 0.0) BullishEmerald else BearishCrimson
            val streakColor = when {
                metrics.currentStreakLabel.endsWith("W") -> BullishEmerald
                metrics.currentStreakLabel.endsWith("L") -> BearishCrimson
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalyticsMetricTile(
                        label = "Profit Factor",
                        value = metrics.profitFactorDisplay,
                        valueColor = pfColor,
                        modifier = Modifier.weight(1f)
                    )
                    AnalyticsMetricTile(
                        label = "Max Drawdown",
                        value = if (metrics.totalTrades == 0) "—" else String.format(Locale.US, "-%.1f%%", metrics.maxDrawdownPercent),
                        subValue = if (metrics.totalTrades == 0) null else String.format(Locale.US, "-$%.0f", metrics.maxDrawdownUsd),
                        valueColor = ddColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalyticsMetricTile(
                        label = "Expectancy / Trade",
                        value = if (metrics.totalTrades == 0) "—" else formatSignedCurrency(metrics.expectancyUsd),
                        valueColor = expColor,
                        modifier = Modifier.weight(1f)
                    )
                    AnalyticsMetricTile(
                        label = "Current Streak",
                        value = metrics.currentStreakLabel,
                        subValue = if (metrics.totalTrades == 0) null else String.format(Locale.US, "WR %.0f%%", metrics.winRatePercent),
                        valueColor = streakColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (metrics.totalTrades > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Best ${formatSignedCurrency(metrics.bestTradeUsd)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = BullishEmerald
                    )
                    Text(
                        text = "Worst ${formatSignedCurrency(metrics.worstTradeUsd)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = BearishCrimson
                    )
                    Text(
                        text = "${metrics.totalTrades} trades",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Compact 56dp x 24dp sparkline rendered inside each bot row card.
 */
@Composable
fun BotMiniSparkline(
    trades: List<Trade>,
    modifier: Modifier = Modifier
) {
    val curve = remember(trades) {
        if (trades.isEmpty()) {
            listOf(0.0, 0.0)
        } else {
            val ordered = trades.asReversed()
            val out = ArrayList<Double>(ordered.size + 1)
            var sum = 0.0
            out += 0.0
            for (t in ordered) {
                sum += t.profitLossUsd
                out += sum
            }
            out
        }
    }
    val isUp = (curve.lastOrNull() ?: 0.0) >= 0.0
    val strokeColor = if (trades.isEmpty()) Color(0xFF5A677A) else if (isUp) BullishEmerald else BearishCrimson

    Canvas(modifier = modifier.size(width = 56.dp, height = 24.dp)) {
        val minV = curve.minOrNull() ?: 0.0
        val maxV = curve.maxOrNull() ?: 0.0
        val span = (maxV - minV).takeIf { it > 1e-4 } ?: 1.0
        val pad = 3.dp.toPx()
        val plotH = (size.height - pad * 2f).coerceAtLeast(4f)
        val plotW = (size.width - pad * 2f).coerceAtLeast(4f)

        val path = Path()
        curve.forEachIndexed { idx, v ->
            val x = pad + (idx.toFloat() / (curve.size - 1).coerceAtLeast(1)) * plotW
            val norm = ((v - minV) / span).toFloat()
            val y = pad + plotH * (1f - norm)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun AnalyticsMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    subValue: String? = null
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = valueColor,
                    maxLines = 1
                )
                if (!subValue.isNullOrBlank()) {
                    Text(
                        text = subValue,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun formatSignedCurrency(amount: Double): String {
    val sign = if (amount >= 0.0) "+" else "-"
    return String.format(Locale.US, "%s$%.2f", sign, abs(amount))
}
