package com.sidecandle.app.ui.ematrendline

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.DiagnosticCyanContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun EmaTrendlineMonitorTab(
    state: EmaTrendlineRuntimeState,
    modifier: Modifier = Modifier
) {
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()) }
    val ind = state.indicators
    val ov = state.overlaySnapshot
    val sym = state.config.symbol
    val dec = when {
        sym.contains("JPY") -> 3
        sym.contains("EUR") || sym.contains("GBP") -> 5
        else -> 2
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Live Decision Status Card
        TerminalCard {
            Text("Live Monitoring Reason", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = state.statusReason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Loaded 15m candles: ${state.candleCountLoaded} • Daily trades: ${state.dailyStats.tradesTaken}/${state.config.maxDailyTrades} • Consec. losses: ${state.dailyStats.consecutiveLosses}/${state.config.maxConsecutiveLosses}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = JetBrainsMonoFontFamily
            )
        }

        // Indicator Telemetry Grid
        if (ind != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCell(
                        label = "EMA ${state.config.emaTrendPeriod}",
                        value = fmt(ind.ema200, dec),
                        supportingText = "Slope ${fmt(ind.ema200SlopeAtrRatio, 2)} ATR",
                        valueColor = BearishCrimson,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "ATR (${state.config.atrPeriod})",
                        value = fmt(ind.atr, dec),
                        supportingText = "Dist ${fmt(ind.distanceFromEma200Atr, 2)} ATR",
                        valueColor = GoldAmber,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricCell(
                        label = "EMA ${state.config.emaFastPeriod}",
                        value = fmt(ind.ema9, dec),
                        valueColor = DiagnosticCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "EMA ${state.config.emaMidPeriod}",
                        value = fmt(ind.ema20, dec),
                        valueColor = BullishEmerald,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Active Trendlines & Pending 1m Confirmation
        TerminalCard {
            Text("Detected Trendlines", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val res = ov?.activeResistance
            val sup = ov?.activeSupport
            if (res == null && sup == null) {
                Text(
                    text = "No valid non-repainting trendline active yet (need ≥${state.config.minTrendlineTouches} confirmed wick pivots).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                res?.let {
                    KeyValueRow("Descending Resistance", "${it.touchCount}T • Line ${fmt(it.currentProjectedPrice, dec)} • Age ${it.ageBars} bars")
                }
                sup?.let {
                    KeyValueRow("Ascending Support", "${it.touchCount}T • Line ${fmt(it.currentProjectedPrice, dec)} • Age ${it.ageBars} bars")
                }
            }
            state.pending1mSetup?.let { pending ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                StatusBadge(
                    label = "PENDING 1M CONFIRM: ${pending.direction}",
                    containerColor = GoldAmberContainer,
                    contentColor = GoldAmber
                )
                Text(
                    text = "Break level ${fmt(pending.breakoutLevel, dec)} • SL ${fmt(pending.initialStopLoss, dec)} • TP1 ${fmt(pending.firstTakeProfit, dec)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFontFamily
                )
            }
        }

        // Active Open Positions
        if (state.openTrades.isNotEmpty()) {
            TerminalCard(borderColor = BullishEmerald.copy(alpha = 0.55f)) {
                Text("Open Bot Positions (${state.openTrades.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                state.openTrades.forEach { t ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.8.dp, if (t.isBuy) BullishEmerald.copy(alpha = 0.4f) else BearishCrimson.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusBadge(
                                    label = "${t.direction} ${t.remainingLotSize} LOT",
                                    containerColor = if (t.isBuy) BullishEmeraldContainer else BearishCrimsonContainer,
                                    contentColor = if (t.isBuy) BullishEmerald else BearishCrimson
                                )
                                StatusBadge(
                                    label = when {
                                        t.partialClosed -> "TP1 BOOKED • TRAIL"
                                        t.breakevenMoved -> "BE LOCKED"
                                        else -> "INITIAL HARD SL"
                                    },
                                    containerColor = DiagnosticCyanContainer,
                                    contentColor = DiagnosticCyan
                                )
                            }
                            Text(
                                text = "Entry ${fmt(t.entryPrice, dec)} • Active SL ${fmt(t.activeStopLoss, dec)} • TP1 ${fmt(t.firstTakeProfit, dec)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily
                            )
                            Text(
                                text = t.entryReason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Chronological Plain-English Decision Log
        TerminalCard {
            Text("Decision & Rejection Log", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (state.decisionLogs.isEmpty()) {
                Text(
                    text = "No decisions recorded yet. Start the bot to inspect bar-by-bar signal evaluations and exact rejection reasons.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                state.decisionLogs.asReversed().take(30).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        val badgeColor = when (entry.category) {
                            "SIGNAL", "TRADE" -> BullishEmerald
                            "REJECTED" -> GoldAmber
                            "RISK" -> BearishCrimson
                            else -> DiagnosticCyan
                        }
                        Text(
                            text = timeFmt.format(Instant.ofEpochMilli(entry.timestampMs)),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.category,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                }
            }
        }
    }
}

private fun fmt(v: Double, digits: Int): String = String.format(Locale.US, "%.${digits}f", v)
