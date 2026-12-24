package com.sidecandle.app.ui.monitoring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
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
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.TerminalCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun BatteryOemGuideScreen(
    state: SideCandleUiState,
    onOpenBatterySettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val env = state.deviceInfo
    val formatter = remember {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp),
        contentPadding = PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "battery_overview") {
            TerminalCard {
                SectionHeader(
                    title = "Background Data Sync & Battery",
                    subtitle = "${env.manufacturer} ${env.model} • Android ${env.androidRelease}",
                    icon = Icons.Filled.BatteryChargingFull,
                    iconTint = if (state.batteryOptimizationIgnored) BullishEmerald else GoldAmber
                )
                KeyValueRow(
                    "Unrestricted Battery",
                    if (state.batteryOptimizationIgnored) "GRANTED (Recommended)" else "OPTIMIZED (May Sleep Feed)",
                    valueColor = if (state.batteryOptimizationIgnored) BullishEmerald else GoldAmber
                )
                KeyValueRow(
                    "Monitoring Service",
                    "Android dataSync Foreground Service"
                )
                Text(
                    text = "Side Candle uses an official Android dataSync foreground service to keep live market WebSockets and strategy evaluation running while you switch apps. Setting battery mode to Unrestricted prevents OEM task killers (Samsung, Xiaomi, Oppo, Vivo, OnePlus) from pausing live price feeds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onOpenBatterySettings,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BullishEmerald,
                        contentColor = OnBullishEmerald
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("battery_guide_open_settings_button")
                ) {
                    Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Set Unrestricted Battery", fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenNotificationSettings,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Notifications")
                    }
                    OutlinedButton(
                        onClick = onOpenAppInfo,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("App Info")
                    }
                }
            }
        }

        item(key = "service_events_header") {
            SectionHeader(
                title = "Service & Feed Events (${state.diagnosticLogs.size})",
                subtitle = "Recent connection, reconnect, and service lifecycle events",
                icon = Icons.Filled.Terminal,
                iconTint = DiagnosticCyan
            )
        }

        if (state.diagnosticLogs.isEmpty()) {
            item(key = "service_events_empty") {
                EmptyStateCard(
                    icon = Icons.Filled.Terminal,
                    title = "No Service Events Logged",
                    description = "Foreground chart monitoring starts, reconnects, and errors will appear here automatically."
                )
            }
        } else {
            items(state.diagnosticLogs.take(40), key = { it.id }) { record ->
                val color = when (record.severity.uppercase()) {
                    "ERROR" -> BearishCrimson
                    "WARN" -> GoldAmber
                    else -> DiagnosticCyan
                }
                TerminalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "[${record.category}] ${record.symbol}".trim(),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = color,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = formatter.format(Instant.ofEpochMilli(record.timestampEpochMs)),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = record.message,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
