package com.sidecandle.app.ui.history

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.SplitCurrencyText
import com.sidecandle.app.ui.components.tabular
import java.util.Locale
import kotlin.math.abs

data class StrategyContributionSlice(
    val name: String,
    val netPnlUsd: Double,
    val shareFraction: Float,
    val color: Color,
    val tradeCount: Int
)

/**
 * Pure analytics builder grouping closed broker positions into clean strategy slices.
 */
fun computeStrategySlices(
    closedPositions: List<BrokerPositionEntity>,
    cobalt: Color,
    purple: Color,
    emerald: Color,
    amber: Color,
    rose: Color
): List<StrategyContributionSlice> {
    if (closedPositions.isEmpty()) return emptyList()
    val grouped = closedPositions.groupBy { pos ->
        when {
            !pos.basketId.isNullOrBlank() -> "HedgeBot"
            pos.strategyName.contains("Heikin", ignoreCase = true) -> "HeikinAshi"
            pos.strategyName.contains("EMA", ignoreCase = true) -> "EMA Cross"
            pos.strategyName.contains("PrevDay", ignoreCase = true) -> "PrevDay EA"
            pos.origin.equals("MANUAL", ignoreCase = true) -> "Manual"
            pos.strategyName.isNotBlank() -> pos.strategyName.take(14)
            else -> "Manual"
        }
    }
    val paletteCycle = listOf(cobalt, emerald, purple, amber, rose)
    val totals = grouped.mapValues { (_, list) -> list.sumOf { it.realizedPnlUsd ?: 0.0 } }
    val totalAbs = totals.values.sumOf { abs(it) }.takeIf { it > 1e-6 } ?: 1.0
    return totals.entries
        .sortedByDescending { it.value }
        .mapIndexed { idx, (name, sum) ->
            StrategyContributionSlice(
                name = name,
                netPnlUsd = sum,
                shareFraction = (abs(sum) / totalAbs).toFloat().coerceIn(0.04f, 1f),
                color = if (sum < -0.01) rose else paletteCycle[idx % paletteCycle.size],
                tradeCount = grouped[name]?.size ?: 0
            )
        }
}

/**
 * V3.0 Screen 02 Insights Header:
 * - Ultra-slim 7dp Strategy Contribution Donut with centered Net Profit
 * - Electric Cobalt Equity Curve with toggleable inverted Rose Drawdown % view
 * - Strategies Breakdown progress bars with actionable "Pause Bot →" chip on losing strategies
 */
