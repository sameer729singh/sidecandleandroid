package com.sidecandle.app.ui.history

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.analytics.SnapshotCandleBar
import com.sidecandle.app.analytics.TradeSnapshotCodec
import com.sidecandle.app.db.TradeSnapshotEntity
import com.sidecandle.app.ui.components.tabular
import kotlin.math.abs

@Composable
fun TradeSnapshotPreviewSection(
    snapshot: TradeSnapshotEntity?,
    modifier: Modifier = Modifier
) {
    if (snapshot == null) {
        Surface(
            color = com.example.ui.theme.SideCandleTheme.palette.inputSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, com.example.ui.theme.SideCandleTheme.palette.hairline),
            modifier = modifier.fillMaxWidth()
        ) {
            Text(
                text = "Auto-snapshot will attach automatically on future trades for this symbol.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(14.dp)
            )
        }
        return
    }

    var mode by remember(snapshot.tradeKey) { mutableIntStateOf(0) } // 0 = Entry, 1 = Exit
    var showZoom by remember { mutableStateOf(false) }

    val entryBars = remember(snapshot.entryCandlesJson) { TradeSnapshotCodec.decode(snapshot.entryCandlesJson) }
    val exitBars = remember(snapshot.exitCandlesJson) { TradeSnapshotCodec.decode(snapshot.exitCandlesJson) }
    val hasExit = exitBars.isNotEmpty()
    val activeBars = if (mode == 1 && hasExit) exitBars else entryBars

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    text = "Chart Snapshot (${snapshot.timeframe})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0 to "Entry", 1 to "Exit").forEach { (idx, label) ->
                    val enabled = idx == 0 || hasExit
                    val active = mode == idx && enabled
                    Surface(
                        onClick = { if (enabled) mode = idx },
                        shape = CircleShape,
                        color = if (active) BullishEmerald.copy(alpha = 0.16f) else com.example.ui.theme.SideCandleTheme.palette.inputSurface,
                        border = BorderStroke(
                            0.9.dp,
                            if (active) BullishEmerald.copy(alpha = 0.6f) else com.example.ui.theme.SideCandleTheme.palette.hairline
                        )
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                active -> BullishEmerald
                                enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(com.example.ui.theme.SideCandleTheme.palette.inputSurface)
                .clickable(enabled = activeBars.isNotEmpty()) { showZoom = true }
        ) {
            if (activeBars.isEmpty()) {
                Text(
                    text = "Price coordinates saved (Entry ${SmartAlertEngine.formatPrice(snapshot.entryPrice)})",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                SnapshotCandleCanvas(
                    bars = activeBars,
                    entryPrice = snapshot.entryPrice,
                    exitPrice = snapshot.exitPrice,
                    stopLoss = snapshot.stopLoss,
                    takeProfit = snapshot.takeProfit,
                    modifier = Modifier.fillMaxSize().padding(10.dp)
                )
                Surface(
                    shape = CircleShape,
                    color = com.example.ui.theme.SideCandleTheme.palette.cardSurface.copy(alpha = 0.9f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ZoomIn,
                            contentDescription = "Zoom snapshot",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Zoom",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Price coordinate legend
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LegendText("E", snapshot.entryPrice, DiagnosticCyan)
            snapshot.exitPrice?.let { LegendText("X", it, GoldAmber) }
            snapshot.stopLoss?.let { LegendText("SL", it, BearishCrimson) }
            snapshot.takeProfit?.let { LegendText("TP", it, BullishEmerald) }
        }
    }

    if (showZoom && activeBars.isNotEmpty()) {
        Dialog(
            onDismissRequest = { showZoom = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = com.example.ui.theme.SideCandleTheme.palette.cardSurface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, com.example.ui.theme.SideCandleTheme.palette.hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${snapshot.symbol} ${snapshot.direction} — ${if (mode == 1 && hasExit) "Exit" else "Entry"} (${snapshot.timeframe})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(onClick = { showZoom = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close zoom")
                        }
                    }
                    SnapshotCandleCanvas(
                        bars = activeBars,
                        entryPrice = snapshot.entryPrice,
                        exitPrice = snapshot.exitPrice,
                        stopLoss = snapshot.stopLoss,
                        takeProfit = snapshot.takeProfit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LegendText("Entry", snapshot.entryPrice, DiagnosticCyan)
                        snapshot.exitPrice?.let { LegendText("Exit", it, GoldAmber) }
                        snapshot.stopLoss?.let { LegendText("SL", it, BearishCrimson) }
                        snapshot.takeProfit?.let { LegendText("TP", it, BullishEmerald) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendText(label: String, price: Double, color: Color) {
    Text(
        text = "$label ${SmartAlertEngine.formatPrice(price)}",
        style = MaterialTheme.typography.labelSmall.tabular(),
        fontFamily = JetBrainsMonoFontFamily,
        color = color
    )
}

@Composable
private fun SnapshotCandleCanvas(
    bars: List<SnapshotCandleBar>,
    entryPrice: Double,
    exitPrice: Double?,
    stopLoss: Double?,
    takeProfit: Double?,
    modifier: Modifier = Modifier
) {
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }
    Canvas(modifier = modifier) {
        if (bars.isEmpty() || size.width <= 4f || size.height <= 4f) return@Canvas
        val w = size.width
        val h = size.height

        var minP = bars.minOf { it.low }
        var maxP = bars.maxOf { it.high }
        listOfNotNull(entryPrice, exitPrice, stopLoss, takeProfit).forEach { p ->
            if (p > 0.0) {
                if (p < minP) minP = p
                if (p > maxP) maxP = p
            }
        }
        val pad = ((maxP - minP) * 0.08).coerceAtLeast(0.01)
        minP -= pad
        maxP += pad
        val range = (maxP - minP).coerceAtLeast(0.01)

        fun yFor(price: Double): Float = h - (((price - minP) / range).toFloat() * h)

        val step = w / bars.size.toFloat()
        val bodyW = (step * 0.58f).coerceAtLeast(2f)

        bars.forEachIndexed { idx, bar ->
            val cx = step * idx + step / 2f
            val isBull = bar.close >= bar.open
            val col = if (isBull) BullishEmerald else BearishCrimson
            drawLine(col, Offset(cx, yFor(bar.high)), Offset(cx, yFor(bar.low)), strokeWidth = 1.6f)
            val top = yFor(maxOf(bar.open, bar.close))
            val bot = yFor(minOf(bar.open, bar.close))
            drawRect(
                color = col,
                topLeft = Offset(cx - bodyW / 2f, top),
                size = Size(bodyW, (bot - top).coerceAtLeast(2f))
            )
        }

        if (entryPrice > 0.0) {
            val y = yFor(entryPrice)
            drawLine(DiagnosticCyan, Offset(0f, y), Offset(w, y), strokeWidth = 2f, pathEffect = dash)
        }
        exitPrice?.takeIf { it > 0.0 }?.let { ep ->
            val y = yFor(ep)
            drawLine(GoldAmber, Offset(0f, y), Offset(w, y), strokeWidth = 2f, pathEffect = dash)
        }
        stopLoss?.takeIf { it > 0.0 }?.let { sl ->
            val y = yFor(sl)
            drawLine(BearishCrimson, Offset(0f, y), Offset(w, y), strokeWidth = 1.8f, pathEffect = dash)
        }
        takeProfit?.takeIf { it > 0.0 }?.let { tp ->
            val y = yFor(tp)
            drawLine(BullishEmerald, Offset(0f, y), Offset(w, y), strokeWidth = 1.8f, pathEffect = dash)
        }
    }
}
