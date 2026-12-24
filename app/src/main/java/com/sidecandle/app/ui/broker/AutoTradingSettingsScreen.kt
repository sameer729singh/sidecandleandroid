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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.broker.PositionSizingMode
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard

@Composable
fun AutoTradingSettingsScreen(
    state: SideCandleUiState,
    onSaveConfig: (AutoTradingConfig) -> Unit,
    onTriggerEmergencyStop: () -> Unit,
    onResetEmergencyStop: () -> Unit,
    onOpenBrokerAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cfg = state.autoTradingConfig
    val emergencyActive = state.tradingLock.emergencyStopActive

    var autoEnabled by remember { mutableStateOf(cfg.autoTradingEnabled) }
    var executionMode by remember { mutableStateOf(cfg.executionMode) }
    var symbolText by remember { mutableStateOf(cfg.tradingSymbol) }
    var sizingMode by remember { mutableStateOf(cfg.positionSizingMode) }
    var fixedLotText by remember { mutableStateOf(cfg.fixedLotSize.toString()) }
    var riskPercentText by remember { mutableStateOf(cfg.riskPercentPerTrade.toString()) }
    var slPointsText by remember { mutableStateOf(cfg.defaultStopLossPoints.toString()) }
    var tpPointsText by remember { mutableStateOf(cfg.defaultTakeProfitPoints.toString()) }
    var maxOpenText by remember { mutableStateOf(cfg.maxOpenPositions.toString()) }
    var maxDailyLossText by remember { mutableStateOf(cfg.maxDailyLossUsd.toString()) }
    var maxDailyTradesText by remember { mutableStateOf(cfg.maxDailyTrades.toString()) }
    var maxSpreadText by remember { mutableStateOf(cfg.maxSpreadPoints.toString()) }
    var startHourText by remember { mutableStateOf(cfg.sessionStartHourUtc.toString()) }
    var endHourText by remember { mutableStateOf(cfg.sessionEndHourUtc.toString()) }
    var selectedStrategy by remember { mutableStateOf(cfg.selectedStrategyName) }
    var cooldownSecText by remember { mutableStateOf(cfg.duplicateSignalCooldownSeconds.toString()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cfg) {
        autoEnabled = cfg.autoTradingEnabled
        executionMode = cfg.executionMode
        symbolText = cfg.tradingSymbol
        sizingMode = cfg.positionSizingMode
        fixedLotText = cfg.fixedLotSize.toString()
        riskPercentText = cfg.riskPercentPerTrade.toString()
        slPointsText = cfg.defaultStopLossPoints.toString()
        tpPointsText = cfg.defaultTakeProfitPoints.toString()
        maxOpenText = cfg.maxOpenPositions.toString()
        maxDailyLossText = cfg.maxDailyLossUsd.toString()
        maxDailyTradesText = cfg.maxDailyTrades.toString()
        maxSpreadText = cfg.maxSpreadPoints.toString()
        startHourText = cfg.sessionStartHourUtc.toString()
        endHourText = cfg.sessionEndHourUtc.toString()
        selectedStrategy = cfg.selectedStrategyName
        cooldownSecText = cfg.duplicateSignalCooldownSeconds.toString()
    }

    val strategyOptions = remember(state.strategies, state.customStrategies) {
        buildList {
            add("All Enabled Strategies")
            state.strategies.forEach { add(it.name) }
            state.customStrategies.forEach { add(it.name) }
        }.distinct()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp),
        contentPadding = PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Emergency Stop & Master Enable Switch
        item(key = "auto_master_control") {
            TerminalCard(
                borderColor = if (emergencyActive) BearishCrimson else if (autoEnabled) BullishEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
            ) {
                SectionHeader(
                    title = "Auto-Trading Master Control",
                    subtitle = "Engine: ${state.brokerAccount.executionMode.displayName}",
                    icon = Icons.Filled.Bolt,
                    iconTint = if (emergencyActive) BearishCrimson else if (autoEnabled) BullishEmerald else GoldAmber,
                    trailing = {
                        StatusBadge(
                            label = if (emergencyActive) "EMERGENCY STOP" else if (autoEnabled) "ENABLED" else "OFF",
                            containerColor = if (emergencyActive) BearishCrimsonContainer else if (autoEnabled) BullishEmeraldContainer else GoldAmberContainer,
                            contentColor = if (emergencyActive) BearishCrimson else if (autoEnabled) BullishEmerald else GoldAmber
                        )
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Automatic Trading", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Must be enabled for Automatic Execution mode. Manual Approval always works from full-screen alerts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoEnabled,
                        enabled = !emergencyActive,
                        onCheckedChange = { autoEnabled = it },
                        modifier = Modifier.testTag("auto_trading_master_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (emergencyActive) {
                    OutlinedButton(
                        onClick = onResetEmergencyStop,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, GoldAmber),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("auto_settings_reset_emergency_button")
                    ) {
                        Text("Clear Emergency Stop Lock", color = GoldAmber, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onTriggerEmergencyStop,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BearishCrimsonContainer,
                            contentColor = BearishCrimson
                        ),
                        border = BorderStroke(1.dp, BearishCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("auto_settings_emergency_stop_button")
                    ) {
                        Icon(Icons.Filled.StopCircle, contentDescription = "Emergency Stop", modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("EMERGENCY STOP — BLOCK ALL NEW ORDERS", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 2. Execution Mode & Default Symbol
        item(key = "auto_mode_and_account") {
            TerminalCard {
                SectionHeader(
                    title = "Execution Mode",
                    subtitle = "Native Side Candle Paper Broker (simulated execution on live chart prices)",
                    icon = Icons.Filled.Shield,
                    iconTint = DiagnosticCyan
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AutoTradingExecutionMode.entries.forEach { mode ->
                        val selected = executionMode == mode
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (selected) BullishEmeraldContainer.copy(alpha = 0.3f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, if (selected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { executionMode = mode },
                                    modifier = Modifier.testTag("exec_mode_${mode.name.lowercase()}"),
                                    label = { Text(if (selected) "Selected" else "Use") }
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                OutlinedTextField(
                    value = symbolText,
                    onValueChange = { symbolText = it.uppercase() },
                    label = { Text("Default Symbol") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = onOpenBrokerAccount,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("auto_settings_open_account_button")
                ) {
                    Text("Open Paper Account Dashboard & Leverage")
                }
            }
        }

        // 3. Position Sizing, SL/TP & Risk Caps
        item(key = "auto_risk_parameters") {
            TerminalCard {
                SectionHeader(
                    title = "Position Sizing & Risk Guards",
                    subtitle = "Enforced strictly before every automated paper order",
                    icon = Icons.Filled.Security,
                    iconTint = GoldAmber
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PositionSizingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sizingMode == mode,
                            onClick = { sizingMode = mode },
                            modifier = Modifier.testTag("sizing_mode_${mode.name.lowercase()}"),
                            label = { Text(mode.label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fixedLotText,
                        onValueChange = { fixedLotText = it },
                        label = { Text("Fixed Lot Size") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = riskPercentText,
                        onValueChange = { riskPercentText = it },
                        label = { Text("Risk % Per Trade") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = slPointsText,
                        onValueChange = { slPointsText = it },
                        label = { Text("Stop Loss (pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tpPointsText,
                        onValueChange = { tpPointsText = it },
                        label = { Text("Take Profit (pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxOpenText,
                        onValueChange = { maxOpenText = it },
                        label = { Text("Max Open Pos") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDailyTradesText,
                        onValueChange = { maxDailyTradesText = it },
                        label = { Text("Max Daily Trades") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxDailyLossText,
                        onValueChange = { maxDailyLossText = it },
                        label = { Text("Max Daily Loss ($)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxSpreadText,
                        onValueChange = { maxSpreadText = it },
                        label = { Text("Max Spread (pts)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startHourText,
                        onValueChange = { startHourText = it },
                        label = { Text("Session Start UTC") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endHourText,
                        onValueChange = { endHourText = it },
                        label = { Text("Session End UTC") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cooldownSecText,
                        onValueChange = { cooldownSecText = it },
                        label = { Text("Cooldown (s)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Strategy Selection Filter
        item(key = "auto_strategy_filter") {
            TerminalCard {
                SectionHeader(
                    title = "Strategy Execution Filter",
                    subtitle = "Select which native in-app strategy feeds automated execution",
                    icon = Icons.Filled.AutoAwesome,
                    iconTint = DiagnosticCyan
                )

                Text("Active Auto-Trading Strategy Scope", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    strategyOptions.take(8).forEach { name ->
                        FilterChip(
                            selected = selectedStrategy == name,
                            onClick = { selectedStrategy = name },
                            label = { Text(name) }
                        )
                    }
                }

                validationError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = BearishCrimson
                    )
                }

                Button(
                    onClick = {
                        val lot = fixedLotText.toDoubleOrNull()
                        val risk = riskPercentText.toDoubleOrNull()
                        val sl = slPointsText.toDoubleOrNull()
                        val tp = tpPointsText.toDoubleOrNull()
                        val maxOpen = maxOpenText.toIntOrNull()
                        val maxLoss = maxDailyLossText.toDoubleOrNull()
                        val maxDaily = maxDailyTradesText.toIntOrNull()
                        val spread = maxSpreadText.toDoubleOrNull()
                        val startH = startHourText.toIntOrNull()
                        val endH = endHourText.toIntOrNull()
                        val cooldown = cooldownSecText.toIntOrNull()

                        when {
                            lot == null || lot < 0.01 -> validationError = "Fixed lot size must be at least 0.01."
                            risk == null || risk <= 0.0 || risk > 10.0 -> validationError = "Risk % must be between 0.1 and 10.0."
                            sl == null || sl < 0.0 -> validationError = "Stop loss points must be >= 0."
                            tp == null || tp < 0.0 -> validationError = "Take profit points must be >= 0."
                            maxOpen == null || maxOpen < 1 -> validationError = "Max open positions must be >= 1."
                            maxLoss == null || maxLoss <= 0.0 -> validationError = "Max daily loss must be > 0."
                            maxDaily == null || maxDaily < 1 -> validationError = "Max daily trades must be >= 1."
                            spread == null || spread < 0.0 -> validationError = "Max spread must be >= 0."
                            startH == null || startH !in 0..23 || endH == null || endH !in 0..23 ->
                                validationError = "UTC session hours must be 0–23."
                            cooldown == null || cooldown < 0 -> validationError = "Cooldown must be >= 0 seconds."
                            else -> {
                                validationError = null
                                onSaveConfig(
                                    cfg.copy(
                                        autoTradingEnabled = autoEnabled && !emergencyActive,
                                        executionMode = executionMode,
                                        accountMode = AccountMode.DEMO,
                                        tradingSymbol = symbolText.trim().ifBlank { "XAUUSD" },
                                        positionSizingMode = sizingMode,
                                        fixedLotSize = lot,
                                        riskPercentPerTrade = risk,
                                        defaultStopLossPoints = sl,
                                        defaultTakeProfitPoints = tp,
                                        maxOpenPositions = maxOpen,
                                        maxDailyLossUsd = maxLoss,
                                        maxDailyTrades = maxDaily,
                                        maxSpreadPoints = spread,
                                        sessionStartHourUtc = startH,
                                        sessionEndHourUtc = endH,
                                        selectedStrategyName = selectedStrategy,
                                        duplicateSignalCooldownSeconds = cooldown
                                    )
                                )
                            }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BullishEmerald,
                        contentColor = OnBullishEmerald
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("save_auto_trading_settings_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = "Save Auto-Trading Settings", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Auto-Trading Settings", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
