package com.sidecandle.app.ui.ematrendline

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.TerminalCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun EmaTrendlineHistoryTab(
    state: EmaTrendlineRuntimeState,
    onRequestClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault()) }
    val s = state.stats

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricCell(
                    label = "Total Trades",
                    value = s.totalTrades.toString(),
                    supportingText = "${s.winningTrades}W / ${s.losingTrades}L",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "Win Rate",
                    value = String.format(Locale.US, "%.1f%%", s.winRatePercent),
                    valueColor = DiagnosticCyan,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricCell(
                    label = "Net P/L",
                    value = String.format(Locale.US, "%+.2f$", s.netProfitUsd),
                    valueColor = if (s.netProfitUsd >= 0) BullishEmerald else BearishCrimson,
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "Profit Factor",
                    value = String.format(Locale.US, "%.2f", s.profitFactor),
                    supportingText = String.format(Locale.US, "Avg %+.2fR", s.avgRMultiple),
                    valueColor = GoldAmber,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (state.closedTrades.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Filled.History,
                title = "No Closed Bot Trades Yet",
                description = "Run 200 EMA Trendline Breakout in Paper mode to accumulate independent trade statistics and history here.",
                accentColor = BullishEmerald
            )
        } else {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Closed Trades (${state.closedTrades.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = onRequestClearHistory,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("etb_clear_history_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = BearishCrimson)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear", color = BearishCrimson)
                    }
                }
                state.closedTrades.asReversed().forEach { t ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${t.symbol} ${t.direction} ${t.initialLotSize} • ${t.mode.badge}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${dateFmt.format(Instant.ofEpochMilli(t.closedAtMs ?: t.openedAtMs))} • ${t.exitReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                String.format(Locale.US, "%+.2f$", t.realizedPnlUsd),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (t.realizedPnlUsd >= 0) BullishEmerald else BearishCrimson
                            )
                            Text(
                                String.format(Locale.US, "%+.2fR", t.rMultiple),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                }
            }
        }
    }
}
