package com.sidecandle.app.ui.monitoring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.marketdata.MarketConnectionState
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ConnectionHealthScreen(
    state: SideCandleUiState,
    onForceReconnect: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val market = state.marketSnapshot
    val health = market.feedHealth
    val formatter = remember {
        DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    val statusColor = when (health.connectionState) {
        MarketConnectionState.CONNECTED_LIVE,
        MarketConnectionState.POLLING_LIVE -> BullishEmerald
        MarketConnectionState.CONNECTING,
        MarketConnectionState.RECONNECTING -> GoldAmber
        MarketConnectionState.DISCONNECTED,
        MarketConnectionState.ERROR -> BearishCrimson
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp),
        contentPadding = PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "feed_health_overview") {
            TerminalCard(borderColor = statusColor.copy(alpha = 0.45f)) {
                SectionHeader(
                    title = "Market Feed & Engine Health",
                    subtitle = "${market.symbol} • ${market.timeframe.label} • Real-time telemetry",
                    icon = Icons.Filled.NetworkCheck,
                    iconTint = statusColor,
                    trailing = {
                        StatusBadge(
                            label = health.connectionState.label,
                            containerColor = when (health.connectionState) {
                                MarketConnectionState.CONNECTED_LIVE,
                                MarketConnectionState.POLLING_LIVE -> BullishEmeraldContainer
                                MarketConnectionState.DISCONNECTED,
                                MarketConnectionState.ERROR -> BearishCrimsonContainer
                                else -> GoldAmberContainer
                            },
                            contentColor = statusColor
                        )
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "Latency",
                        value = if (health.latencyMs > 0) "${health.latencyMs} ms" else "--",
                        accentColor = DiagnosticCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Reconnects",
                        value = health.reconnectAttempts.toString(),
                        accentColor = GoldAmber,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Gaps Fixed",
                        value = health.missingCandlesRecovered.toString(),
                        accentColor = BullishEmerald,
                        modifier = Modifier.weight(1f)
                    )
                }

                KeyValueRow("Active Provider", health.activeProviderName)
                KeyValueRow("Stream Protocol", if (health.isWebSocketStream) "WebSocket (Real-Time)" else "HTTPS Live Poll + REST")
                KeyValueRow("Candles Loaded", market.candles.size.toString())
                KeyValueRow("Rejected Invalid Ticks", health.rejectedTicksCount.toString())
                KeyValueRow(
                    "Last Verified Tick",
                    if (health.lastTickEpochMs > 0L) formatter.format(Instant.ofEpochMilli(health.lastTickEpochMs)) else "Waiting..."
                )
                KeyValueRow(
                    "Strategy Engine",
                    state.monitorState.statusBadgeLabel(health),
                    valueColor = if (state.monitorState.isEffectivelyActive(health)) BullishEmerald else GoldAmber
                )
                KeyValueRow("Evaluation Mode", state.monitorState.evaluationModeLabel)
                KeyValueRow("Order Lifecycle", state.lastOrderLifecycleState)
                health.errorMessage?.let { err ->
                    KeyValueRow("Last Feed Error", err, valueColor = BearishCrimson)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onForceReconnect,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("connection_health_reconnect_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Force reconnect", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Force Reconnect", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onClearLogs,
                        shape = CircleShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("connection_health_clear_logs_button")
                    ) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear logs", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }
        }

        item(key = "diagnostic_logs_header") {
            SectionHeader(
                title = "Engine Diagnostic Logs (${state.diagnosticLogs.size})",
                subtitle = "Feed reconnects, gap recovery, strategy locks & broker lifecycle events",
                icon = Icons.Filled.Terminal,
                iconTint = DiagnosticCyan
            )
        }

        if (state.diagnosticLogs.isEmpty()) {
            item(key = "diagnostic_logs_empty") {
                EmptyStateCard(
                    icon = Icons.Filled.Terminal,
                    title = "No Diagnostic Events Yet",
                    description = "Feed status updates, gap recoveries, and strategy engine logs are persisted here automatically."
                )
            }
        } else {
            items(state.diagnosticLogs.take(80), key = { it.id }) { log ->
                val sevColor = when (log.severity.uppercase()) {
                    "ERROR" -> BearishCrimson
                    "WARN" -> GoldAmber
                    else -> DiagnosticCyan
                }
                TerminalCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "[${log.category}] ${log.symbol} ${log.timeframe}".trim(),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = sevColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = formatter.format(Instant.ofEpochMilli(log.timestampEpochMs)),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = log.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
