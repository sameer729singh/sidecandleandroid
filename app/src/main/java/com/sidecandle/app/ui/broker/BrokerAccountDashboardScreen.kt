package com.sidecandle.app.ui.broker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import java.util.Locale

/**
 * Unified Exness Account overview (read-only telemetry).
 * Paper wallet balance/leverage customization & reset controls have been removed.
 * Connection management lives under Settings -> Exness Connection.
 */
@Composable
fun BrokerAccountDashboardScreen(
    state: SideCandleUiState,
    onRefreshAccount: () -> Unit,
    onOpenManualTrade: () -> Unit,
    onOpenAutoTrade: () -> Unit,
    onOpenLivePositions: () -> Unit,
    onOpenExnessSettings: () -> Unit = {},
    onOpenExnessReadOnly: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val account = state.brokerAccount
    val isConnected = account.connected
    val floatingColor = when {
        account.floatingPnlUsd > 0.0 -> BullishEmerald
        account.floatingPnlUsd < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val closedPnlColor = when {
        account.closedPnlUsd > 0.0 -> BullishEmerald
        account.closedPnlUsd < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp)
            .testTag("broker_account_dashboard_screen"),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "broker_account_overview") {
            TerminalCard(
                borderColor = if (isConnected) BullishEmerald.copy(alpha = 0.45f) else BearishCrimson.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isConnected) account.accountName else "Exness Disconnected",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isConnected) {
                                "#${account.accountId} • Leverage 1:${account.leverage}"
                            } else {
                                "Configure connection in Settings → Exness Connection"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(
                        label = if (isConnected) account.executionMode.shortBadge else "DISCONNECTED",
                        containerColor = if (isConnected) BullishEmeraldContainer else BearishCrimsonContainer,
                        contentColor = if (isConnected) BullishEmerald else BearishCrimson,
                        leadingIcon = Icons.Filled.AccountBalanceWallet
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Total Equity",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (isConnected) "$${String.format(Locale.US, "%,.2f", account.equity)}" else "--",
                        style = MaterialTheme.typography.displaySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "Balance",
                        value = if (isConnected) "$${String.format(Locale.US, "%,.2f", account.balance)}" else "--",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Floating P/L",
                        value = if (isConnected) String.format(Locale.US, "%+.2f", account.floatingPnlUsd) else "--",
                        valueColor = floatingColor,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenExnessSettings,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("account_open_exness_settings_button")
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Exness Settings", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onRefreshAccount,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(0.8f)
                            .heightIn(min = 48.dp)
                            .testTag("account_refresh_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenManualTrade,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("account_open_manual_trade_button")
                    ) {
                        Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Trade")
                    }
                    OutlinedButton(
                        onClick = onOpenAutoTrade,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("account_open_auto_trade_button")
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Bots")
                    }
                }

                OutlinedButton(
                    onClick = onOpenExnessReadOnly,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.9.dp, DiagnosticCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("account_open_exness_readonly_button")
                ) {
                    Icon(Icons.Filled.CloudQueue, contentDescription = null, tint = DiagnosticCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exness Demo (Read-Only JSON)", color = DiagnosticCyan, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }

        item(key = "broker_margin_performance") {
            TerminalCard {
                Text(
                    text = "Margin & Realized Deals",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "Free Margin",
                        value = if (isConnected) "$${String.format(Locale.US, "%,.2f", account.freeMargin)}" else "--",
                        valueColor = DiagnosticCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Used Margin",
                        value = if (isConnected) "$${String.format(Locale.US, "%,.2f", account.usedMargin)}" else "--",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "Realized P/L",
                        value = if (isConnected) String.format(Locale.US, "%+.2f", account.closedPnlUsd) else "--",
                        valueColor = closedPnlColor,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Open Positions",
                        value = if (isConnected) account.openPositionsCount.toString() else "--",
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    thickness = 0.8.dp
                )
                KeyValueRow(
                    "Margin Level",
                    when {
                        !isConnected -> "--"
                        account.usedMargin > 0.0 && account.marginLevel != null -> "${String.format(Locale.US, "%.1f", account.marginLevel)}%"
                        else -> "Healthy"
                    }
                )
                if (account.openPositionsCount > 0) {
                    OutlinedButton(
                        onClick = onOpenLivePositions,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("account_open_positions_button")
                    ) {
                        Text("Manage Open Exness Trades (${account.openPositionsCount})")
                    }
                }
            }
        }
    }
}
