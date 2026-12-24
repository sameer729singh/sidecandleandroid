package com.sidecandle.app.ui.alerts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Webhook
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.alerts.AlertPreferences
import com.sidecandle.app.data.prefs.WebhookPreferences
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertSettingsScreen(
    state: SideCandleUiState,
    onUpdateAlertPreferences: (AlertPreferences) -> Unit,
    onPlayAudioCheck: () -> Unit,
    onStopAudio: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSaveWebhookPreferences: (WebhookPreferences) -> Unit = {},
    onSendTestWebhook: (WebhookPreferences) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val prefs = state.alertPreferences
    val savedWh = state.webhookPreferences
    var tgEnabled by remember { mutableStateOf(savedWh.telegramEnabled) }
    var tgToken by remember { mutableStateOf(savedWh.telegramBotToken) }
    var tgChatId by remember { mutableStateOf(savedWh.telegramChatId) }
    var showToken by remember { mutableStateOf(false) }
    var customWhEnabled by remember { mutableStateOf(savedWh.customWebhookEnabled) }
    var customWhUrl by remember { mutableStateOf(savedWh.customWebhookUrl) }
    var whOpen by remember { mutableStateOf(savedWh.notifyTradeOpened) }
    var whClose by remember { mutableStateOf(savedWh.notifyTradeClosed) }
    var whDaily by remember { mutableStateOf(savedWh.notifyDailySummary) }
    var whErrors by remember { mutableStateOf(savedWh.notifyErrors) }

    LaunchedEffect(savedWh) {
        tgEnabled = savedWh.telegramEnabled
        tgToken = savedWh.telegramBotToken
        tgChatId = savedWh.telegramChatId
        customWhEnabled = savedWh.customWebhookEnabled
        customWhUrl = savedWh.customWebhookUrl
        whOpen = savedWh.notifyTradeOpened
        whClose = savedWh.notifyTradeClosed
        whDaily = savedWh.notifyDailySummary
        whErrors = savedWh.notifyErrors
    }

    fun currentWebhookDraft(): WebhookPreferences = savedWh.copy(
        telegramEnabled = tgEnabled,
        telegramBotToken = tgToken.trim(),
        telegramChatId = tgChatId.trim(),
        customWebhookEnabled = customWhEnabled,
        customWebhookUrl = customWhUrl.trim(),
        notifyTradeOpened = whOpen,
        notifyTradeClosed = whClose,
        notifyDailySummary = whDaily,
        notifyErrors = whErrors
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp),
        contentPadding = PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Master Switch & Full-Screen Trigger Policy
        item(key = "alert_master_card") {
            TerminalCard {
                SectionHeader(
                    title = "Full-Screen Trading Alerts",
                    subtitle = "Instant alerts from live chart strategies & lock screen delivery",
                    icon = Icons.Filled.Fullscreen,
                    iconTint = BullishEmerald
                )

                ToggleRow(
                    title = "Enable Smart Alert System",
                    subtitle = "Master switch for live BUY, SELL, warning & info alerts",
                    checked = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(masterEnabled = it)) },
                    testTag = "alert_master_toggle"
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ToggleRow(
                    title = "Full-Screen Alert Pop-Up",
                    subtitle = "Wake screen & show full-screen trading card when detected",
                    checked = prefs.fullScreenEnabled,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(fullScreenEnabled = it)) },
                    testTag = "alert_fullscreen_toggle"
                )

                Text(
                    text = "Full-Screen Trigger Scope",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.fullScreenAllAlerts,
                        enabled = prefs.masterEnabled && prefs.fullScreenEnabled,
                        onClick = { onUpdateAlertPreferences(prefs.copy(fullScreenAllAlerts = true)) },
                        modifier = Modifier.testTag("alert_scope_all_chip"),
                        label = { Text("All Alerts (Incl. Info)") }
                    )
                    FilterChip(
                        selected = !prefs.fullScreenAllAlerts,
                        enabled = prefs.masterEnabled && prefs.fullScreenEnabled,
                        onClick = { onUpdateAlertPreferences(prefs.copy(fullScreenAllAlerts = false)) },
                        modifier = Modifier.testTag("alert_scope_critical_chip"),
                        label = { Text("BUY / SELL / Warning Only") }
                    )
                }
            }
        }

        // 2. Voice (TTS), Sound, and Vibration Controls
        item(key = "alert_audio_card") {
            TerminalCard {
                SectionHeader(
                    title = "Voice, Sound & Vibration",
                    subtitle = "Enable or disable each feedback channel independently",
                    icon = Icons.Filled.RecordVoiceOver,
                    iconTint = DiagnosticCyan
                )

                ToggleRow(
                    title = "Voice Message Alerts (Text-to-Speech)",
                    subtitle = "Off by default — turn on to speak trade & signal alerts aloud",
                    checked = prefs.voiceEnabled,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(voiceEnabled = it)) },
                    testTag = "alert_voice_toggle"
                )

                if (prefs.voiceEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = prefs.voiceAllAlerts,
                            enabled = prefs.masterEnabled,
                            onClick = { onUpdateAlertPreferences(prefs.copy(voiceAllAlerts = true)) },
                            label = { Text("Speak All Alerts") }
                        )
                        FilterChip(
                            selected = !prefs.voiceAllAlerts,
                            enabled = prefs.masterEnabled,
                            onClick = { onUpdateAlertPreferences(prefs.copy(voiceAllAlerts = false)) },
                            label = { Text("Critical Only") }
                        )
                    }

                    Text(
                        text = "Voice Speed",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.85f to "0.85x", 1.0f to "1.0x Normal", 1.2f to "1.2x Fast").forEach { (rate, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(prefs.voiceSpeechRate - rate) < 0.05f,
                                enabled = prefs.masterEnabled,
                                onClick = { onUpdateAlertPreferences(prefs.copy(voiceSpeechRate = rate)) },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ToggleRow(
                    title = "Alert Sound",
                    subtitle = "Play distinctive directional tone for BUY, SELL & warnings",
                    checked = prefs.soundEnabled,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(soundEnabled = it)) },
                    testTag = "alert_sound_toggle"
                )

                ToggleRow(
                    title = "Vibration",
                    subtitle = "Haptic pulse pattern tailored to alert priority",
                    checked = prefs.vibrationEnabled,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(vibrationEnabled = it)) },
                    testTag = "alert_vibration_toggle"
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onPlayAudioCheck,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("alert_audio_check_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VolumeUp,
                            contentDescription = "Test voice and sound hardware",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Check Voice & Sound", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onStopAudio,
                        shape = CircleShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("alert_stop_audio_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.StopCircle,
                            contentDescription = "Stop audio",
                            tint = BearishCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = "Hardware check plays your current TTS/sound/vibration settings only — it never inserts fake trading signals into Alert History.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 3. Smart Alert Intelligence & Cooldown
        item(key = "alert_cooldown_card") {
            TerminalCard {
                SectionHeader(
                    title = "Smart Cooldown & Duplicate Filter",
                    subtitle = "Suppresses unchanged conditions and limits repeat triggers",
                    icon = Icons.Filled.Timer,
                    iconTint = GoldAmber
                )

                Text(
                    text = "Cooldown Per Symbol & Strategy",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AlertPreferences.COOLDOWN_OPTIONS_SECONDS.forEach { seconds ->
                        val label = when {
                            seconds < 60 -> "${seconds}s"
                            seconds == 60 -> "60s"
                            else -> "${seconds / 60}m"
                        }
                        FilterChip(
                            selected = prefs.cooldownSeconds == seconds,
                            onClick = { onUpdateAlertPreferences(prefs.copy(cooldownSeconds = seconds)) },
                            modifier = Modifier.testTag("cooldown_chip_$seconds"),
                            label = { Text(if (seconds == 30) "$label (Default)" else label) }
                        )
                    }
                }

                Text(
                    text = "Active unchanged chart conditions never re-alert until the condition resets, and repeat alerts on the same symbol & strategy wait at least ${prefs.cooldownSeconds}s.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 4. Signal Categories
        item(key = "alert_categories_card") {
            TerminalCard {
                SectionHeader(
                    title = "Monitored Alert Conditions",
                    subtitle = "Choose which real-time market and system events trigger alerts",
                    icon = Icons.Filled.Tune,
                    iconTint = DiagnosticCyan
                )

                ToggleRow(
                    title = "Confirmed BUY & SELL Signals",
                    subtitle = "Strategy rules fully satisfied on verified live market candles",
                    checked = prefs.notifyStrategySignals,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(notifyStrategySignals = it)) },
                    testTag = "alert_cat_signals"
                )
                ToggleRow(
                    title = "Potential Entry Setups",
                    subtitle = "Majority of strategy rules met; waiting for final confirmation",
                    checked = prefs.notifyPotentialEntries,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(notifyPotentialEntries = it)) },
                    testTag = "alert_cat_potential"
                )
                ToggleRow(
                    title = "Stop Loss & Take Profit Levels",
                    subtitle = "Alerts when live verified price reaches open trade SL or TP",
                    checked = prefs.notifySlTpLevels,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(notifySlTpLevels = it)) },
                    testTag = "alert_cat_sltp"
                )
                ToggleRow(
                    title = "Market Trend Changes",
                    subtitle = "Verified Bullish <-> Bearish indicator structure shifts",
                    checked = prefs.notifyTrendChanges,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(notifyTrendChanges = it)) },
                    testTag = "alert_cat_trend"
                )
                ToggleRow(
                    title = "Feed & Execution Warnings",
                    subtitle = "Market feed disconnects, broker errors, or daily loss limits",
                    checked = prefs.notifySystemWarnings,
                    enabled = prefs.masterEnabled,
                    onCheckedChange = { onUpdateAlertPreferences(prefs.copy(notifySystemWarnings = it)) },
                    testTag = "alert_cat_warnings"
                )
            }
        }

        // 5. Android Permissions for Lock-Screen & Background Delivery
        item(key = "alert_permissions_card") {
            TerminalCard {
                SectionHeader(
                    title = "Android Alert Permissions",
                    subtitle = "Required for background data sync and lock-screen alerts",
                    icon = Icons.Filled.Security,
                    iconTint = BullishEmerald
                )

                PermissionActionRow(
                    title = "Post Notifications",
                    detail = "Allows high-priority trading alert notifications",
                    granted = state.notificationPermissionGranted,
                    actionLabel = "Allow",
                    onAction = onRequestNotificationPermission,
                    testTag = "perm_notifications_btn"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionActionRow(
                    title = "Full-Screen Alerts (Android 14+)",
                    detail = "Lets critical alerts wake and display on lock screen",
                    granted = state.fullScreenIntentAllowed,
                    actionLabel = "Configure",
                    onAction = onOpenFullScreenIntentSettings,
                    testTag = "perm_fullscreen_btn"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PermissionActionRow(
                    title = "Unrestricted Battery Mode",
                    detail = "Prevents Android from sleeping the foreground data-sync service",
                    granted = state.batteryOptimizationIgnored,
                    actionLabel = "Set Unrestricted",
                    onAction = onOpenBatterySettings,
                    testTag = "perm_battery_btn"
                )
            }
        }

        // 6. External Webhooks (Telegram & WhatsApp / Custom JSON)
        item(key = "alert_external_webhooks_card") {
            TerminalCard {
                SectionHeader(
                    title = "External Webhooks",
                    subtitle = "Direct HTTPS trade alerts to Telegram, WhatsApp Cloud API, Make, or Zapier",
                    icon = Icons.Filled.Webhook,
                    iconTint = BullishEmerald
                )

                ToggleRow(
                    title = "Telegram Bot Alerts",
                    subtitle = "Format & push live fills directly to your Telegram chat",
                    checked = tgEnabled,
                    onCheckedChange = {
                        tgEnabled = it
                        onSaveWebhookPreferences(currentWebhookDraft())
                    },
                    testTag = "webhook_telegram_toggle"
                )

                if (tgEnabled) {
                    OutlinedTextField(
                        value = tgToken,
                        onValueChange = { tgToken = it },
                        label = { Text("Telegram Bot Token") },
                        placeholder = { Text("123456789:AAH...") },
                        singleLine = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showToken) "Hide token" else "Show token"
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webhook_tg_token_input")
                    )
                    OutlinedTextField(
                        value = tgChatId,
                        onValueChange = { tgChatId = it },
                        label = { Text("Chat ID") },
                        placeholder = { Text("-100123456789 or user ID") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webhook_tg_chat_id_input")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ToggleRow(
                    title = "WhatsApp / Custom Webhook URL",
                    subtitle = "POST structured JSON payloads for each selected event",
                    checked = customWhEnabled,
                    onCheckedChange = {
                        customWhEnabled = it
                        onSaveWebhookPreferences(currentWebhookDraft())
                    },
                    testTag = "webhook_custom_toggle"
                )
                if (customWhEnabled) {
                    OutlinedTextField(
                        value = customWhUrl,
                        onValueChange = { customWhUrl = it },
                        label = { Text("Custom Webhook URL (HTTPS)") },
                        placeholder = { Text("https://hooks.zapier.com/...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webhook_custom_url_input")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = "Events to Broadcast",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ToggleRow(
                    title = "Trade Opened",
                    subtitle = "Pair, Direction, Lot, Entry, SL/TP & Bot",
                    checked = whOpen,
                    onCheckedChange = { whOpen = it },
                    testTag = "webhook_evt_open"
                )
                ToggleRow(
                    title = "Trade Closed",
                    subtitle = "Exit Price, Net P&L & Strategy",
                    checked = whClose,
                    onCheckedChange = { whClose = it },
                    testTag = "webhook_evt_close"
                )
                ToggleRow(
                    title = "Daily P&L Summary",
                    subtitle = "Sent at market close / daily wrap-up",
                    checked = whDaily,
                    onCheckedChange = { whDaily = it },
                    testTag = "webhook_evt_daily"
                )
                ToggleRow(
                    title = "Connection / Execution Errors",
                    subtitle = "MT5 bridge disconnects & order errors",
                    checked = whErrors,
                    onCheckedChange = { whErrors = it },
                    testTag = "webhook_evt_errors"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSaveWebhookPreferences(currentWebhookDraft()) },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("webhook_save_button")
                    ) {
                        Text("Save Settings")
                    }
                    Button(
                        onClick = { onSendTestWebhook(currentWebhookDraft()) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("webhook_test_button")
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Test Alert", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun PermissionActionRow(
    title: String,
    detail: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                StatusBadge(
                    label = if (granted) "GRANTED" else "ACTION",
                    containerColor = if (granted) BullishEmeraldContainer else GoldAmberContainer,
                    contentColor = if (granted) BullishEmerald else GoldAmber
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(
            onClick = onAction,
            shape = CircleShape,
            border = BorderStroke(
                1.dp,
                if (granted) MaterialTheme.colorScheme.outlineVariant else GoldAmber.copy(alpha = 0.7f)
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag(testTag)
        ) {
            Text(
                text = if (granted) "Manage" else actionLabel,
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else GoldAmber
            )
        }
    }
}
