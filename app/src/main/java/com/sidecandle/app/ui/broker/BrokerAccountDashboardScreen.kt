package com.sidecandle.app.ui.broker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.MetricCell
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import java.util.Locale

private val BALANCE_PRESETS = listOf(1_000.0, 5_000.0, 10_000.0, 50_000.0, 100_000.0)
private val LEVERAGE_OPTIONS = listOf(50, 100, 200, 500, 1000)

@Composable
fun BrokerAccountDashboardScreen(
    state: SideCandleUiState,
    onRefreshAccount: () -> Unit,
    onConfigurePaperAccount: (
        initialBalanceUsd: Double?,
        leverage: Int?,
        resetBalance: Boolean,
        closeOpenPositionsOnReset: Boolean,
        accountName: String?
    ) -> Unit,
    onTestOptionalServer: (serverUrl: String, bearerToken: String) -> Unit,
    onOpenManualTrade: () -> Unit,
    onOpenAutoTrade: () -> Unit,
    onOpenLivePositions: () -> Unit,
    onOpenExnessBroker: () -> Unit = {},
    onOpenExnessReadOnly: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val account = state.brokerAccount
    val closedTrades = state.closedBrokerPositions
    val winningTrades = remember(closedTrades) { closedTrades.count { (it.realizedPnlUsd ?: 0.0) > 0.0 } }
    val winRatePct = if (closedTrades.isNotEmpty()) (winningTrades * 100.0) / closedTrades.size else 0.0

    var accountNameText by remember { mutableStateOf(account.accountName) }
    var balanceText by remember { mutableStateOf(String.format(Locale.US, "%.2f", account.initialBalance)) }
    var selectedLeverage by remember { mutableIntStateOf(account.leverage) }
    var closeOpenOnReset by remember { mutableStateOf(true) }
    var configError by remember { mutableStateOf<String?>(null) }

    var showAccountSettings by rememberSaveable { mutableStateOf(false) }
    var showServerSync by rememberSaveable { mutableStateOf(false) }

    var serverUrlText by remember { mutableStateOf(state.autoTradingConfig.brokerServerBaseUrl) }
    var serverTokenText by remember { mutableStateOf("") }

    LaunchedEffect(account.accountName, account.initialBalance, account.leverage) {
        accountNameText = account.accountName
        balanceText = String.format(Locale.US, "%.2f", account.initialBalance)
        selectedLeverage = account.leverage
    }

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
        // 1. Hero Balance & Equity Card
        item(key = "broker_account_overview") {
            TerminalCard(borderColor = BullishEmerald.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = account.accountName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${account.accountId} • Leverage 1:${account.leverage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(
                        label = account.executionMode.shortBadge,
                        containerColor = GoldAmberContainer,
                        contentColor = GoldAmber,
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
                        text = "$${String.format(Locale.US, "%,.2f", account.equity)}",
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
                        value = "$${String.format(Locale.US, "%,.2f", account.balance)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Floating P/L",
                        value = String.format(Locale.US, "%+.2f", account.floatingPnlUsd),
                        valueColor = floatingColor,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenManualTrade,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("account_open_manual_trade_button")
                    ) {
                        Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Trade Now", fontWeight = FontWeight.Bold)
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
                        Text("Auto Bot")
                    }
                }
                OutlinedButton(
                    onClick = onOpenExnessBroker,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.9.dp, DiagnosticCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("account_open_exness_hero_button")
                ) {
                    Icon(Icons.Filled.CloudQueue, contentDescription = null, tint = DiagnosticCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Trade with Exness (Demo)", color = DiagnosticCyan, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onOpenExnessReadOnly,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("account_open_exness_readonly_button")
                ) {
                    Icon(Icons.Filled.CloudQueue, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exness Demo (Read-Only · Render)", fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }

        // 2. Margin & Performance Snapshot
        item(key = "broker_margin_performance") {
            TerminalCard {
                Text(
                    text = "Margin & Performance",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "Free Margin",
                        value = "$${String.format(Locale.US, "%,.2f", account.freeMargin)}",
                        valueColor = DiagnosticCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Used Margin",
                        value = "$${String.format(Locale.US, "%,.2f", account.usedMargin)}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "Closed P/L",
                        value = String.format(Locale.US, "%+.2f", account.closedPnlUsd),
                        valueColor = closedPnlColor,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "Win Rate",
                        value = "${String.format(Locale.US, "%.0f%%", winRatePct)}",
                        supportingText = "${closedTrades.size} closed trades",
                        valueColor = if (winRatePct >= 50.0) BullishEmerald else GoldAmber,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    thickness = 0.8.dp
                )
                KeyValueRow(
                    "Margin Level",
                    if (account.usedMargin > 0.0) "${String.format(Locale.US, "%.1f", account.marginLevel)}%" else "Healthy"
                )
                KeyValueRow(
                    "Open / Pending",
                    "${account.openPositionsCount} open • ${account.pendingOrdersCount} pending"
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
                        Text("Manage Open Trades (${account.openPositionsCount})")
                    }
                }
            }
        }

        // 3. Expandable Paper Balance & Leverage Configuration
        item(key = "broker_account_configuration") {
            ExpandableSectionCard(
                title = "Customize Balance & Leverage",
                subtitle = "$${String.format(Locale.US, "%,.0f", account.initialBalance)} starting • 1:${account.leverage}",
                icon = Icons.Filled.Tune,
                iconTint = BullishEmerald,
                expanded = showAccountSettings,
                onToggle = { showAccountSettings = !showAccountSettings },
                headerTestTag = "account_customize_toggle"
            ) {
                OutlinedTextField(
                    value = accountNameText,
                    onValueChange = { accountNameText = it },
                    label = { Text("Account Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_name_input")
                )

                Text(
                    text = "Quick Starting Balance",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(BALANCE_PRESETS, key = { it }) { preset ->
                        val selected = balanceText.toDoubleOrNull() == preset
                        FilterChip(
                            selected = selected,
                            onClick = { balanceText = String.format(Locale.US, "%.2f", preset) },
                            label = {
                                Text(
                                    "$${String.format(Locale.US, "%,.0f", preset)}",
                                    fontFamily = JetBrainsMonoFontFamily
                                )
                            },
                            modifier = Modifier.testTag("account_preset_${preset.toInt()}")
                        )
                    }
                }

                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { balanceText = it },
                    label = { Text("Custom Balance (USD)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_balance_input")
                )

                Text(
                    text = "Leverage",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LEVERAGE_OPTIONS.forEach { lev ->
                        val active = selectedLeverage == lev
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) BullishEmerald.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                0.8.dp,
                                if (active) BullishEmerald else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedLeverage = lev }
                                .testTag("account_leverage_$lev")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "1:$lev",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = if (active) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = closeOpenOnReset,
                        onCheckedChange = { closeOpenOnReset = it }
                    )
                    Text(
                        text = "Close open trades when resetting balance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                configError?.let { err ->
                    Text(text = err, style = MaterialTheme.typography.bodySmall, color = BearishCrimson)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val parsed = balanceText.toDoubleOrNull()
                            if (parsed == null || parsed < 100.0 || parsed > 10_000_000.0) {
                                configError = "Balance must be between $100 and $10,000,000"
                                return@Button
                            }
                            configError = null
                            onConfigurePaperAccount(parsed, selectedLeverage, false, false, accountNameText.trim())
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("account_save_config_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            val parsed = balanceText.toDoubleOrNull()?.coerceIn(100.0, 10_000_000.0) ?: account.initialBalance
                            configError = null
                            onConfigurePaperAccount(parsed, selectedLeverage, true, closeOpenOnReset, accountNameText.trim())
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.8.dp, GoldAmber.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("account_reset_balance_button")
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = GoldAmber, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reset", color = GoldAmber)
                    }
                }
            }
        }

        // 4. Expandable Optional Remote Sync Server (Hidden by Default)
        item(key = "broker_optional_server") {
            ExpandableSectionCard(
                title = "Optional Remote Sync Server",
                subtitle = if (state.brokerBackendStatus.connected) "Connected" else "On-device mode (no server needed)",
                icon = Icons.Filled.CloudQueue,
                iconTint = DiagnosticCyan,
                expanded = showServerSync,
                onToggle = { showServerSync = !showServerSync },
                headerTestTag = "account_server_sync_toggle"
            ) {
                Text(
                    text = "Side Candle runs completely on your device. Only configure this if you host a companion Side Candle FastAPI broker server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = serverUrlText,
                    onValueChange = { serverUrlText = it },
                    label = { Text("Server URL (optional)") },
                    placeholder = { Text("http://10.0.2.2:8000") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_server_url_input")
                )
                OutlinedTextField(
                    value = serverTokenText,
                    onValueChange = { serverTokenText = it },
                    label = { Text("Bearer Token (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                KeyValueRow(
                    label = "Status",
                    value = state.brokerBackendStatus.statusMessage,
                    valueColor = if (state.brokerBackendStatus.connected) BullishEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { onTestOptionalServer(serverUrlText.trim(), serverTokenText.trim()) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("account_test_server_button")
                ) {
                    Text("Test Server Connection")
                }
                Button(
                    onClick = onOpenExnessBroker,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("account_open_exness_button")
                ) {
                    Text("Trade with Exness (Demo)", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
