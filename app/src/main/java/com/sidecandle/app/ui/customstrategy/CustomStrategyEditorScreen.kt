package com.sidecandle.app.ui.customstrategy

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.TerminalSurfaceElevated
import com.sidecandle.app.customstrategy.BotParamInspector
import com.sidecandle.app.customstrategy.CustomStrategyTemplates
import com.sidecandle.app.customstrategy.DiagnosticSeverity
import com.sidecandle.app.customstrategy.OhlcvCsvParser
import com.sidecandle.app.customstrategy.SandboxedScriptEngine
import com.sidecandle.app.customstrategy.StrategyDefaults
import com.sidecandle.app.customstrategy.StrategyExecutionMode
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.customstrategy.StrategyValidationResult
import com.sidecandle.app.db.BotVersionEntity
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomStrategyEditorScreen(
    existingStrategy: CustomStrategyEntity?,
    onSaveStrategy: (CustomStrategyEntity, onSaved: (Long) -> Unit) -> Unit,
    onExportStrategy: (CustomStrategyEntity) -> Unit,
    onOpenMonitorAndBacktest: (Long) -> Unit,
    onShowMessage: (String) -> Unit,
    versions: List<BotVersionEntity> = emptyList(),
    onRestoreVersion: ((BotVersionEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var name by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(existingStrategy?.name ?: "My MT5 EMA Bot")
    }
    var description by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(existingStrategy?.description ?: "Sandboxed MT5-style trading bot")
    }
    var language by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(StrategyLanguage.fromRaw(existingStrategy?.language ?: StrategyLanguage.PYTHON_MT5_BOT.name))
    }
    var selectedInstruments by remember(existingStrategy?.id) {
        mutableStateOf(
            StrategyDefaults.parseInstruments(existingStrategy?.instrumentsCsv ?: "XAUUSD").toSet()
        )
    }
    var timeframe by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(StrategyDefaults.normalizeTimeframe(existingStrategy?.timeframe ?: "5m"))
    }
    var executionMode by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(
            StrategyExecutionMode.fromRaw(existingStrategy?.executionMode ?: StrategyExecutionMode.PAPER_TRADING.name)
        )
    }
    var liveModeConfirmed by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(existingStrategy?.liveModeConfirmed ?: false)
    }
    var lotSizeText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.lotSize ?: 0.05).toString())
    }
    var slPointsText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.stopLossPoints ?: 250.0).toInt().toString())
    }
    var tpPointsText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.takeProfitPoints ?: 500.0).toInt().toString())
    }
    var requireStopLoss by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(existingStrategy?.requireStopLoss ?: true)
    }
    var maxOpenTradesText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.maxOpenTrades ?: 3).toString())
    }
    var maxDailyLossText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.maxDailyLossUsd ?: 250.0).toInt().toString())
    }
    var maxSpreadPointsText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.maxSpreadPoints ?: 60.0).toInt().toString())
    }
    var trailingStopPointsText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.trailingStopPoints ?: 0.0).toInt().toString())
    }
    var breakevenTriggerPointsText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.breakevenTriggerPoints ?: 0.0).toInt().toString())
    }
    var breakevenOffsetPointsText by rememberSaveable(existingStrategy?.id) {
        mutableStateOf((existingStrategy?.breakevenOffsetPoints ?: 2.0).toInt().toString())
    }
    var notifyOnTradeFill by rememberSaveable(existingStrategy?.id) {
        mutableStateOf(existingStrategy?.notifyOnTradeFill ?: true)
    }
    var codeField by remember(existingStrategy?.id) {
        mutableStateOf(
            TextFieldValue(
                existingStrategy?.code ?: CustomStrategyTemplates.STARTER_MT5_BOT_CODE
            )
        )
    }

    var configExpanded by rememberSaveable { mutableStateOf(existingStrategy == null) }
    var findReplaceVisible by rememberSaveable { mutableStateOf(false) }
    var findQuery by rememberSaveable { mutableStateOf("") }
    var replaceQuery by rememberSaveable { mutableStateOf("") }
    var showDocsDialog by rememberSaveable { mutableStateOf(false) }
    var showMql5Dialog by rememberSaveable { mutableStateOf(false) }
    var showVersionHistoryDialog by rememberSaveable { mutableStateOf(false) }
    var showLiveConfirmDialog by rememberSaveable { mutableStateOf(false) }

    var validation by remember {
        mutableStateOf<StrategyValidationResult>(
            SandboxedScriptEngine.validate(codeField.text, language)
        )
    }

    LaunchedEffect(codeField.text, language) {
        validation = SandboxedScriptEngine.validate(codeField.text, language)
    }

    val errorLines = remember(validation) {
        validation.diagnostics
            .filter { it.severity == DiagnosticSeverity.ERROR }
            .map { it.line }
            .toSet()
    }

    val syntaxTransformation = remember(language, errorLines) {
        StrategySyntaxVisualTransformation(language = language, errorLines = errorLines)
    }

    val completions = remember(language) { CodeEditorHelpers.completionsFor(language) }
    val (matchedPrefix, contextualItems) = remember(codeField, language) {
        CodeEditorHelpers.contextualSuggestions(codeField, language)
    }
    val extractedBotParams = remember(codeField.text, language) {
        if (language == StrategyLanguage.PYTHON_MT5_BOT) {
            BotParamInspector.extractParams(codeField.text)
        } else {
            emptyList()
        }
    }

    // Android Storage Access Framework document picker for importing strategy code files (.scstrat/.py/.pine/.txt)
    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: return@runCatching
                val draft = OhlcvCsvParser.importStrategyText(raw, uri.lastPathSegment ?: "Imported")
                name = draft.name
                if (draft.description.isNotBlank()) description = draft.description
                language = draft.language
                selectedInstruments = StrategyDefaults.parseInstruments(draft.instrumentsCsv).ifEmpty { listOf("XAUUSD") }.toSet()
                timeframe = draft.timeframe
                codeField = TextFieldValue(draft.code)
                onShowMessage("Loaded '${draft.name}' (${draft.language.shortBadge}) into editor.")
            }.onFailure { err ->
                onShowMessage("Failed to import file: ${err.message}")
            }
        }
    }

    fun buildCurrentEntity(): CustomStrategyEntity {
        val lot = lotSizeText.toDoubleOrNull()?.coerceIn(0.01, 10.0) ?: 0.05
        val sl = slPointsText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 250.0
        val tp = tpPointsText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 500.0
        val maxTrades = maxOpenTradesText.toIntOrNull()?.coerceIn(1, 50) ?: 3
        val maxDailyLoss = maxDailyLossText.toDoubleOrNull()?.coerceIn(10.0, 100000.0) ?: 250.0
        val maxSpread = maxSpreadPointsText.toDoubleOrNull()?.coerceIn(1.0, 5000.0) ?: 60.0
        val trailingPts = trailingStopPointsText.toDoubleOrNull()?.coerceIn(0.0, 50000.0) ?: 0.0
        val beTriggerPts = breakevenTriggerPointsText.toDoubleOrNull()?.coerceIn(0.0, 50000.0) ?: 0.0
        val beOffsetPts = breakevenOffsetPointsText.toDoubleOrNull()?.coerceIn(0.0, 5000.0) ?: 2.0
        val instruments = selectedInstruments.ifEmpty { setOf("XAUUSD") }.joinToString(",")
        return (existingStrategy ?: CustomStrategyEntity(
            name = name,
            code = codeField.text
        )).copy(
            name = name.trim().ifBlank { "Untitled Trading Bot" },
            description = description.trim(),
            language = language.name,
            instrumentsCsv = instruments,
            timeframe = timeframe,
            code = codeField.text,
            executionMode = executionMode.name,
            liveModeConfirmed = executionMode == StrategyExecutionMode.LIVE_TRADING && liveModeConfirmed,
            lotSize = lot,
            stopLossPoints = sl,
            takeProfitPoints = tp,
            requireStopLoss = requireStopLoss,
            maxOpenTrades = maxTrades,
            maxDailyLossUsd = maxDailyLoss,
            maxSpreadPoints = maxSpread,
            trailingStopPoints = trailingPts,
            breakevenTriggerPoints = beTriggerPts,
            breakevenOffsetPoints = beOffsetPts,
            notifyOnTradeFill = notifyOnTradeFill,
            lastValidationPassed = validation.isValid,
            lastValidationSummary = validation.summary
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 820.dp),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. BOT METADATA, EXECUTION MODE & ENGINE RISK FIREWALL CARD (COLLAPSIBLE)
        item(key = "strategy_config") {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = null,
                            tint = DiagnosticCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = name.ifBlank { "New Trading Bot" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (existingStrategy != null) {
                                    StatusBadge(
                                        label = "v${existingStrategy.versionNumber}",
                                        containerColor = DiagnosticCyanContainer,
                                        contentColor = DiagnosticCyan
                                    )
                                }
                            }
                            Text(
                                text = "${selectedInstruments.joinToString(", ")} • $timeframe • ${executionMode.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = { configExpanded = !configExpanded },
                        modifier = Modifier.testTag("toggle_editor_config_button")
                    ) {
                        Icon(
                            imageVector = if (configExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (configExpanded) "Collapse config" else "Expand config"
                        )
                    }
                }

                AnimatedVisibility(visible = configExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Bot / Strategy Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_strategy_name_input")
                        )
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Description") },
                            maxLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_strategy_desc_input")
                        )

                        // Language Mode Selector (Scrollable for 3 modes)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Scripting Language",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StrategyLanguage.entries.forEach { langOption ->
                                    val selected = language == langOption
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            if (language != langOption) {
                                                language = langOption
                                                val isStarter = codeField.text == CustomStrategyTemplates.STARTER_MT5_BOT_CODE ||
                                                    codeField.text == CustomStrategyTemplates.STARTER_PYTHON_CODE ||
                                                    codeField.text == CustomStrategyTemplates.STARTER_PINE_CODE
                                                if (existingStrategy == null && isStarter) {
                                                    codeField = TextFieldValue(
                                                        when (langOption) {
                                                            StrategyLanguage.PYTHON_MT5_BOT -> CustomStrategyTemplates.STARTER_MT5_BOT_CODE
                                                            StrategyLanguage.PINE_COMPAT -> CustomStrategyTemplates.STARTER_PINE_CODE
                                                            StrategyLanguage.PYTHON_API -> CustomStrategyTemplates.STARTER_PYTHON_CODE
                                                        }
                                                    )
                                                }
                                            }
                                        },
                                        label = { Text(langOption.displayName) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = DiagnosticCyanContainer,
                                            selectedLabelColor = DiagnosticCyan
                                        ),
                                        modifier = Modifier.testTag("lang_chip_${langOption.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        // Instruments Multi-Select
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Trading Instruments",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                StrategyDefaults.AVAILABLE_INSTRUMENTS.forEach { sym ->
                                    val checked = sym in selectedInstruments
                                    FilterChip(
                                        selected = checked,
                                        onClick = {
                                            selectedInstruments = if (checked && selectedInstruments.size > 1) {
                                                selectedInstruments - sym
                                            } else {
                                                selectedInstruments + sym
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = sym,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontSize = 11.sp
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = BullishEmeraldContainer,
                                            selectedLabelColor = BullishEmerald
                                        )
                                    )
                                }
                            }
                        }

                        // Timeframe Selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Chart Timeframe",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StrategyDefaults.AVAILABLE_TIMEFRAMES.forEach { tf ->
                                    FilterChip(
                                        selected = timeframe == tf,
                                        onClick = { timeframe = tf },
                                        label = { Text(tf, fontFamily = JetBrainsMonoFontFamily) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = DiagnosticCyanContainer,
                                            selectedLabelColor = DiagnosticCyan
                                        )
                                    )
                                }
                            }
                        }

                        // Execution Mode (Paper Default / Alert Only / Live Behind Warning)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Execution Mode (Paper Default • Live Off Until Confirmed)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StrategyExecutionMode.entries.forEach { modeOpt ->
                                    val selected = executionMode == modeOpt
                                    val (bg, fg) = when (modeOpt) {
                                        StrategyExecutionMode.ALERT_ONLY -> DiagnosticCyanContainer to DiagnosticCyan
                                        StrategyExecutionMode.PAPER_TRADING -> GoldAmberContainer to GoldAmber
                                        StrategyExecutionMode.LIVE_TRADING -> BearishCrimsonContainer to BearishCrimson
                                    }
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            if (modeOpt == StrategyExecutionMode.LIVE_TRADING && !liveModeConfirmed) {
                                                showLiveConfirmDialog = true
                                            } else {
                                                executionMode = modeOpt
                                            }
                                        },
                                        label = { Text(modeOpt.label, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = bg,
                                            selectedLabelColor = fg
                                        ),
                                        modifier = Modifier.testTag("mode_chip_${modeOpt.name.lowercase()}")
                                    )
                                }
                            }
                            Text(
                                text = executionMode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Order Defaults (Max Lot / SL / TP)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = lotSizeText,
                                onValueChange = { lotSizeText = it },
                                label = { Text("Max Lot") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = slPointsText,
                                onValueChange = { slPointsText = it },
                                label = { Text("SL pts") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = tpPointsText,
                                onValueChange = { tpPointsText = it },
                                label = { Text("TP pts") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Engine-Enforced Risk Limits Firewall
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = TerminalSurfaceElevated,
                            border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Shield,
                                        contentDescription = null,
                                        tint = GoldAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Engine-Enforced Risk Limits",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = GoldAmber,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Require Stop Loss",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Reject bot orders without a valid SL price",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = requireStopLoss,
                                        onCheckedChange = { requireStopLoss = it },
                                        modifier = Modifier.testTag("require_sl_switch")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = maxOpenTradesText,
                                        onValueChange = { maxOpenTradesText = it },
                                        label = { Text("Max Trades") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("max_open_trades_input")
                                    )
                                    OutlinedTextField(
                                        value = maxDailyLossText,
                                        onValueChange = { maxDailyLossText = it },
                                        label = { Text("Max Loss $") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("max_daily_loss_input")
                                    )
                                    OutlinedTextField(
                                        value = maxSpreadPointsText,
                                        onValueChange = { maxSpreadPointsText = it },
                                        label = { Text("Spread pts") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("max_spread_input")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = trailingStopPointsText,
                                        onValueChange = { trailingStopPointsText = it },
                                        label = { Text("Trail SL pts") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_trailing_stop_input")
                                    )
                                    OutlinedTextField(
                                        value = breakevenTriggerPointsText,
                                        onValueChange = { breakevenTriggerPointsText = it },
                                        label = { Text("BE Trig pts") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_be_trigger_input")
                                    )
                                    OutlinedTextField(
                                        value = breakevenOffsetPointsText,
                                        onValueChange = { breakevenOffsetPointsText = it },
                                        label = { Text("BE Lock +pt") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_be_offset_input")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = "Trade-Fill & Protection Alerts",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Alert on entries, breakeven lock, trailing SL & closes",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = notifyOnTradeFill,
                                        onCheckedChange = { notifyOnTradeFill = it },
                                        modifier = Modifier.testTag("editor_notify_fill_switch")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1b. TWO-WAY QUICK BOT PARAMETERS (MQL5 / Python self.set_param controls)
        if (extractedBotParams.isNotEmpty()) {
            item(key = "bot_quick_params") {
                BotQuickParamsCard(
                    params = extractedBotParams,
                    onParamUpdated = { paramName, newLiteral, numericValue ->
                        val updatedCode = BotParamInspector.updateParam(
                            code = codeField.text,
                            name = paramName,
                            newLiteral = newLiteral
                        )
                        if (updatedCode != codeField.text) {
                            codeField = TextFieldValue(
                                text = updatedCode,
                                selection = codeField.selection
                            )
                        }
                        if (numericValue != null) {
                            when (paramName) {
                                "lots", "lot_size" -> if (numericValue > 0.0) {
                                    lotSizeText = newLiteral
                                }
                                "sl_points" -> {
                                    slPointsText = numericValue.toInt().coerceAtLeast(0).toString()
                                    requireStopLoss = numericValue > 0.0
                                }
                                "tp_points" -> {
                                    tpPointsText = numericValue.toInt().coerceAtLeast(0).toString()
                                }
                                "max_spread" -> if (numericValue > 0.0) {
                                    maxSpreadPointsText = numericValue.toInt().toString()
                                }
                            }
                        }
                    }
                )
            }
        }

        // 2. PROFESSIONAL CODE EDITOR TOOLBAR
        item(key = "editor_toolbar") {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Code,
                            contentDescription = null,
                            tint = BullishEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Bot Code Editor",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        StatusBadge(
                            label = language.shortBadge,
                            containerColor = DiagnosticCyanContainer,
                            contentColor = DiagnosticCyan
                        )
                    }
                    StatusBadge(
                        label = if (validation.isValid) "VALID" else "${validation.errorCount} ERR",
                        containerColor = if (validation.isValid) BullishEmeraldContainer else BearishCrimsonContainer,
                        contentColor = if (validation.isValid) BullishEmerald else BearishCrimson
                    )
                }

                // Action icon row: Validate, Paste MQL5, History, Find, Copy, Paste, Import, Export, Docs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EditorToolbarChip(
                        icon = Icons.Filled.CheckCircle,
                        label = "Validate",
                        tint = BullishEmerald,
                        testTag = "editor_validate_button",
                        onClick = {
                            validation = SandboxedScriptEngine.validate(codeField.text, language)
                            onShowMessage(validation.summary)
                        }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.AutoFixHigh,
                        label = "Paste MQL5",
                        tint = GoldAmber,
                        testTag = "editor_mql5_convert_button",
                        onClick = { showMql5Dialog = true }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.History,
                        label = if (versions.isNotEmpty()) "History (${versions.size})" else "History",
                        tint = DiagnosticCyan,
                        testTag = "editor_version_history_button",
                        onClick = { showVersionHistoryDialog = true }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.FindReplace,
                        label = "Find",
                        tint = if (findReplaceVisible) DiagnosticCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                        testTag = "editor_find_replace_button",
                        onClick = { findReplaceVisible = !findReplaceVisible }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.ContentCopy,
                        label = "Copy",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        testTag = "editor_copy_button",
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("Side Candle Bot Code", codeField.text))
                            onShowMessage("Bot code copied to clipboard.")
                        }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.ContentPaste,
                        label = "Paste",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        testTag = "editor_paste_button",
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (!pasted.isNullOrEmpty()) {
                                codeField = CodeEditorHelpers.insertSnippetAtCursor(codeField, pasted)
                                onShowMessage("Pasted code at cursor.")
                            } else {
                                onShowMessage("Clipboard is empty.")
                            }
                        }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.FileUpload,
                        label = "Import",
                        tint = DiagnosticCyan,
                        testTag = "editor_import_button",
                        onClick = {
                            importFileLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                        }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.FileDownload,
                        label = "Export",
                        tint = DiagnosticCyan,
                        testTag = "editor_export_button",
                        onClick = { onExportStrategy(buildCurrentEntity()) }
                    )
                    EditorToolbarChip(
                        icon = Icons.Filled.MenuBook,
                        label = "API Docs",
                        tint = GoldAmber,
                        testTag = "editor_docs_button",
                        onClick = { showDocsDialog = true }
                    )
                }

                // Find & Replace Bar
                AnimatedVisibility(visible = findReplaceVisible) {
                    val matchCount = remember(codeField.text, findQuery) {
                        if (findQuery.isEmpty()) 0
                        else Regex(Regex.escape(findQuery)).findAll(codeField.text).count()
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = TerminalSurfaceElevated,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = findQuery,
                                    onValueChange = { findQuery = it },
                                    label = { Text("Find ($matchCount)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = replaceQuery,
                                    onValueChange = { replaceQuery = it },
                                    label = { Text("Replace") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        if (findQuery.isNotEmpty() && matchCount > 0) {
                                            codeField = TextFieldValue(codeField.text.replace(findQuery, replaceQuery))
                                            onShowMessage("Replaced $matchCount occurrence(s).")
                                        }
                                    },
                                    enabled = findQuery.isNotEmpty() && matchCount > 0,
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("editor_replace_all_button")
                                ) {
                                    Text("Replace All ($matchCount)")
                                }
                            }
                        }
                    }
                }

                // Contextual MT5 Bot API Autocomplete Bar (appears while typing `self.` or `self.indicators.`)
                AnimatedVisibility(visible = contextualItems.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = DiagnosticCyanContainer.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, DiagnosticCyan.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "MT5 Bot API Autocomplete ($matchedPrefix)",
                                style = MaterialTheme.typography.labelSmall,
                                color = DiagnosticCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(contextualItems, key = { it.label }) { item ->
                                    Surface(
                                        onClick = {
                                            codeField = CodeEditorHelpers.applyContextualCompletion(
                                                current = codeField,
                                                matchedPrefix = matchedPrefix,
                                                snippet = item.snippet
                                            )
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = TerminalSurfaceElevated,
                                        border = BorderStroke(1.dp, DiagnosticCyan.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = item.label,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 11.sp,
                                            color = DiagnosticCyan,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Quick-Insert API Snippets Bar
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(completions, key = { it.label }) { item ->
                        Surface(
                            onClick = {
                                codeField = CodeEditorHelpers.insertSnippetAtCursor(codeField, item.snippet)
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = TerminalSurfaceElevated,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = item.label,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = BullishEmerald,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Line-Numbered Syntax-Highlighted Code Canvas
                val lineCount = remember(codeField.text) {
                    codeField.text.count { it == '\n' } + 1
                }
                val editorHorizontalScroll = rememberScrollState()
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(
                        1.dp,
                        if (validation.isValid) MaterialTheme.colorScheme.outlineVariant
                        else BearishCrimson.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 280.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp)
                    ) {
                        // Line-number gutter with inline red error pills
                        Column(
                            modifier = Modifier
                                .width(44.dp)
                                .background(TerminalSurfaceElevated.copy(alpha = 0.65f))
                                .padding(end = 6.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            for (lineNum in 1..lineCount) {
                                val isErr = lineNum in errorLines
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isErr) BearishCrimsonContainer.copy(alpha = 0.7f)
                                            else Color.Transparent
                                        )
                                        .padding(end = 4.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Text(
                                        text = lineNum.toString(),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.sp,
                                        lineHeight = 19.sp,
                                        color = if (isErr) BearishCrimson else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        fontWeight = if (isErr) FontWeight.Bold else FontWeight.Normal,
                                        textAlign = TextAlign.End
                                    )
                                }
                            }
                        }

                        // Syntax-highlighted editable text
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(editorHorizontalScroll)
                                .padding(horizontal = 10.dp)
                        ) {
                            BasicTextField(
                                value = codeField,
                                onValueChange = { incoming ->
                                    codeField = CodeEditorHelpers.applyAutoIndentIfNewlineInserted(codeField, incoming)
                                },
                                visualTransformation = syntaxTransformation,
                                cursorBrush = SolidColor(BullishEmerald),
                                textStyle = TextStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(min = 520.dp)
                                    .testTag("custom_strategy_code_editor")
                            )
                        }
                    }
                }
            }
        }

        // 3. LIVE COMPILER, SANDBOX SECURITY & LINE-NUMBERED ERROR DIAGNOSTICS
        item(key = "diagnostics_panel") {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (validation.isValid) BullishEmeraldContainer.copy(alpha = 0.25f) else BearishCrimsonContainer.copy(alpha = 0.28f),
                border = BorderStroke(
                    1.dp,
                    if (validation.isValid) BullishEmerald.copy(alpha = 0.45f) else BearishCrimson.copy(alpha = 0.55f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (validation.isValid) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = if (validation.isValid) BullishEmerald else BearishCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = validation.summary,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (validation.isValid) BullishEmerald else BearishCrimson
                        )
                    }
                    validation.diagnostics.forEach { diag ->
                        val isWarn = diag.severity == DiagnosticSeverity.WARNING
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    codeField = CodeEditorHelpers.jumpToLine(codeField, diag.line)
                                    onShowMessage("Jumped cursor to line ${diag.line}.")
                                }
                                .padding(vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (isWarn) Icons.Filled.WarningAmber else Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = if (isWarn) GoldAmber else BearishCrimson,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Line ${diag.line}:${diag.column} [${diag.code}] ${diag.message}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = if (isWarn) GoldAmber else BearishCrimson
                            )
                        }
                    }
                }
            }
        }

        // 4. SAVE & BACKTEST / MONITOR ACTION BAR
        item(key = "save_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onSaveStrategy(buildCurrentEntity()) { _ -> }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BullishEmerald,
                        contentColor = OnBullishEmerald
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("save_custom_strategy_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Save,
                        contentDescription = "Save bot code",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Code", fontWeight = FontWeight.Bold)
                }

                FilledTonalButton(
                    onClick = {
                        onSaveStrategy(buildCurrentEntity()) { savedId ->
                            onOpenMonitorAndBacktest(savedId)
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = DiagnosticCyanContainer,
                        contentColor = DiagnosticCyan
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("save_and_backtest_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Assessment,
                        contentDescription = "Save and open Backtest & Live Console",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Backtest & Run", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showDocsDialog) {
        StrategyDocsDialog(onDismiss = { showDocsDialog = false })
    }

    if (showMql5Dialog) {
        Mql5ConverterDialog(
            onDismiss = { showMql5Dialog = false },
            onApplyConvertedCode = { converted ->
                language = StrategyLanguage.PYTHON_MT5_BOT
                codeField = TextFieldValue(converted)
                showMql5Dialog = false
                onShowMessage("Converted MQL5 EA applied to editor (Python MT5 Bot API).")
            }
        )
    }

    if (showVersionHistoryDialog) {
        BotVersionHistoryDialog(
            versions = versions,
            currentCode = codeField.text,
            onRestore = { ver ->
                codeField = TextFieldValue(ver.code)
                language = StrategyLanguage.fromRaw(ver.language)
                onRestoreVersion?.invoke(ver)
                showVersionHistoryDialog = false
                onShowMessage("Restored bot version v${ver.versionNumber}.")
            },
            onDismiss = { showVersionHistoryDialog = false }
        )
    }

    if (showLiveConfirmDialog) {
        LiveTradingConfirmationDialog(
            strategyName = name.ifBlank { "Custom Trading Bot" },
            onDismiss = { showLiveConfirmDialog = false },
            onConfirm = {
                liveModeConfirmed = true
                executionMode = StrategyExecutionMode.LIVE_TRADING
                showLiveConfirmDialog = false
            }
        )
    }
}

@Composable
private fun EditorToolbarChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .heightIn(min = 40.dp)
            .testTag(testTag)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