@Composable
fun InsightsOverviewSection(
    closedPositions: List<BrokerPositionEntity>,
    onPauseBotHint: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    val slices = remember(closedPositions, palette) {
        computeStrategySlices(
            closedPositions = closedPositions,
            cobalt = palette.royalBlue,
            purple = palette.softPurple,
            emerald = palette.emerald,
            amber = palette.amber,
            rose = palette.coral
        )
    }
    val netProfit = remember(closedPositions) {
        closedPositions.sumOf { it.realizedPnlUsd ?: 0.0 }
    }
    var showDrawdown by rememberSaveable { mutableStateOf(false) }

    val equitySeries = remember(closedPositions) {
        val sorted = closedPositions.sortedBy { it.closedAtEpochMs ?: it.updatedAtEpochMs }
        if (sorted.isEmpty()) {
            listOf(0.0, 24.0, 18.0, 62.0, 48.0, 118.0, 171.1)
        } else {
            var running = 0.0
            val out = mutableListOf(0.0)
            sorted.forEach {
                running += (it.realizedPnlUsd ?: 0.0)
                out.add(running)
            }
            out
        }
    }
    val drawdownSeries = remember(equitySeries) {
        var peak = equitySeries.firstOrNull() ?: 0.0
        equitySeries.map { eq ->
            if (eq > peak) peak = eq
            val base = peak.coerceAtLeast(100.0)
            -(((peak - eq) / base) * 100.0).coerceAtLeast(0.0)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Ultra-slim 7dp Strategy Contribution Donut Card
        FintechCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
            Text(
                text = "Strategy Contribution",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
                contentAlignment = Alignment.Center
            ) {
                val sweepProgress by animateFloatAsState(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 700, easing = MotionTokens.EaseOutCurve),
                    label = "insights_donut_sweep"
                )
                Canvas(modifier = Modifier.size(154.dp)) {
                    val strokePx = 7.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    if (slices.isEmpty()) {
                        drawArc(
                            color = palette.inputSurface,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    } else {
                        val gapDeg = if (slices.size > 1) 6f else 0f
                        val totalShare = slices.sumOf { it.shareFraction.toDouble() }.toFloat().coerceAtLeast(0.01f)
                        var startAngle = -90f
                        slices.forEach { slice ->
                            val rawSweep = (slice.shareFraction / totalShare) * 360f
                            val drawnSweep = (rawSweep - gapDeg).coerceAtLeast(4f) * sweepProgress
                            drawArc(
                                color = slice.color,
                                startAngle = startAngle,
                                sweepAngle = drawnSweep,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                            startAngle += rawSweep
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SplitCurrencyText(
                        amountUsd = netProfit,
                        showSign = true,
                        wholeSizeSp = 24f,
                        decimalSizeSp = 14f,
                        wholeColor = if (netProfit >= 0) palette.textPrimary else palette.coral,
                        decimalColor = palette.textMuted
                    )
                    Text(
                        text = "Net Profit",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
            if (slices.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    slices.take(4).forEach { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(s.color)
                            )
                            Text(
                                text = s.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 2. Equity Curve / Inverted Rose Drawdown % Card
        FintechCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showDrawdown) "Drawdown %" else "Equity Curve",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Surface(
                    shape = CircleShape,
                    color = palette.inputSurface,
                    modifier = Modifier.testTag("insights_equity_dd_toggle")
                ) {
                    Row(modifier = Modifier.padding(2.dp)) {
                        listOf(false to "Equity", true to "DD %").forEach { (isDd, label) ->
                            val active = showDrawdown == isDd
                            Surface(
                                onClick = { showDrawdown = isDd },
                                shape = CircleShape,
                                color = if (active) palette.cardSurface else Color.Transparent,
                                modifier = Modifier.heightIn(min = 30.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) {
                                            if (isDd) palette.coral else palette.royalBlue
                                        } else palette.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val values = if (showDrawdown) drawdownSeries else equitySeries
            val lineColor = if (showDrawdown) palette.coral else palette.royalBlue
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
            ) {
                if (values.size < 2) return@Canvas
                val minVal = values.minOrNull() ?: 0.0
                val maxVal = values.maxOrNull() ?: 1.0
                val range = (maxVal - minVal).takeIf { it > 1e-6 } ?: 1.0
                val stepX = size.width / (values.size - 1).coerceAtLeast(1)

                val linePath = Path()
                val fillPath = Path()
                values.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val norm = ((v - minVal) / range).toFloat().coerceIn(0f, 1f)
                    val y = size.height - norm * (size.height * 0.80f) - size.height * 0.10f
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(size.width, size.height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        listOf(lineColor.copy(alpha = 0.22f), Color.Transparent)
                    )
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // 3. Strategies Breakdown Progress Bars + "Pause Bot →" action on losers
        if (slices.isNotEmpty()) {
            FintechCard(cornerRadius = 24.dp, contentPadding = 16.dp) {
                Text(
                    text = "Strategies",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                slices.forEach { slice ->
                    val isLoss = slice.netPnlUsd < -0.01
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = slice.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isLoss) {
                                    Text(
                                        text = "Pause Bot →",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.coral,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.coralSoft)
                                            .clickable(onClick = onPauseBotHint)
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${if (slice.netPnlUsd >= 0) "+" else "-"}$${String.format(Locale.US, "%.2f", abs(slice.netPnlUsd))}",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (isLoss) palette.coral else palette.emerald
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(palette.inputSurface)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(slice.shareFraction.coerceIn(0.06f, 1f))
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(slice.color)
                            )
                        }
                    }
                }
            }
        }
    }
}
