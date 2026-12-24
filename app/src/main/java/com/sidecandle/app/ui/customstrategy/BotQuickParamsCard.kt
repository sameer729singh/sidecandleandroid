package com.sidecandle.app.ui.customstrategy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.DiagnosticCyanContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TerminalSurfaceElevated
import com.sidecandle.app.customstrategy.BotParamSpec
import com.sidecandle.app.customstrategy.BotParamType
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard

/**
 * Interactive Quick Bot Parameters card that stays two-way synchronized with
 * `self.set_param("key", value)` declarations inside the Python MT5 bot script.
 */
@Composable
fun BotQuickParamsCard(
    params: List<BotParamSpec>,
    onParamUpdated: (name: String, newLiteral: String, numericValue: Double?) -> Unit,
    modifier: Modifier = Modifier
) {
    if (params.isEmpty()) return

    var expanded by rememberSaveable { mutableStateOf(true) }
    val draftValues = remember { mutableStateMapOf<String, String>() }

    // Keep text fields synced when the user edits code directly in the editor
    LaunchedEffect(params) {
        params.forEach { spec ->
            if (spec.type != BotParamType.BOOLEAN) {
                val currentDraft = draftValues[spec.name]
                val draftNum = currentDraft?.toDoubleOrNull()
                val codeNum = spec.rawValue.toDoubleOrNull()
                if (currentDraft == null || draftNum != codeNum) {
                    draftValues[spec.name] = spec.rawValue
                }
            }
        }
    }

    val boolParams = remember(params) { params.filter { it.type == BotParamType.BOOLEAN } }
    val numParams = remember(params) { params.filter { it.type != BotParamType.BOOLEAN } }

    TerminalCard(
        borderColor = DiagnosticCyan.copy(alpha = 0.4f),
        modifier = modifier.testTag("bot_quick_params_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .testTag("bot_quick_params_header"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = "Quick Bot Parameters",
                    tint = DiagnosticCyan,
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Quick Bot Parameters",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        StatusBadge(
                            label = "${params.size} SYNCED",
                            containerColor = DiagnosticCyanContainer,
                            contentColor = DiagnosticCyan
                        )
                    }
                    Text(
                        text = "Synced directly with self.set_param(...) in bot code",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse quick parameters" else "Expand quick parameters"
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (boolParams.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = TerminalSurfaceElevated,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            boolParams.forEachIndexed { idx, spec ->
                                val isChecked = spec.rawValue == "True"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = spec.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "self.${spec.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            onParamUpdated(
                                                spec.name,
                                                if (checked) "True" else "False",
                                                null
                                            )
                                        },
                                        modifier = Modifier.testTag("quick_param_switch_${spec.name}")
                                    )
                                }
                                if (idx < boolParams.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        }
                    }
                }

                if (numParams.isNotEmpty()) {
                    numParams.chunked(2).forEach { rowSpecs ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowSpecs.forEach { spec ->
                                val textValue = draftValues[spec.name] ?: spec.rawValue
                                OutlinedTextField(
                                    value = textValue,
                                    onValueChange = { updated ->
                                        draftValues[spec.name] = updated
                                        val parsed = updated.trim().toDoubleOrNull()
                                        if (parsed != null) {
                                            val literal = when (spec.type) {
                                                BotParamType.INTEGER -> parsed.toLong().toString()
                                                BotParamType.DECIMAL -> {
                                                    val clean = updated.trim()
                                                    if (clean.contains('.')) clean else "${parsed}"
                                                }
                                                BotParamType.BOOLEAN -> spec.rawValue
                                            }
                                            onParamUpdated(spec.name, literal, parsed)
                                        }
                                    },
                                    label = { Text(spec.label, maxLines = 1) },
                                    supportingText = {
                                        Text(
                                            text = "self.${spec.name}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 10.sp
                                        )
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = if (spec.type == BotParamType.INTEGER) {
                                            KeyboardType.Number
                                        } else {
                                            KeyboardType.Decimal
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("quick_param_input_${spec.name}")
                                )
                            }
                            if (rowSpecs.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}
