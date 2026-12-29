package com.sidecandle.app.ui.ematrendline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.customstrategy.DatasetSummary
import com.sidecandle.app.ematrendline.BacktestParams
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.TerminalCard
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmaTrendlineBacktestTab(
    state: EmaTrendlineRuntimeState,
    availableDatasets: List<DatasetSummary>,
    activeChartCandlesCount: Int,
    defaultEquityUsd: Double,
    onRunBacktest: (BacktestParams, String) -> Unit,
    onCancelBacktest: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedDataset by remember { mutableStateOf("ACTIVE_15M") }
    var equityText by remember {
        mutableStateOf(if (defaultEquityUsd > 0.0) defaultEquityUsd.toInt().coerceAtLeast(1000).toString() else "10000")
    }
    var spreadText by remember { mutableStateOf("25") }
    var commText by remember { mutableStateOf("7") }
    var slippageText by remember { mutableStateOf("5") }
    var daysWindow by remember { mutableStateOf<Int?>(null) } // null = all loaded bars

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TerminalCard {
            Text("Backtest Engine (No Look-Ahead)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = "Runs chronologically bar-by-bar using non-repainting confirmed pivots, spread, commission, and slippage.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = selectedDataset == "ACTIVE_15M",
                    onClick = { selectedDataset = "ACTIVE_15M" },
                    label = { Text("Active 15m ($activeChartCandlesCount bars)") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                availableDatasets.forEach { ds ->
                    FilterChip(
                        selected = selectedDataset == ds.datasetLabel,
                        onClick = { selectedDataset = ds.datasetLabel },
                        label = { Text("${ds.datasetLabel} (${ds.candleCount})") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null to "All Bars", 7 to "7D", 30 to "30D", 90 to "90D").forEach { (days, lbl) ->
                    FilterChip(
                        selected = daysWindow == days,
                        onClick = { daysWindow = days },
                        label = { Text(lbl) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = equityText,
                    onValueChange = { equityText = it },
                    label = { Text("Start Equity $") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = spreadText,
                    onValueChange = { spreadText = it },
                    label = { Text("Spread (pts)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = commText,
                    onValueChange = { commText = it },
                    label = { Text("Comm ($/lot)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = slippageText,
                    onValueChange = { slippageText = it },
                    label = { Text("Slippage (pts)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.isBacktesting) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = BullishEmerald)
                    Text("Running deterministic backtest...", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onCancelBacktest, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Cancel")
                    }
                }
            } else {
                Button(
                    onClick = {
                        val now = System.currentTimeMillis()
                        val startMs = daysWindow?.let { now - it * 86_400_000L }
                        onRunBacktest(
                            BacktestParams(
                                startTimeMs = startMs,
                                endTimeMs = null,
                                startingEquityUsd = equityText.toDoubleOrNull()?.coerceAtLeast(100.0) ?: 10_000.0,
                                spreadPoints = spreadText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 25.0,
                                commissionPerLotUsd = commText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 7.0,
                                slippagePoints = slippageText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 5.0
                            ),
                            selectedDataset
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("etb_run_backtest_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Run Backtest", fontWeight = FontWeight.Bold)
                }
            }

            state.backtestError?.let {
                Text(it, color = BearishCrimson, style = MaterialTheme.typography.bodySmall)
            }
        }

        val report = state.latestBacktest
        if (report != null && report.errorMessage == null) {
            val s = report.stats
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCell(
                        label = "Net Profit",
                        value = String.format(Locale.US, "%+.2f", s.netProfitUsd),
                        valueColor = if (s.netProfitUsd >= 0) BullishEmerald else BearishCrimson,
                        supportingText = "End $${String.format(Locale.US, "%,.0f", report.endingEquityUsd)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Win Rate",
                        value = String.format(Locale.US, "%.1f%%", s.winRatePercent),
                        supportingText = "${s.winningTrades}W / ${s.losingTrades}L (${s.totalTrades})",
                        valueColor = DiagnosticCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCell(
                        label = "Profit Factor",
                        value = String.format(Locale.US, "%.2f", s.profitFactor),
                        valueColor = GoldAmber,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Max Drawdown",
                        value = String.format(Locale.US, "%.2f%%", s.maxDrawdownPercent),
                        supportingText = "-$${String.format(Locale.US, "%.2f", s.maxDrawdownUsd)}",
                        valueColor = BearishCrimson,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCell(
                        label = "Expectancy",
                        value = String.format(Locale.US, "%+.2f$", s.expectancyUsd),
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Avg R-Multiple",
                        value = String.format(Locale.US, "%+.2fR", s.avgRMultiple),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Equity Curve Canvas
            if (report.equityCurve.size >= 2) {
                TerminalCard {
                    Text("Equity Curve (${report.barsEvaluated} bars)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    EquityCurveChart(
                        points = report.equityCurve,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .background(com.example.ui.theme.SideCandleTheme.palette.inputSurface, RoundedCornerShape(12.dp))
                            .padding(8.dp)
                    )
                }
            }

            // Rejection summary
            if (report.rejectionSummary.isNotEmpty()) {
                TerminalCard {
                    Text("Filter Rejection Breakdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    report.rejectionSummary.entries.sortedByDescending { it.value }.take(8).forEach { (reason, count) ->
                        KeyValueRow(reason, "$count bars")
                    }
                }
            }

            // Trade Replay List
            if (report.trades.isNotEmpty()) {
                TerminalCard {
                    Text("Backtest Trades (${report.trades.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    report.trades.asReversed().take(25).forEach { t ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${t.direction} ${t.initialLotSize} • ${t.exitReason}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    String.format(Locale.US, "%.2f → %.2f (%.2fR)", t.entryPrice, t.exitPrice ?: t.entryPrice, t.rMultiple),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                String.format(Locale.US, "%+.2f$", t.realizedPnlUsd),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (t.realizedPnlUsd >= 0) BullishEmerald else BearishCrimson
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    }
                }
            }
        }
    }
}

@Composable
private fun EquityCurveChart(
    points: List<Double>,
    modifier: Modifier = Modifier
) {
    val lineColor = if (points.last() >= points.first()) BullishEmerald else BearishCrimson
    Canvas(modifier = modifier) {
        val minV = points.minOrNull() ?: return@Canvas
        val maxV = points.maxOrNull() ?: return@Canvas
        val span = (maxV - minV).coerceAtLeast(1.0)
        val path = Path()
        val fill = Path()
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)

        points.forEachIndexed { idx, v ->
            val x = idx * stepX
            val norm = ((v - minV) / span).toFloat()
            val y = size.height * (1f - norm)
            if (idx == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, size.height)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(size.width, size.height)
        fill.close()

        val startY = size.height * (1f - ((points.first() - minV) / span).toFloat())
        drawLine(Color(0xFF1F2A38), Offset(0f, startY), Offset(size.width, startY), 1.dp.toPx())
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f)))
        )
        drawPath(path = path, color = lineColor, style = Stroke(width = 2.dp.toPx()))
    }
}
