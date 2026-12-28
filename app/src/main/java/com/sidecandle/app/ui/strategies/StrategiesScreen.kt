package com.sidecandle.app.ui.strategies

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.DiagnosticCyanContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import com.sidecandle.app.customstrategy.CustomStrategyTemplate
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.domain.DirectionPermission
import com.sidecandle.app.domain.LogicOperator
import com.sidecandle.app.domain.SupportedConstants
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.SectionHeader
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.customstrategy.CustomStrategiesListSection
import com.sidecandle.app.ui.customstrategy.StrategyTemplatesGallerySection

import com.sidecandle.app.customstrategy.CustomStrategyTemplates

enum class StrategiesHubSegment(val label: String) {
    MY_CODE("My Bots"),
    TEMPLATES("Templates"),
    RULE_BOTS("Rule Bots")
}

@Composable
fun StrategiesScreen(
    strategies: List<StrategyEntity>,
    customStrategies: List<CustomStrategyEntity> = emptyList(),
    initialSegment: StrategiesHubSegment = StrategiesHubSegment.MY_CODE,
    onSaveStrategy: (StrategyEntity) -> Unit,
    onDuplicateStrategy: (StrategyEntity) -> Unit,
    onToggleStrategyEnabled: (StrategyEntity, Boolean) -> Unit,
    onDeleteStrategy: (StrategyEntity) -> Unit,
    onCreateCustomStrategy: () -> Unit = {},
    onEditCustomStrategy: (Long) -> Unit = {},
    onOpenCustomStrategyMonitor: (Long) -> Unit = {},
    onDuplicateCustomStrategy: (CustomStrategyEntity) -> Unit = {},
    onToggleCustomStrategyEnabled: (CustomStrategyEntity, Boolean) -> Unit = { _, _ -> },
    onDeleteCustomStrategy: (CustomStrategyEntity) -> Unit = {},
    onUseCustomTemplate: (CustomStrategyTemplate) -> Unit = {},
    onImportCustomStrategyText: (String, String) -> Unit = { _, _ -> },
    onRenameCustomStrategy: (CustomStrategyEntity, String) -> Unit = { _, _ -> },
    onStartBot: (CustomStrategyEntity) -> Unit = { onToggleCustomStrategyEnabled(it, true) },
    onPauseBot: (CustomStrategyEntity) -> Unit = { onToggleCustomStrategyEnabled(it, false) },
    onStopBot: (CustomStrategyEntity) -> Unit = { onToggleCustomStrategyEnabled(it, false) },
    onOpenEmaTrendlineBot: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedSegment by rememberSaveable(initialSegment) { mutableStateOf(initialSegment) }
    var editingStrategy by remember { mutableStateOf<StrategyEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 780.dp),
        contentPadding = PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "strategies_hub_segments") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, Color(0x40424754)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StrategiesHubSegment.entries.forEach { seg ->
                        val selected = selectedSegment == seg
                        val badgeCount = when (seg) {
                            StrategiesHubSegment.MY_CODE -> if (customStrategies.isNotEmpty()) " (${customStrategies.size})" else ""
                            StrategiesHubSegment.TEMPLATES -> " (${CustomStrategyTemplates.ALL.size})"
                            StrategiesHubSegment.RULE_BOTS -> " (${strategies.size})"
                        }
                        Surface(
                            onClick = { selectedSegment = seg },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .testTag("strategies_segment_${seg.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                                Text(
                                    text = "${seg.label}$badgeCount",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedSegment == StrategiesHubSegment.MY_CODE) {
            item(key = "etb_featured_bot_card") {
                TerminalCard(borderColor = Color(0x40424754)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "200 EMA Trendline Breakout",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                StatusBadge(
                                    label = "15M SYSTEM",
                                    containerColor = BullishEmeraldContainer,
                                    contentColor = Color(0xFFA7F3D0)
                                )
                            }
                            Text(
                                text = "Non-repainting pivot trendlines, 200 EMA filter, chop guard, BE + EMA/pivot trailing & backtester.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = onOpenEmaTrendlineBot,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF304671),
                                contentColor = Color(0xFF9FB5E7)
                            ),
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .testTag("strategies_open_etb_button")
                        ) {
                            Text("Open", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            item(key = "custom_strategies_list") {
                CustomStrategiesListSection(
                    customStrategies = customStrategies,
                    onCreateNew = onCreateCustomStrategy,
                    onEditStrategy = onEditCustomStrategy,
                    onOpenMonitorAndBacktest = onOpenCustomStrategyMonitor,
                    onDuplicateStrategy = onDuplicateCustomStrategy,
                    onToggleEnabled = onToggleCustomStrategyEnabled,
                    onDeleteStrategy = onDeleteCustomStrategy,
                    onImportStrategyText = onImportCustomStrategyText,
                    onOpenTemplates = { selectedSegment = StrategiesHubSegment.TEMPLATES },
                    onRenameStrategy = onRenameCustomStrategy,
                    onStartBot = onStartBot,
                    onPauseBot = onPauseBot,
                    onStopBot = onStopBot
                )
            }
        } else if (selectedSegment == StrategiesHubSegment.TEMPLATES) {
            item(key = "custom_strategy_templates_header") {
                SectionHeader(
                    title = "MT5 Bot & Strategy Templates (${CustomStrategyTemplates.ALL.size})",
                    subtitle = "3 working MT5 Bot starters (EMA, RSI, Grid) + 8 indicator templates",
                    icon = Icons.Filled.AutoGraph,
                    iconTint = GoldAmber
                )
            }
            item(key = "custom_strategy_templates_gallery") {
                StrategyTemplatesGallerySection(
                    onUseTemplate = onUseCustomTemplate
                )
            }
        } else {
        item(key = "strategies_header") {
            SectionHeader(
                title = "Trading Strategies (${strategies.size})",
                subtitle = "${strategies.count { it.isEnabled }} active • Evaluated live on Side Candle native chart",
                icon = Icons.Filled.AutoGraph,
                iconTint = BullishEmerald,
                trailing = {
                    Button(
                        onClick = {
                            editingStrategy = null
                            showEditor = true
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("add_strategy_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "New strategy",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_add_strategy))
                    }
                }
            )
        }

        if (strategies.isEmpty()) {
            item(key = "strategies_empty") {
                EmptyStateCard(
                    icon = Icons.Filled.AutoGraph,
                    title = "No Strategies Created",
                    description = "Build no-code EMA, RSI, MACD, PDH/PDL, and candle rules evaluated continuously on live market data.",
                    accentColor = BullishEmerald,
                    action = {
                        Button(
                            onClick = {
                                editingStrategy = null
                                showEditor = true
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_add_strategy))
                        }
                    }
                )
            }
        } else {
            items(strategies, key = { it.id }) { strategy ->
                StrategyCard(
                    strategy = strategy,
                    onToggleEnabled = { enabled -> onToggleStrategyEnabled(strategy, enabled) },
                    onDuplicate = { onDuplicateStrategy(strategy) },
                    onEdit = {
                        editingStrategy = strategy
                        showEditor = true
                    },
                    onDelete = { onDeleteStrategy(strategy) }
                )
            }
        }
        }
    }

    if (showEditor) {
        StrategyEditorDialog(
            initial = editingStrategy,
            onDismiss = { showEditor = false },
            onConfirm = { updated ->
                onSaveStrategy(updated)
                showEditor = false
            }
        )
    }
}

@Composable
private fun StrategyCard(
    strategy: StrategyEntity,
    onToggleEnabled: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val logic = runCatching { LogicOperator.valueOf(strategy.logicOperator) }
        .getOrDefault(LogicOperator.AND)
    val direction = runCatching { DirectionPermission.valueOf(strategy.directionPermission) }
        .getOrDefault(DirectionPermission.BOTH)
    val displayTf = ChartTimeframe.fromCode(strategy.timeframe).label

    TerminalCard(
        borderColor = if (strategy.isEnabled) {
            BullishEmerald.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = strategy.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        label = "${strategy.symbol} • $displayTf",
                        containerColor = DiagnosticCyanContainer,
                        contentColor = DiagnosticCyan
                    )
                    StatusBadge(
                        label = logic.label,
                        containerColor = GoldAmberContainer,
                        contentColor = GoldAmber
                    )
                    if (strategy.isTemplate) {
                        StatusBadge(
                            label = "PRESET",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Switch(
                checked = strategy.isEnabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("strategy_toggle_${strategy.id}")
            )
        }

        // Color-coded BUY & SELL condition blocks for instant daily scanning
        ConditionRuleBlock(
            title = "BUY (${logic.name})",
            rules = strategy.buyConditions.ifBlank { "Not configured" },
            icon = Icons.Filled.TrendingUp,
            accentColor = BullishEmerald,
            containerColor = BullishEmeraldContainer.copy(alpha = 0.45f)
        )
        ConditionRuleBlock(
            title = "SELL (${logic.name})",
            rules = strategy.sellConditions.ifBlank { "Not configured" },
            icon = Icons.Filled.TrendingDown,
            accentColor = BearishCrimson,
            containerColor = BearishCrimsonContainer.copy(alpha = 0.45f)
        )

        KeyValueRow(
            "Execution Params",
            "${direction.label} • ${strategy.lotSize} lot • SL ${strategy.stopLossPoints.toInt()} / TP ${strategy.takeProfitPoints.toInt()}"
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(onClick = onDuplicate, modifier = Modifier.testTag("duplicate_strategy_${strategy.id}")) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = "Duplicate ${strategy.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_strategy_${strategy.id}")) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Edit ${strategy.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_strategy_${strategy.id}")) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete ${strategy.name}",
                    tint = BearishCrimson
                )
            }
        }
    }
}

@Composable
private fun ConditionRuleBlock(
    title: String,
    rules: String,
    icon: ImageVector,
    accentColor: Color,
    containerColor: Color
) {
    Surface(
        color = containerColor,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }
            Text(
                text = rules,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrategyEditorDialog(
    initial: StrategyEntity?,
    onDismiss: () -> Unit,
    onConfirm: (StrategyEntity) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var symbol by remember { mutableStateOf(initial?.symbol ?: "XAUUSD") }
    var timeframe by remember { mutableStateOf(initial?.timeframe ?: "5m") }
    var logic by remember {
        mutableStateOf(
            runCatching { LogicOperator.valueOf(initial?.logicOperator ?: LogicOperator.AND.name) }
                .getOrDefault(LogicOperator.AND)
        )
    }
    var direction by remember {
        mutableStateOf(
            runCatching { DirectionPermission.valueOf(initial?.directionPermission ?: DirectionPermission.BOTH.name) }
                .getOrDefault(DirectionPermission.BOTH)
        )
    }
    var buyConditions by remember {
        mutableStateOf(
            initial?.buyConditions ?: "EMA 50 above EMA 200 | RSI above 50 | Bullish candle confirmation"
        )
    }
    var sellConditions by remember {
        mutableStateOf(
            initial?.sellConditions ?: "EMA 50 below EMA 200 | RSI below 50 | Bearish candle confirmation"
        )
    }
    var lotText by remember { mutableStateOf((initial?.lotSize ?: 0.01).toString()) }
    var slText by remember { mutableStateOf((initial?.stopLossPoints ?: 250.0).toString()) }
    var tpText by remember { mutableStateOf((initial?.takeProfitPoints ?: 500.0).toString()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Create Strategy" else "Edit Strategy") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Strategy Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { symbol = it.uppercase().trim() },
                    label = { Text("Instrument Symbol") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Timeframe", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SupportedConstants.TIMEFRAMES.forEach { tf ->
                        FilterChip(selected = timeframe == tf, onClick = { timeframe = tf }, label = { Text(tf) })
                    }
                }

                Text("Condition Logic", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LogicOperator.entries.forEach { op ->
                        FilterChip(selected = logic == op, onClick = { logic = op }, label = { Text(op.label) })
                    }
                }

                Text("Quick-Add Indicator Conditions (tap to append to BUY)", style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SupportedConstants.STRATEGY_INDICATOR_PRESETS.take(8).forEach { preset ->
                        FilterChip(
                            selected = buyConditions.contains(preset, ignoreCase = true),
                            onClick = {
                                buyConditions = if (buyConditions.isBlank()) preset else "$buyConditions | $preset"
                            },
                            label = { Text(preset) }
                        )
                    }
                }

                OutlinedTextField(
                    value = buyConditions,
                    onValueChange = { buyConditions = it },
                    label = { Text("BUY Conditions (separate with |)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = sellConditions,
                    onValueChange = { sellConditions = it },
                    label = { Text("SELL Conditions (separate with |)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Direction Permission", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DirectionPermission.entries.forEach { perm ->
                        FilterChip(selected = direction == perm, onClick = { direction = perm }, label = { Text(perm.label) })
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lotText,
                        onValueChange = { lotText = it },
                        label = { Text("Lot") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = slText,
                        onValueChange = { slText = it },
                        label = { Text("SL") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tpText,
                        onValueChange = { tpText = it },
                        label = { Text("TP") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                validationError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lot = lotText.toDoubleOrNull()
                    val sl = slText.toDoubleOrNull()
                    val tp = tpText.toDoubleOrNull()
                    when {
                        name.isBlank() -> validationError = "Enter a strategy name."
                        symbol.isBlank() -> validationError = "Enter a trading symbol."
                        buyConditions.isBlank() && sellConditions.isBlank() ->
                            validationError = "Add at least one BUY or SELL condition."
                        lot == null || lot <= 0.0 -> validationError = "Lot size must be > 0."
                        sl == null || sl < 0.0 -> validationError = "Stop Loss must be >= 0."
                        tp == null || tp < 0.0 -> validationError = "Take Profit must be >= 0."
                        else -> {
                            onConfirm(
                                StrategyEntity(
                                    id = initial?.id ?: 0L,
                                    name = name.trim(),
                                    symbol = symbol,
                                    timeframe = timeframe,
                                    logicOperator = logic.name,
                                    buyConditions = buyConditions.trim(),
                                    sellConditions = sellConditions.trim(),
                                    lotSize = lot,
                                    stopLossPoints = sl,
                                    takeProfitPoints = tp,
                                    directionPermission = direction.name,
                                    isEnabled = initial?.isEnabled ?: true,
                                    isTemplate = initial?.isTemplate ?: false,
                                    updatedAtEpochMs = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
