package com.sidecandle.app.ui.broker

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.tabular

/**
 * Smooth Royal Blue live floating P&L area chart with interactive tap inspection
 * for 04 | Open & Hedges.
 */
@Composable
fun FloatingPnlAreaChart(
    points: List<Double>,
    labels: List<String>,
    currentPnlUsd: Double,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    val safePoints = remember(points, currentPnlUsd) {
        if (points.size >= 2) points else listOf(0.0, currentPnlUsd * 0.4, currentPnlUsd * 0.7, currentPnlUsd)
    }
    var selectedIdx by remember(safePoints) { mutableIntStateOf((safePoints.size - 1).coerceAtLeast(0)) }
    val clampedIdx = selectedIdx.coerceIn(0, safePoints.lastIndex)
    val selectedValue = safePoints[clampedIdx]
    val animAlpha by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(420, easing = MotionTokens.EaseOutCurve),
        label = "pnl_area_alpha"
    )
    val lineColor = palette.royalBlue

    FintechCard(modifier = modifier, contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Live Floating P&L",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Surface(
                shape = CircleShape,
                color = palette.heroNavyStart
            ) {
                Text(
                    text = "Floating: ${HedgeBotEngine.formatSignedUsd(selectedValue)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .pointerInput(safePoints) {
                    detectTapGestures { offset ->
                        if (size.width > 0 && safePoints.size > 1) {
                            val ratio = (offset.x / size.width).coerceIn(0f, 1f)
                            selectedIdx = (ratio * (safePoints.size - 1)).toInt().coerceIn(0, safePoints.lastIndex)
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val minV = safePoints.minOrNull() ?: 0.0
                val maxV = safePoints.maxOrNull() ?: 1.0
                val span = (maxV - minV).takeIf { it > 1e-4 } ?: 1.0
                val stepX = size.width / (safePoints.size - 1).coerceAtLeast(1)

                val linePath = Path()
                val fillPath = Path()
                val coords = mutableListOf<Offset>()
                safePoints.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val norm = ((v - minV) / span).toFloat().coerceIn(0f, 1f)
                    val y = size.height * 0.84f - norm * (size.height * 0.68f)
                    coords.add(Offset(x, y))
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        val prev = coords[idx - 1]
                        val cx = (prev.x + x) / 2f
                        linePath.cubicTo(cx, prev.y, cx, y, x, y)
                        fillPath.cubicTo(cx, prev.y, cx, y, x, y)
                    }
                }
                fillPath.lineTo(size.width, size.height)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lineColor.copy(alpha = 0.24f * animAlpha),
                            lineColor.copy(alpha = 0.02f)
                        )
                    )
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val activePt = coords.getOrNull(clampedIdx)
                if (activePt != null) {
                    drawLine(
                        color = lineColor.copy(alpha = 0.35f),
                        start = Offset(activePt.x, 0f),
                        end = Offset(activePt.x, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(color = Color.White, radius = 6.dp.toPx(), center = activePt)
                    drawCircle(color = lineColor, radius = 4.dp.toPx(), center = activePt)
                }
            }
        }

        if (labels.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                labels.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted
                    )
                }
            }
        }
    }
}

enum class OpenTradesFilter(val label: String) {
    ALL("All"),
    HEDGED("Hedged"),
    BOTS("Bots"),
    MANUAL("Manual")
}

@Composable
fun OpenFilterPillsRow(
    selected: OpenTradesFilter,
    allCount: Int,
    hedgedCount: Int,
    botsCount: Int,
    manualCount: Int,
    onSelect: (OpenTradesFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OpenTradesFilter.entries.forEach { filter ->
            val isSelected = selected == filter
            val label = when (filter) {
                OpenTradesFilter.ALL -> "All ($allCount)"
                OpenTradesFilter.HEDGED -> "Hedged ($hedgedCount)"
                OpenTradesFilter.BOTS -> "Bots ($botsCount)"
                OpenTradesFilter.MANUAL -> "Manual ($manualCount)"
            }
            Surface(
                shape = CircleShape,
                color = if (isSelected) palette.royalBlue else palette.cardSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) palette.royalBlue else palette.hairline
                ),
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(filter) }
                    .testTag("open_filter_${filter.name.lowercase()}")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) {
                            if (palette.isDark) Color(0xFF002E6A) else Color.White
                        } else {
                            palette.textSecondary
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}
