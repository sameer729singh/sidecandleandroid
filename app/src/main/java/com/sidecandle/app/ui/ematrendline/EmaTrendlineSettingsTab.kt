package com.sidecandle.app.ui.ematrendline

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.ematrendline.EmaTrailReference
import com.sidecandle.app.ematrendline.EmaTrendlineConfig
import com.sidecandle.app.ematrendline.EmaTrendlineExecutionMode
import com.sidecandle.app.ematrendline.StopLossBufferMode
import com.sidecandle.app.ematrendline.TrailingStopMode
import com.sidecandle.app.ui.components.ExpandableSectionCard
import com.sidecandle.app.ui.components.TerminalCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmaTrendlineSettingsTab(
    config: EmaTrendlineConfig,
    liveConfirmed: Boolean,
    onSave: (EmaTrendlineConfig) -> Unit,
    onResetDefaults: () -> Unit,
    onRequestLiveMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var symbol by remember { mutableStateOf(config.symbol) }
    var use1m by remember { mutableStateOf(config.use1mConfirmation) }
    var confirm1mBars by remember { mutableStateOf(config.confirm1mWindowBars.toString()) }

    var enableChop by remember { mutableStateOf(config.enableChopFilter) }
    var minSlope by remember { mutableStateOf(config.minEma200SlopeAtrRatio.toString()) }
    var minAtrPct by remember { mutableStateOf(config.minAtrPercentOfPrice.toString()) }
    var minDistEma200 by remember { mutableStateOf(config.minDistanceFromEma200Atr.toString()) }
    var enableEmaSep by remember { mutableStateOf(config.enableEmaSeparationFilter) }
    var minEmaSep by remember { mutableStateOf(config.minEma9To20SeparationAtr.toString()) }

    var pivotLength by remember { mutableStateOf(config.pivotLength.toString()) }
    var minTouches by remember { mutableStateOf(config.minTrendlineTouches.toString()) }
    var touchTolAtr by remember { mutableStateOf(config.touchToleranceAtr.toString()) }
    var minPivotDist by remember { mutableStateOf(config.minPivotDistanceBars.toString()) }
    var maxLineAge by remember { mutableStateOf(config.maxTrendlineAgeBars.toString()) }
    var maxSteepness by remember { mutableStateOf(config.maxTrendlineSteepnessAtrPerBar.toString()) }

    var enableCandleStrength by remember { mutableStateOf(config.enableCandleStrengthFilter) }
    var minBodyRange by remember { mutableStateOf(config.minBreakoutBodyToRange.toString()) }
    var minBodyAtr by remember { mutableStateOf(config.minBreakoutBodyToAtr.toString()) }

    var slMode by remember { mutableStateOf(config.slBufferMode) }
    var slBufferVal by remember { mutableStateOf(config.slBufferValue.toString()) }
    var minRR by remember { mutableStateOf(config.minRiskRewardRatio.toString()) }
    var enablePartialTp by remember { mutableStateOf(config.enablePartialTakeProfit) }
    var partialTpPct by remember { mutableStateOf(config.partialTakeProfitPercent.toString()) }

    var enableBe by remember { mutableStateOf(config.enableBreakeven) }
    var beTriggerR by remember { mutableStateOf(config.breakevenTriggerR.toString()) }
    var costBufferPts by remember { mutableStateOf(config.estimatedCostBufferPoints.toString()) }
    var trailingMode by remember { mutableStateOf(config.trailingMode) }
    var emaTrailRef by remember { mutableStateOf(config.emaTrailReference) }

    var maxAllocPct by remember { mutableStateOf(config.maxEquityAllocationPercent.toString()) }
    var riskPct by remember { mutableStateOf(config.riskPercentPerTrade.toString()) }
    var maxOpen by remember { mutableStateOf(config.maxOpenPositions.toString()) }
    var maxDailyLossPct by remember { mutableStateOf(config.maxDailyLossPercent.toString()) }
    var maxConsecLosses by remember { mutableStateOf(config.maxConsecutiveLosses.toString()) }
    var maxDailyTrades by remember { mutableStateOf(config.maxDailyTrades.toString()) }

    var showOverlay by remember { mutableStateOf(config.showChartOverlay) }
    var showEma20 by remember { mutableStateOf(config.showEma20Overlay) }
    var showEma200 by remember { mutableStateOf(config.showEma200Overlay) }
    var showTrendlines by remember { mutableStateOf(config.showTrendlinesOverlay) }
    var showPivots by remember { mutableStateOf(config.showPivotsOverlay) }
    var showLevels by remember { mutableStateOf(config.showTradeLevelsOverlay) }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(config) {
        symbol = config.symbol
        use1m = config.use1mConfirmation
        confirm1mBars = config.confirm1mWindowBars.toString()
        enableChop = config.enableChopFilter
        minSlope = config.minEma200SlopeAtrRatio.toString()
        minAtrPct = config.minAtrPercentOfPrice.toString()
        minDistEma200 = config.minDistanceFromEma200Atr.toString()
        enableEmaSep = config.enableEmaSeparationFilter
        minEmaSep = config.minEma9To20SeparationAtr.toString()
        pivotLength = config.pivotLength.toString()
        minTouches = config.minTrendlineTouches.toString()
        touchTolAtr = config.touchToleranceAtr.toString()
        minPivotDist = config.minPivotDistanceBars.toString()
        maxLineAge = config.maxTrendlineAgeBars.toString()
        maxSteepness = config.maxTrendlineSteepnessAtrPerBar.toString()
        enableCandleStrength = config.enableCandleStrengthFilter
        minBodyRange = config.minBreakoutBodyToRange.toString()
        minBodyAtr = config.minBreakoutBodyToAtr.toString()
        slMode = config.slBufferMode
        slBufferVal = config.slBufferValue.toString()
        minRR = config.minRiskRewardRatio.toString()
        enablePartialTp = config.enablePartialTakeProfit
        partialTpPct = config.partialTakeProfitPercent.toString()
        enableBe = config.enableBreakeven
        beTriggerR = config.breakevenTriggerR.toString()
        costBufferPts = config.estimatedCostBufferPoints.toString()
        trailingMode = config.trailingMode
        emaTrailRef = config.emaTrailReference
        maxAllocPct = config.maxEquityAllocationPercent.toString()
        riskPct = config.riskPercentPerTrade.toString()
        maxOpen = config.maxOpenPositions.toString()
        maxDailyLossPct = config.maxDailyLossPercent.toString()
        maxConsecLosses = config.maxConsecutiveLosses.toString()
        maxDailyTrades = config.maxDailyTrades.toString()
        showOverlay = config.showChartOverlay
        showEma20 = config.showEma20Overlay
        showEma200 = config.showEma200Overlay
        showTrendlines = config.showTrendlinesOverlay
        showPivots = config.showPivotsOverlay
        showLevels = config.showTradeLevelsOverlay
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Execution Mode Card
        TerminalCard {
            Text("Execution Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = config.executionMode == EmaTrendlineExecutionMode.PAPER,
                    onClick = { onSave(config.copy(executionMode = EmaTrendlineExecutionMode.PAPER)) },
                    label = { Text("Paper Trading (Safe Default)") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("etb_mode_paper_chip")
                )
                FilterChip(
                    selected = config.executionMode == EmaTrendlineExecutionMode.LIVE,
                    onClick = { if (!liveConfirmed) onRequestLiveMode() else onSave(config.copy(executionMode = EmaTrendlineExecutionMode.LIVE)) },
                    label = { Text("Live") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("etb_mode_live_chip")
                )
            }
        }

        CollapsibleSettingsSection(
            title = "Market & Timeframes",
            subtitle = "$symbol • Primary 15m${if (use1m) " • 1m Confirm ON" else ""}",
            initiallyExpanded = true
        ) {
            OutlinedTextField(
                value = symbol,
                onValueChange = { symbol = it.uppercase().trim() },
                label = { Text("Trading Instrument") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("etb_input_symbol")
            )
            SwitchSettingRow("Optional 1-Minute Confirmation", "Wait for 1m close confirmation after 15m breakout", use1m) { use1m = it }
            if (use1m) {
                NumInputField("1m Window (bars)", confirm1mBars, { confirm1mBars = it })
            }
        }

        CollapsibleSettingsSection(
            title = "Sideways Chop Filter (200 EMA)",
            subtitle = if (enableChop) "Active • Blocks flat/ranging chop" else "Disabled",
            initiallyExpanded = false
        ) {
            SwitchSettingRow("Enable Chop Filter", "Avoid sideways entries around 200 EMA", enableChop) { enableChop = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Min Slope (ATR)", minSlope, { minSlope = it }, Modifier.weight(1f))
                NumInputField("Min ATR (%)", minAtrPct, { minAtrPct = it }, Modifier.weight(1f))
            }
            NumInputField("Min Distance from 200 EMA (ATR)", minDistEma200, { minDistEma200 = it })
            SwitchSettingRow("EMA 9/20 Separation Filter", "Avoid tangled fast/mid EMAs", enableEmaSep) { enableEmaSep = it }
            if (enableEmaSep) {
                NumInputField("Min 9/20 Separation (ATR)", minEmaSep, { minEmaSep = it })
            }
        }

        CollapsibleSettingsSection(
            title = "Pivot & Trendline Geometry",
            subtitle = "Pivot $pivotLength • ≥$minTouches touches • Max age $maxLineAge",
            initiallyExpanded = false
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Pivot Length", pivotLength, { pivotLength = it }, Modifier.weight(1f))
                NumInputField("Min Touches", minTouches, { minTouches = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Touch Tol (ATR)", touchTolAtr, { touchTolAtr = it }, Modifier.weight(1f))
                NumInputField("Min Pivot Gap", minPivotDist, { minPivotDist = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Max Age (bars)", maxLineAge, { maxLineAge = it }, Modifier.weight(1f))
                NumInputField("Max Steep (ATR/bar)", maxSteepness, { maxSteepness = it }, Modifier.weight(1f))
            }
            SwitchSettingRow("Candle-Strength Filter", "Ignore weak doji breakout pokes", enableCandleStrength) { enableCandleStrength = it }
            if (enableCandleStrength) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumInputField("Body/Range (0–1)", minBodyRange, { minBodyRange = it }, Modifier.weight(1f))
                    NumInputField("Body/ATR", minBodyAtr, { minBodyAtr = it }, Modifier.weight(1f))
                }
            }
        }

        CollapsibleSettingsSection(
            title = "Stop Loss, R:R & Partial Profit",
            subtitle = "Min 1:$minRR • ${slMode.label} ($slBufferVal)",
            initiallyExpanded = false
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StopLossBufferMode.entries.forEach { m ->
                    FilterChip(
                        selected = slMode == m,
                        onClick = { slMode = m },
                        label = { Text(m.label) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("SL Buffer (${slMode.unitHint})", slBufferVal, { slBufferVal = it }, Modifier.weight(1f))
                NumInputField("Min R:R Ratio", minRR, { minRR = it }, Modifier.weight(1f))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("2.0", "3.0", "4.0", "5.0").forEach { rr ->
                    FilterChip(selected = minRR == rr, onClick = { minRR = rr }, label = { Text("1:${rr.removeSuffix(".0")}") }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            SwitchSettingRow("Partial Take Profit at TP1", "Close part at prior swing & trail runner", enablePartialTp) { enablePartialTp = it }
            if (enablePartialTp) {
                NumInputField("Partial Close %", partialTpPct, { partialTpPct = it })
            }
        }

        CollapsibleSettingsSection(
            title = "Breakeven & Trailing Stop",
            subtitle = "${trailingMode.label} • BE @ 1:${beTriggerR}R",
            initiallyExpanded = false
        ) {
            SwitchSettingRow("Auto Breakeven", "Move SL to entry + cost buffer (never widens)", enableBe) { enableBe = it }
            if (enableBe) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumInputField("BE Trigger (R)", beTriggerR, { beTriggerR = it }, Modifier.weight(1f))
                    NumInputField("Cost Buffer (pts)", costBufferPts, { costBufferPts = it }, Modifier.weight(1f))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TrailingStopMode.entries.forEach { m ->
                    FilterChip(selected = trailingMode == m, onClick = { trailingMode = m }, label = { Text(m.label) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            if (trailingMode == TrailingStopMode.EMA_9_20) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EmaTrailReference.entries.forEach { ref ->
                        FilterChip(selected = emaTrailRef == ref, onClick = { emaTrailRef = ref }, label = { Text(ref.label) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
            }
        }

        CollapsibleSettingsSection(
            title = "Capital Allocation & Risk Limits",
            subtitle = "Alloc cap $maxAllocPct% • Risk $riskPct%/trade",
            initiallyExpanded = false
        ) {
            Text(
                text = "Max Equity Allocation % and Risk % per Trade are enforced independently. Every order always attaches a hard Stop Loss.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Max Allocation %", maxAllocPct, { maxAllocPct = it }, Modifier.weight(1f))
                NumInputField("Risk % / Trade", riskPct, { riskPct = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Max Open Pos", maxOpen, { maxOpen = it }, Modifier.weight(1f))
                NumInputField("Max Daily Trades", maxDailyTrades, { maxDailyTrades = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumInputField("Max Daily Loss %", maxDailyLossPct, { maxDailyLossPct = it }, Modifier.weight(1f))
                NumInputField("Max Consec Losses", maxConsecLosses, { maxConsecLosses = it }, Modifier.weight(1f))
            }
        }

        CollapsibleSettingsSection(
            title = "Chart Visual Overlays",
            subtitle = if (showOverlay) "Visible on existing chart" else "Hidden",
            initiallyExpanded = false
        ) {
            SwitchSettingRow("Show Bot Overlay on Chart", "Plot on existing Side Candle chart", showOverlay) { showOverlay = it }
            SwitchSettingRow("EMA 20 Line", "Teal intermediate trend line", showEma20) { showEma20 = it }
            SwitchSettingRow("EMA 200 Line", "Rose macro trend filter line", showEma200) { showEma200 = it }
            SwitchSettingRow("Auto Trendlines", "Descending resistance / ascending support", showTrendlines) { showTrendlines = it }
            SwitchSettingRow("Confirmed Pivots", "Non-repainting wick pivot dots", showPivots) { showPivots = it }
            SwitchSettingRow("Entry / SL / TP / BE Levels", "Horizontal active trade lines", showLevels) { showLevels = it }
        }

        validationError?.let {
            Text(it, color = BearishCrimson, style = MaterialTheme.typography.bodySmall)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onResetDefaults,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("etb_reset_defaults_button")
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Defaults")
            }
            Button(
                onClick = {
                    val cleanSym = symbol.trim().uppercase()
                    val alloc = maxAllocPct.toDoubleOrNull()
                    val risk = riskPct.toDoubleOrNull()
                    val rr = minRR.toDoubleOrNull()
                    val pLen = pivotLength.toIntOrNull()
                    val touches = minTouches.toIntOrNull()
                    when {
                        cleanSym.isBlank() -> validationError = "Enter a valid instrument symbol."
                        alloc == null || alloc !in 1.0..100.0 -> validationError = "Allocation % must be 1–100."
                        risk == null || risk !in 0.1..10.0 -> validationError = "Risk % must be 0.1–10."
                        rr == null || rr < 1.0 -> validationError = "Min R:R must be >= 1.0."
                        pLen == null || pLen !in 2..10 -> validationError = "Pivot length must be 2–10."
                        touches == null || touches !in 2..5 -> validationError = "Min touches must be 2–5."
                        else -> {
                            validationError = null
                            onSave(
                                config.copy(
                                    symbol = cleanSym,
                                    use1mConfirmation = use1m,
                                    confirm1mWindowBars = confirm1mBars.toIntOrNull() ?: config.confirm1mWindowBars,
                                    enableChopFilter = enableChop,
                                    minEma200SlopeAtrRatio = minSlope.toDoubleOrNull() ?: config.minEma200SlopeAtrRatio,
                                    minAtrPercentOfPrice = minAtrPct.toDoubleOrNull() ?: config.minAtrPercentOfPrice,
                                    minDistanceFromEma200Atr = minDistEma200.toDoubleOrNull() ?: config.minDistanceFromEma200Atr,
                                    enableEmaSeparationFilter = enableEmaSep,
                                    minEma9To20SeparationAtr = minEmaSep.toDoubleOrNull() ?: config.minEma9To20SeparationAtr,
                                    pivotLength = pLen,
                                    minTrendlineTouches = touches,
                                    touchToleranceAtr = touchTolAtr.toDoubleOrNull() ?: config.touchToleranceAtr,
                                    minPivotDistanceBars = minPivotDist.toIntOrNull() ?: config.minPivotDistanceBars,
                                    maxTrendlineAgeBars = maxLineAge.toIntOrNull() ?: config.maxTrendlineAgeBars,
                                    maxTrendlineSteepnessAtrPerBar = maxSteepness.toDoubleOrNull() ?: config.maxTrendlineSteepnessAtrPerBar,
                                    enableCandleStrengthFilter = enableCandleStrength,
                                    minBreakoutBodyToRange = minBodyRange.toDoubleOrNull() ?: config.minBreakoutBodyToRange,
                                    minBreakoutBodyToAtr = minBodyAtr.toDoubleOrNull() ?: config.minBreakoutBodyToAtr,
                                    slBufferMode = slMode,
                                    slBufferValue = slBufferVal.toDoubleOrNull() ?: config.slBufferValue,
                                    minRiskRewardRatio = rr,
                                    enablePartialTakeProfit = enablePartialTp,
                                    partialTakeProfitPercent = partialTpPct.toDoubleOrNull() ?: config.partialTakeProfitPercent,
                                    enableBreakeven = enableBe,
                                    breakevenTriggerR = beTriggerR.toDoubleOrNull() ?: config.breakevenTriggerR,
                                    estimatedCostBufferPoints = costBufferPts.toDoubleOrNull() ?: config.estimatedCostBufferPoints,
                                    trailingMode = trailingMode,
                                    emaTrailReference = emaTrailRef,
                                    maxEquityAllocationPercent = alloc,
                                    riskPercentPerTrade = risk,
                                    maxOpenPositions = maxOpen.toIntOrNull() ?: config.maxOpenPositions,
                                    maxDailyLossPercent = maxDailyLossPct.toDoubleOrNull() ?: config.maxDailyLossPercent,
                                    maxConsecutiveLosses = maxConsecLosses.toIntOrNull() ?: config.maxConsecutiveLosses,
                                    maxDailyTrades = maxDailyTrades.toIntOrNull() ?: config.maxDailyTrades,
                                    showChartOverlay = showOverlay,
                                    showEma20Overlay = showEma20,
                                    showEma200Overlay = showEma200,
                                    showTrendlinesOverlay = showTrendlines,
                                    showPivotsOverlay = showPivots,
                                    showTradeLevelsOverlay = showLevels
                                ).sanitized()
                            )
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BullishEmerald, contentColor = OnBullishEmerald),
                modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("etb_save_settings_button")
            ) {
                Icon(Icons.Filled.Save, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save Settings", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NumInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun CollapsibleSettingsSection(
    title: String,
    subtitle: String,
    initiallyExpanded: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember(title) { mutableStateOf(initiallyExpanded) }
    ExpandableSectionCard(
        title = title,
        subtitle = subtitle,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        content = content
    )
}

