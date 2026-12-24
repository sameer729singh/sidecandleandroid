package com.sidecandle.app.ui.customstrategy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.DiagnosticCyanContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.TerminalSurfaceElevated
import com.sidecandle.app.customstrategy.Mql5ToBotConverter
import com.sidecandle.app.db.BotVersionEntity
import com.sidecandle.app.ui.components.StatusBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SAMPLE_MQL5_EA = """
input double LotSize = 0.05;
input int FastPeriod = 20;
input int SlowPeriod = 50;
input int RsiPeriod = 14;

int OnInit() {
   Print("EMA + RSI EA initialized");
   return(INIT_SUCCEEDED);
}

void OnTick() {
   int fastHandle = iMA(_Symbol, PERIOD_CURRENT, FastPeriod, 0, MODE_EMA, PRICE_CLOSE);
   int slowHandle = iMA(_Symbol, PERIOD_CURRENT, SlowPeriod, 0, MODE_EMA, PRICE_CLOSE);
   int rsiHandle = iRSI(_Symbol, PERIOD_CURRENT, RsiPeriod, PRICE_CLOSE);
   trade.Buy(LotSize, _Symbol);
   trade.Sell(LotSize, _Symbol);
}

void OnDeinit(const int reason) {
   Print("EA stopped");
}
""".trimIndent()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Mql5ConverterDialog(
    onDismiss: () -> Unit,
    onApplyConvertedCode: (String) -> Unit
) {
    var mql5Source by rememberSaveable { mutableStateOf("") }
    val conversion = remember(mql5Source) {
        if (mql5Source.isBlank()) null else Mql5ToBotConverter.convert(mql5Source)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 720.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = "Paste MQL5 Converter",
                            tint = GoldAmber
                        )
                        Column {
                            Text(
                                text = "Paste MQL5 EA Converter",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Maps OnInit, OnTick, OnDeinit & indicators to MT5 Bot API",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_mql5_converter_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Close MQL5 converter")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Paste MQL5 Source (.mq5)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedButton(
                            onClick = { mql5Source = SAMPLE_MQL5_EA },
                            shape = CircleShape,
                            modifier = Modifier.testTag("load_sample_mql5_button")
                        ) {
                            Text("Load Sample EA", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    OutlinedTextField(
                        value = mql5Source,
                        onValueChange = { mql5Source = it },
                        placeholder = {
                            Text(
                                text = "Paste OnInit(), OnTick(), input double LotSize, iMA(), trade.Buy()...",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp
                            )
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp
                        ),
                        minLines = 5,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mql5_source_input")
                    )

                    if (conversion != null) {
                        if (conversion.mappedFeatures.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = BullishEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Mapped Features (${conversion.mappedFeatures.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BullishEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    conversion.mappedFeatures.forEach { feature ->
                                        StatusBadge(
                                            label = feature,
                                            containerColor = BullishEmeraldContainer,
                                            contentColor = BullishEmerald
                                        )
                                    }
                                }
                            }
                        }

                        if (conversion.warnings.isNotEmpty()) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = GoldAmberContainer.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.WarningAmber,
                                            contentDescription = null,
                                            tint = GoldAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Unsupported MQL5 Warnings (${conversion.warnings.size})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = GoldAmber,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    conversion.warnings.forEach { warn ->
                                        Text(
                                            text = "L${warn.line} [${warn.feature}] ${warn.message}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = GoldAmber
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = TerminalSurfaceElevated,
                            border = BorderStroke(1.dp, DiagnosticCyan.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Generated MT5 Bot Preview",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DiagnosticCyan,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = conversion.convertedCode,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            conversion?.let { onApplyConvertedCode(it.convertedCode) }
                        },
                        enabled = conversion != null,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("apply_mql5_conversion_button")
                    ) {
                        Text("Apply to Editor", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun BotVersionHistoryDialog(
    versions: List<BotVersionEntity>,
    currentCode: String,
    onRestore: (BotVersionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.US) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                            imageVector = Icons.Filled.History,
                            contentDescription = "Bot Version History",
                            tint = DiagnosticCyan
                        )
                        Column {
                            Text(
                                text = "Bot Version History",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${versions.size} saved snapshot(s) with one-tap restore",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_version_history_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Close version history")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (versions.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = TerminalSurfaceElevated,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No saved versions yet. Tap Save Code in the editor to create v1 and enable version rollback.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        versions.forEach { version ->
                            val isCurrent = version.code == currentCode
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = TerminalSurfaceElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (isCurrent) BullishEmerald.copy(alpha = 0.55f)
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            StatusBadge(
                                                label = "v${version.versionNumber}",
                                                containerColor = DiagnosticCyanContainer,
                                                contentColor = DiagnosticCyan
                                            )
                                            if (isCurrent) {
                                                StatusBadge(
                                                    label = "ACTIVE",
                                                    containerColor = BullishEmeraldContainer,
                                                    contentColor = BullishEmerald
                                                )
                                            }
                                            Text(
                                                text = formatter.format(Date(version.createdAtEpochMs)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        FilledTonalButton(
                                            onClick = { onRestore(version) },
                                            enabled = !isCurrent,
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .heightIn(min = 40.dp)
                                                .testTag("restore_version_${version.versionNumber}_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Restore,
                                                contentDescription = "Restore version ${version.versionNumber}",
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Restore", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    if (version.changeNote.isNotBlank()) {
                                        Text(
                                            text = version.changeNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = version.code.lines().take(4).joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
