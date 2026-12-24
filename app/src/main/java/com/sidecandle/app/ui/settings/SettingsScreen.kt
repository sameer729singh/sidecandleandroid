package com.sidecandle.app.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.AnimatedCheckmarkIcon
import com.sidecandle.app.ui.components.BrokerLatencyPill
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MotionTokens
import com.sidecandle.app.ui.components.SettingsRowItem
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.tactilePressScale
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.foundation.clickable
import java.util.Locale

@Composable
fun SettingsScreen(
    state: SideCandleUiState,
    onSaveRiskSettings: (RiskSettings) -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenConnectionHealth: () -> Unit,
    onOpenBatteryGuide: () -> Unit,
    onOpenAlertSettings: () -> Unit = {},
    onToggleVoiceAlerts: (Boolean) -> Unit = {},
    onOpenBrokerAccount: () -> Unit = {},
    onOpenExnessBroker: () -> Unit = {},
    onOpenExnessReadOnly: () -> Unit = {},
    onOpenAutoTradingSettings: () -> Unit = {},
    onOpenLivePositions: () -> Unit = {},
    onOpenStrategies: () -> Unit = {},
    userDisplayName: String? = null,
    userEmail: String? = null,
    syncedTradesCount: Int = 0,
    syncedJournalsCount: Int = 0,
    isCloudSyncing: Boolean = false,
    cloudSyncError: String? = null,
    onSyncCloudNow: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onToggleBiometricAppLock: (Boolean) -> Unit = {},
    useDarkTheme: Boolean = false,
    onToggleDarkTheme: (Boolean) -> Unit = {},
    newsFilterEnabled: Boolean = true,
    newsFilterBufferMinutes: Int = 15,
    onToggleNewsFilter: (Boolean) -> Unit = {},
    onChangeNewsFilterBufferMinutes: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val prefs = state.preferences
    val env = state.deviceInfo
    val broker = state.brokerAccount

    var maxRiskText by remember { mutableStateOf(prefs.riskSettings.maxRiskPercent.toString()) }
    var maxDailyLossText by remember { mutableStateOf(prefs.riskSettings.maxDailyLossUsd.toString()) }
    var maxLotText by remember { mutableStateOf(prefs.riskSettings.maxLotSize.toString()) }
    var maxOpenText by remember { mutableStateOf(prefs.riskSettings.maxOpenPositions.toString()) }
    var maxDailyTradesText by remember { mutableStateOf(prefs.riskSettings.maxDailyTrades.toString()) }
    var startHourText by remember { mutableStateOf(prefs.riskSettings.tradingStartHourUtc.toString()) }
    var endHourText by remember { mutableStateOf(prefs.riskSettings.tradingEndHourUtc.toString()) }
    var riskValidationError by remember { mutableStateOf<String?>(null) }

    var showRiskLimits by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(prefs.riskSettings) {
        maxRiskText = prefs.riskSettings.maxRiskPercent.toString()
        maxDailyLossText = prefs.riskSettings.maxDailyLossUsd.toString()
        maxLotText = prefs.riskSettings.maxLotSize.toString()
        maxOpenText = prefs.riskSettings.maxOpenPositions.toString()
        maxDailyTradesText = prefs.riskSettings.maxDailyTrades.toString()
        startHourText = prefs.riskSettings.tradingStartHourUtc.toString()
        endHourText = prefs.riskSettings.tradingEndHourUtc.toString()
    }

    val activeStrategiesCount = state.strategies.count { it.isEnabled } + state.customStrategies.count { it.isEnabled }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. Clean Reference Profile & Cloud Backup Card
        item(key = "settings_cloud_account_card") {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = "Account profile",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = userDisplayName?.takeIf { it.isNotBlank() } ?: "Google Account",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            StatusBadge(
                                label = if (isCloudSyncing) "SYNCING" else "CLOUD ON",
                                containerColor = if (isCloudSyncing) GoldAmber.copy(alpha = 0.16f) else BullishEmeraldContainer,
                                contentColor = if (isCloudSyncing) GoldAmber else BullishEmerald,
                                showDot = true,
                                pulseDot = isCloudSyncing
                            )
                        }
                        Text(
                            text = "$syncedTradesCount Backed-Up Trades · $syncedJournalsCount Notes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                cloudSyncError?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = BearishCrimsonContainer,
                        border = BorderStroke(0.8.dp, BearishCrimson.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = BearishCrimson,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    var wasSyncing by remember { mutableStateOf(false) }
                    var showSyncDone by remember { mutableStateOf(false) }
                    LaunchedEffect(isCloudSyncing) {
                        if (wasSyncing && !isCloudSyncing && cloudSyncError == null) {
                            showSyncDone = true
                            delay(1500L)
                            showSyncDone = false
                        }
                        wasSyncing = isCloudSyncing
                    }
                    val syncAngleState = if (isCloudSyncing) {
                        val syncTransition = rememberInfiniteTransition(label = "settings_sync_spin")
                        syncTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 900, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            ),
                            label = "settings_sync_angle"
                        )
                    } else {
                        null
                    }
                    val syncInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = { if (!isCloudSyncing) onSyncCloudNow() },
                        interactionSource = syncInteraction,
                        shape = CircleShape,
                        color = BullishEmeraldContainer.copy(alpha = 0.55f),
                        border = BorderStroke(0.9.dp, BullishEmerald.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .tactilePressScale(syncInteraction, targetScale = 0.95f)
                            .testTag("settings_cloud_sync_now_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            AnimatedContent(
                                targetState = showSyncDone,
                                transitionSpec = {
                                    fadeIn(tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve)) togetherWith
                                        fadeOut(tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve))
                                },
                                label = "settings_sync_icon_morph"
                            ) { done ->
                                if (done) {
                                    AnimatedCheckmarkIcon(
                                        color = BullishEmerald,
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.2.dp,
                                        animationKey = "sync_done"
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.CloudSync,
                                        contentDescription = null,
                                        tint = BullishEmerald,
                                        modifier = Modifier
                                            .size(16.dp)
                                            .graphicsLayer {
                                                rotationZ = syncAngleState?.value ?: 0f
                                            }
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    isCloudSyncing -> "Syncing..."
                                    showSyncDone -> "Synced"
                                    else -> "Sync Now"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = BullishEmerald
                            )
                        }
                    }
                    Surface(
                        onClick = onSignOut,
                        shape = CircleShape,
                        color = BearishCrimsonContainer.copy(alpha = 0.55f),
                        border = BorderStroke(0.9.dp, BearishCrimson.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_sign_out_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = BearishCrimson, modifier = Modifier.size(16.dp))
                            Text("Sign Out", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = BearishCrimson)
                        }
                    }
                }
            }
        }

        // 0. V3.0 Appearance (Instant Borderless Light / Dark Segmented Pill)
        item(key = "settings_appearance_card") {
            val palette = com.example.ui.theme.SideCandleTheme.palette
            TerminalCard {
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
                            text = "Appearance",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (useDarkTheme) "Obsidian Dark" else "Borderless Light",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = palette.inputSurface,
                        modifier = Modifier.testTag("settings_dark_mode_switch")
                    ) {
                        Row(
                            modifier = Modifier.padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            listOf(false to "Light", true to "Dark").forEach { (isDarkChoice, label) ->
                                val selected = useDarkTheme == isDarkChoice
                                Surface(
                                    onClick = { onToggleDarkTheme(isDarkChoice) },
                                    shape = CircleShape,
                                    color = if (selected) palette.cardSurface else Color.Transparent,
                                    shadowElevation = if (selected && !palette.isDark) 2.dp else 0.dp,
                                    modifier = Modifier
                                        .heightIn(min = 36.dp)
                                        .testTag("settings_theme_${label.lowercase()}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) palette.textPrimary else palette.textMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 0b. News Filter Guard (CPI, NFP, FOMC buffer)
        item(key = "settings_news_filter_card") {
            val palette = com.example.ui.theme.SideCandleTheme.palette
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "News Filter (CPI · NFP · FOMC)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = if (newsFilterEnabled) "Auto-pause bots ±${newsFilterBufferMinutes}m around releases" else "Disabled",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                    Switch(
                        checked = newsFilterEnabled,
                        onCheckedChange = onToggleNewsFilter,
                        modifier = Modifier.testTag("settings_news_filter_switch")
                    )
                }
                if (newsFilterEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 15, 30, 60).forEach { mins ->
                            val selected = newsFilterBufferMinutes == mins
                            Surface(
                                onClick = { onChangeNewsFilterBufferMinutes(mins) },
                                shape = CircleShape,
                                color = if (selected) palette.royalBlue else palette.inputSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "±${mins}m",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) Color.White else palette.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1. Trading & Account Group Label + Grouped Card
        item(key = "settings_trading_label") {
            Text(
                text = "Trading & Account",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )
        }
        item(key = "settings_trading_group") {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    SettingsRowItem(
                        title = "Paper Account",
                        icon = Icons.Outlined.AccountBalanceWallet,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        showIconBackground = false,
                        trailingText = "$${String.format(Locale.US, "%,.0f", broker.balance)}",
                        trailingColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onOpenBrokerAccount,
                        modifier = Modifier.testTag("settings_open_broker_account_button")
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(onClick = onOpenExnessBroker)
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("settings_open_exness_button"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = "Trade with Exness (Demo)",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "Trade with Exness (Demo)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Local PC Playwright companion · Signal bridge",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(onClick = onOpenExnessReadOnly)
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("settings_open_exness_readonly_button"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = "Exness Demo (Read-Only)",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "Exness Demo (Read-Only)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Render server.js · Account, Instruments & Chart",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    SettingsRowItem(
                        title = "Open Positions",
                        icon = Icons.AutoMirrored.Outlined.TrendingUp,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        showIconBackground = false,
                        trailingText = "${state.openBrokerPositions.size}",
                        onClick = onOpenLivePositions,
                        modifier = Modifier.testTag("settings_open_live_positions_button")
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    SettingsRowItem(
                        title = "Auto-Trade Settings",
                        icon = Icons.Outlined.AutoAwesome,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        showIconBackground = false,
                        trailingText = if (state.autoTradingConfig.autoTradingEnabled) "ON" else "OFF",
                        trailingColor = if (state.autoTradingConfig.autoTradingEnabled) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onOpenAutoTradingSettings,
                        modifier = Modifier.testTag("settings_open_auto_trading_button")
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    SettingsRowItem(
                        title = "Strategies",
                        icon = Icons.Outlined.Tune,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        showIconBackground = false,
                        trailingText = "$activeStrategiesCount active",
                        onClick = onOpenStrategies,
                        modifier = Modifier.testTag("settings_open_strategies_button")
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    SettingsRowItem(
                        title = "Alerts & Notifications",
                        icon = Icons.Outlined.Notifications,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        showIconBackground = false,
                        onClick = onOpenAlertSettings,
                        modifier = Modifier.testTag("settings_open_alert_settings_button")
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.8.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            val voiceOn = state.alertPreferences.voiceEnabled
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = if (voiceOn) Icons.Outlined.RecordVoiceOver else Icons.Outlined.VolumeOff,
                                    contentDescription = "Voice Message Alerts",
                                    tint = if (voiceOn) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Text(
                                text = "Voice Message Alerts",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = state.alertPreferences.voiceEnabled,
                            onCheckedChange = onToggleVoiceAlerts,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = BullishEmerald
                            ),
                            modifier = Modifier.testTag("settings_voice_alerts_switch")
                        )
                    }
                }
            }
        }

        // 2. Safety & System Group Label + Biometric App Lock + Expandable Cards
        item(key = "settings_safety_label") {
            Text(
                text = "Safety & System",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )
        }
        item(key = "settings_biometric_lock_card") {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = "Biometric App Lock",
                            tint = if (state.securityPreferences.biometricAppLockEnabled) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Biometric App Lock",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Lock automatically with Fingerprint / Face ID / PIN when backgrounded",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = state.securityPreferences.biometricAppLockEnabled,
                        onCheckedChange = onToggleBiometricAppLock,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = BullishEmerald
                        ),
                        modifier = Modifier.testTag("settings_biometric_app_lock_switch")
                    )
                }
            }
        }
        item(key = "settings_risk_limits_expandable") {
            ExpandableSectionCard(
                title = "Risk & Safety Limits",
                subtitle = "Max lot ${prefs.riskSettings.maxLotSize} · Daily loss $${prefs.riskSettings.maxDailyLossUsd.toInt()}",
                icon = Icons.Outlined.Security,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                borderColor = MaterialTheme.colorScheme.outlineVariant,
                expanded = showRiskLimits,
                onToggle = { showRiskLimits = !showRiskLimits },
                headerTestTag = "settings_risk_limits_toggle"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxRiskText,
                        onValueChange = { maxRiskText = it },
                        label = { Text("Max Risk %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDailyLossText,
                        onValueChange = { maxDailyLossText = it },
                        label = { Text("Daily Loss ($)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxLotText,
                        onValueChange = { maxLotText = it },
                        label = { Text("Max Lot") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxOpenText,
                        onValueChange = { maxOpenText = it },
                        label = { Text("Max Open") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxDailyTradesText,
                        onValueChange = { maxDailyTradesText = it },
                        label = { Text("Daily Trades") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = startHourText,
                        onValueChange = { startHourText = it },
                        label = { Text("Start UTC") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endHourText,
                        onValueChange = { endHourText = it },
                        label = { Text("End UTC") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                riskValidationError?.let { err ->
                    Text(text = err, style = MaterialTheme.typography.bodySmall, color = BearishCrimson)
                }

                Button(
                    onClick = {
                        val risk = maxRiskText.trim().toDoubleOrNull()
                        val loss = maxDailyLossText.trim().toDoubleOrNull()
                        val lot = maxLotText.trim().toDoubleOrNull()
                        val open = maxOpenText.trim().toIntOrNull()
                        val trades = maxDailyTradesText.trim().toIntOrNull()
                        val startHr = startHourText.trim().toIntOrNull()
                        val endHr = endHourText.trim().toIntOrNull()

                        val validationMsg = when {
                            risk == null || !risk.isFinite() || risk !in 0.1..10.0 ->
                                "Max Risk % must be between 0.1 and 10.0."
                            loss == null || !loss.isFinite() || loss !in 1.0..100_000.0 ->
                                "Daily Loss ($) must be between 1 and 100,000."
                            lot == null || !lot.isFinite() || lot !in 0.01..50.0 ->
                                "Max Lot must be between 0.01 and 50.0."
                            open == null || open !in 1..20 ->
                                "Max Open positions must be between 1 and 20."
                            trades == null || trades !in 1..200 ->
                                "Daily Trades must be between 1 and 200."
                            startHr == null || startHr !in 0..23 ->
                                "Start UTC hour must be between 0 and 23."
                            endHr == null || endHr !in 0..23 ->
                                "End UTC hour must be between 0 and 23."
                            else -> null
                        }
                        if (validationMsg != null) {
                            riskValidationError = validationMsg
                            return@Button
                        }
                        riskValidationError = null
                        onSaveRiskSettings(
                            prefs.riskSettings.copy(
                                maxRiskPercent = risk!!,
                                maxDailyLossUsd = loss!!,
                                maxLotSize = lot!!,
                                maxOpenPositions = open!!,
                                maxDailyTrades = trades!!,
                                tradingStartHourUtc = startHr!!,
                                tradingEndHourUtc = endHr!!
                            )
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_save_risk_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Risk Limits", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 3. Expandable System & Diagnostics Drawer
        item(key = "settings_diagnostics_expandable") {
            ExpandableSectionCard(
                title = "System & Diagnostics",
                subtitle = "Feed health, battery setup & device info",
                icon = Icons.Outlined.Devices,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                borderColor = MaterialTheme.colorScheme.outlineVariant,
                expanded = showDiagnostics,
                onToggle = { showDiagnostics = !showDiagnostics },
                headerTestTag = "settings_diagnostics_toggle"
            ) {
                SettingsRowItem(
                    title = "Market Feed Health",
                    subtitle = "Live stream status & provider logs",
                    icon = Icons.Filled.NetworkCheck,
                    iconTint = BullishEmerald,
                    onClick = onOpenConnectionHealth,
                    modifier = Modifier.testTag("settings_open_health_button")
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), thickness = 0.8.dp)

                SettingsRowItem(
                    title = "Background Battery Setup",
                    subtitle = if (state.batteryOptimizationIgnored) "Unrestricted background sync active" else "Recommended for continuous alerts",
                    icon = Icons.Filled.BatteryChargingFull,
                    iconTint = GoldAmber,
                    onClick = onOpenBatteryGuide,
                    modifier = Modifier.testTag("settings_open_battery_button")
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), thickness = 0.8.dp)

                SettingsRowItem(
                    title = "Android App Info",
                    subtitle = "System permissions & notification settings",
                    icon = Icons.Filled.Settings,
                    iconTint = DiagnosticCyan,
                    onClick = onOpenAppInfo,
                    modifier = Modifier.testTag("settings_open_app_info_button")
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), thickness = 0.8.dp)

                KeyValueRow("Device", "${env.manufacturer} ${env.model}".trim().ifBlank { "Android" })
                KeyValueRow("Android", "${env.androidRelease} (API ${env.sdkInt})")
                KeyValueRow("Internet", if (env.hasActiveInternet) "Connected" else "Offline")
            }
        }
    }
}
