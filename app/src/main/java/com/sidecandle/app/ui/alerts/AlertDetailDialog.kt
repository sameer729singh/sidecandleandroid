package com.sidecandle.app.ui.alerts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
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
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.alerts.AlertAckStatus
import com.sidecandle.app.alerts.AlertPriority
import com.sidecandle.app.alerts.AlertSource
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.alerts.TradingAlertType
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.StatusBadge
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun AlertDetailDialog(
    alert: TradingAlertEntity,
    onDismissDialog: () -> Unit,
    onAcknowledge: (Long) -> Unit,
    onDismissAlert: (Long) -> Unit,
    onViewChart: () -> Unit,
    onDelete: (Long) -> Unit
) {
    val alertType = TradingAlertType.fromRaw(alert.alertType)
    val priority = AlertPriority.fromRaw(alert.priority)
    val status = AlertAckStatus.fromRaw(alert.status)
    val source = AlertSource.fromRaw(alert.source)
    val formatter = remember {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }

    val (accent, badgeBg) = when (alertType) {
        TradingAlertType.BUY -> BullishEmerald to BullishEmeraldContainer
        TradingAlertType.SELL -> BearishCrimson to BearishCrimsonContainer
        TradingAlertType.WARNING -> GoldAmber to GoldAmberContainer
        TradingAlertType.INFORMATION -> DiagnosticCyan to DiagnosticCyanContainer
    }

    AlertDialog(
        onDismissRequest = onDismissDialog,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = alertType.badge,
                        containerColor = badgeBg,
                        contentColor = accent,
                        showDot = true
                    )
                    StatusBadge(
                        label = priority.label.uppercase(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                    StatusBadge(
                        label = status.label,
                        containerColor = when (status) {
                            AlertAckStatus.ACKNOWLEDGED -> BullishEmeraldContainer
                            AlertAckStatus.DISMISSED -> MaterialTheme.colorScheme.surfaceContainerHigh
                            AlertAckStatus.NEW -> GoldAmberContainer
                        },
                        contentColor = when (status) {
                            AlertAckStatus.ACKNOWLEDGED -> BullishEmerald
                            AlertAckStatus.DISMISSED -> MaterialTheme.colorScheme.onSurfaceVariant
                            AlertAckStatus.NEW -> GoldAmber
                        }
                    )
                }
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "TRIGGER EXPLANATION",
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = alert.reason.ifBlank { "No additional explanation." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                KeyValueRow(
                    label = "Instrument / TF",
                    value = "${alert.instrument} • ${alert.timeframe}"
                )
                KeyValueRow(
                    label = "Detected Price",
                    value = alert.detectedPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "Not available",
                    valueColor = accent
                )
                if (alert.detectionConfidence > 0f) {
                    KeyValueRow(
                        label = "Confidence",
                        value = "${(alert.detectionConfidence * 100).toInt()}%"
                    )
                }
                KeyValueRow(label = "Strategy", value = alert.strategyName)
                KeyValueRow(label = "Chart", value = alert.chartLabel)
                KeyValueRow(
                    label = "Market Condition",
                    value = alert.marketCondition,
                    valueColor = when {
                        alert.marketCondition.contains("Bullish", ignoreCase = true) -> BullishEmerald
                        alert.marketCondition.contains("Bearish", ignoreCase = true) -> BearishCrimson
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                alert.suggestedEntryPrice?.let { entry ->
                    KeyValueRow(
                        label = "Suggested Entry",
                        value = SmartAlertEngine.formatPrice(entry),
                        valueColor = DiagnosticCyan
                    )
                }
                alert.stopLossPrice?.let { sl ->
                    KeyValueRow(
                        label = "Stop Loss",
                        value = SmartAlertEngine.formatPrice(sl),
                        valueColor = BearishCrimson
                    )
                }
                alert.takeProfitPrice?.let { tp ->
                    KeyValueRow(
                        label = "Take Profit",
                        value = SmartAlertEngine.formatPrice(tp),
                        valueColor = BullishEmerald
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                KeyValueRow(label = "Source", value = source.label)
                KeyValueRow(
                    label = "Detected At",
                    value = formatter.format(Instant.ofEpochMilli(alert.triggeredAtEpochMs))
                )
                alert.actionTakenAtEpochMs?.let { actionTs ->
                    KeyValueRow(
                        label = "Updated At",
                        value = formatter.format(Instant.ofEpochMilli(actionTs))
                    )
                }

                // Quick actions inside detail modal
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onAcknowledge(alert.id)
                            onDismissDialog()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("detail_acknowledge_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Acknowledge",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Acknowledge")
                    }
                    FilledTonalButton(
                        onClick = {
                            onViewChart()
                            onDismissDialog()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = DiagnosticCyanContainer,
                            contentColor = DiagnosticCyan
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("detail_view_chart_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CandlestickChart,
                            contentDescription = "Open Chart",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Chart")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismissAlert(alert.id)
                            onDismissDialog()
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("detail_dismiss_alert_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Mark dismissed",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Dismiss")
                    }
                    OutlinedButton(
                        onClick = {
                            onDelete(alert.id)
                            onDismissDialog()
                        },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = BearishCrimson),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("detail_delete_alert_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete alert",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Delete")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismissDialog,
                modifier = Modifier.testTag("detail_close_button")
            ) {
                Text("Close", fontFamily = JetBrainsMonoFontFamily)
            }
        }
    )
}
