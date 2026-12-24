package com.sidecandle.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.sidecandle.app.alerts.AlertAckStatus
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.alerts.TradingAlertType
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun LazyListScope.alertHistoryItems(
    allAlerts: List<TradingAlertEntity>,
    filteredAlerts: List<TradingAlertEntity>,
    todayTotal: Int,
    todayBuy: Int,
    todaySell: Int,
    searchQuery: String,
    selectedType: TradingAlertType?,
    selectedInstrument: String?,
    selectedStrategy: String?,
    availableInstruments: List<String>,
    availableStrategies: List<String>,
    onSearchQueryChange: (String) -> Unit,
    onSelectType: (TradingAlertType?) -> Unit,
    onSelectInstrument: (String?) -> Unit,
    onSelectStrategy: (String?) -> Unit,
    onOpenAlertSettings: () -> Unit,
    onRequestClearAll: () -> Unit,
    onOpenDetail: (TradingAlertEntity) -> Unit,
    onDeleteAlert: (Long) -> Unit
) {
    item(key = "alerts_header") {
        SectionHeader(
            title = "Alert History (${filteredAlerts.size})",
            subtitle = "Permanent local Room database • Newest to oldest",
            icon = Icons.Filled.NotificationsActive,
            iconTint = BullishEmerald,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = onOpenAlertSettings,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = DiagnosticCyanContainer,
                            contentColor = DiagnosticCyan
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("alerts_open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Alert Settings",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Settings")
                    }
                    if (allAlerts.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onRequestClearAll,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("alerts_clear_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = "Clear all alerts",
                                tint = BearishCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        )
    }

    // Today's Alert KPI Strip
    item(key = "alerts_kpi_strip") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricCell(
                label = "Today",
                value = todayTotal.toString(),
                icon = Icons.Filled.NotificationsActive,
                accentColor = DiagnosticCyan,
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "BUY Today",
                value = todayBuy.toString(),
                valueColor = if (todayBuy > 0) BullishEmerald else MaterialTheme.colorScheme.onSurface,
                icon = Icons.Filled.TrendingUp,
                accentColor = BullishEmerald,
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "SELL Today",
                value = todaySell.toString(),
                valueColor = if (todaySell > 0) BearishCrimson else MaterialTheme.colorScheme.onSurface,
                icon = Icons.Filled.TrendingDown,
                accentColor = BearishCrimson,
                modifier = Modifier.weight(1f)
            )
        }
    }

    // Search Input
    item(key = "alerts_search") {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("Search instrument, strategy, title, or reason...") },
            leadingIcon = {
                Icon(imageVector = Icons.Filled.Search, contentDescription = "Search alerts")
            },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("alerts_search_input")
        )
    }

    // Type Filter Row (ALL / BUY / SELL / WARNING / INFORMATION)
    item(key = "alerts_type_filters") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { onSelectType(null) },
                    modifier = Modifier.testTag("alert_filter_all"),
                    label = { Text("All Types") }
                )
                TradingAlertType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { onSelectType(if (selectedType == type) null else type) },
                        modifier = Modifier.testTag("alert_filter_${type.name.lowercase()}"),
                        label = { Text(type.badge) }
                    )
                }
            }

            if (availableInstruments.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedInstrument == null,
                        onClick = { onSelectInstrument(null) },
                        label = { Text("All Instruments") }
                    )
                    availableInstruments.forEach { symbol ->
                        FilterChip(
                            selected = selectedInstrument == symbol,
                            onClick = { onSelectInstrument(if (selectedInstrument == symbol) null else symbol) },
                            label = { Text(symbol, fontFamily = JetBrainsMonoFontFamily) }
                        )
                    }
                }
            }

            if (availableStrategies.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedStrategy == null,
                        onClick = { onSelectStrategy(null) },
                        label = { Text("All Strategies") }
                    )
                    availableStrategies.forEach { strat ->
                        FilterChip(
                            selected = selectedStrategy == strat,
                            onClick = { onSelectStrategy(if (selectedStrategy == strat) null else strat) },
                            label = { Text(strat) }
                        )
                    }
                }
            }
        }
    }

    if (filteredAlerts.isEmpty()) {
        item(key = "alerts_empty") {
            EmptyStateCard(
                icon = Icons.Filled.NotificationsActive,
                title = if (allAlerts.isEmpty()) "No Detected Alerts Yet" else "No Matching Alerts",
                description = if (allAlerts.isEmpty()) {
                    "Side Candle never generates dummy alerts. Real BUY, SELL, potential entry, SL/TP, trend, and feed health alerts will be saved permanently here as chart monitoring runs."
                } else {
                    "Try clearing your search or switching your alert type, instrument, or strategy filters."
                },
                accentColor = BullishEmerald
            )
        }
    } else {
        items(filteredAlerts, key = { "alert_${it.id}" }) { alert ->
            AlertHistoryCard(
                alert = alert,
                onClick = { onOpenDetail(alert) },
                onDelete = { onDeleteAlert(alert.id) }
            )
        }
    }
}

@Composable
private fun AlertHistoryCard(
    alert: TradingAlertEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val formatter = remember {
        DateTimeFormatter.ofPattern("MMM dd • HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    val type = TradingAlertType.fromRaw(alert.alertType)
    val status = AlertAckStatus.fromRaw(alert.status)

    val (accent, badgeBg) = when (type) {
        TradingAlertType.BUY -> BullishEmerald to BullishEmeraldContainer
        TradingAlertType.SELL -> BearishCrimson to BearishCrimsonContainer
        TradingAlertType.WARNING -> GoldAmber to GoldAmberContainer
        TradingAlertType.INFORMATION -> DiagnosticCyan to DiagnosticCyanContainer
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("alert_history_card_${alert.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accent)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusBadge(
                            label = type.badge,
                            containerColor = badgeBg,
                            contentColor = accent,
                            showDot = true
                        )
                        Text(
                            text = alert.instrument,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                        StatusBadge(
                            label = alert.timeframe,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = DiagnosticCyan
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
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
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("delete_alert_${alert.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete alert",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = alert.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = buildString {
                            append(alert.strategyName)
                            alert.detectedPrice?.let {
                                append(" • ")
                                append(SmartAlertEngine.formatPrice(it))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatter.format(Instant.ofEpochMilli(alert.triggeredAtEpochMs)),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ClearAlertsConfirmDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear All Alert History?") },
        text = {
            Text(
                text = "This permanently deletes all $count stored trading alerts from the local database. Your strategies, charts, and trade history will not be affected.",
                style = MaterialTheme.typography.bodySmall
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson),
                modifier = Modifier.testTag("confirm_clear_alerts_button")
            ) {
                Text("Clear All", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
