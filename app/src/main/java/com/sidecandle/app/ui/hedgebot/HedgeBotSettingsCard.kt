package com.sidecandle.app.ui.hedgebot

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sidecandle.app.hedgebot.HedgeAnchorMode
import com.sidecandle.app.hedgebot.HedgeAutoPauseOption
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotDefaults
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotMode
import com.sidecandle.app.hedgebot.HedgeBotPreset
import com.sidecandle.app.hedgebot.HedgeBotRuntimeState
import com.sidecandle.app.hedgebot.HedgeLotBasis
import com.sidecandle.app.hedgebot.HedgeLotRatioPreset
import com.sidecandle.app.hedgebot.HedgeTriggerUnit
import com.sidecandle.app.hedgebot.ManualOrderFilter
import com.sidecandle.app.ui.components.tabular
import java.util.Locale

private val SUPPORTED_PAIRS = listOf("XAUUSD", "BTCUSDT", "ETHUSDT", "SOLUSDT", "EURUSD", "GBPUSD")
private val SUPPORTED_TIMEFRAMES = listOf("1m", "5m", "15m", "30m", "1H", "4H")

@Composable
internal fun HedgeBotSettingsCard(
    hbState: HedgeBotRuntimeState,
    onProposeConfig: (HedgeBotConfig, String) -> Unit,
    onOpenNumericDialog: (title: String, initialValue: String, helper: String, onApply: (Double) -> Unit) -> Unit,
    onResetDefaults: () -> Unit,
    onSavePreset: (String) -> Unit,
    onLoadPreset: (HedgeBotPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val cfg = hbState.config
    val hasOpenBasket = hbState.activeBasket != null
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameText by remember { mutableStateOf("") }

    val worstCase = remember(cfg, hbState.activeBasket) {
        val leg1Lot = hbState.activeBasket?.manualLeg?.lotSize ?: 0.01
        HedgeBotEngine.computeWorstCasePreview(
            config = cfg,
            leg1Lot = leg1Lot,
            referencePrice = hbState.activeBasket?.manualLeg?.entryPrice ?: if (cfg.symbol.contains("XAU")) 2650.0 else 95000.0
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hedgebot_settings_card"),
        shape = RoundedCornerShape(18.dp),
        color = HbCardSurface,
        border = BorderStroke(1.dp, HbHairline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header + Live Saved indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Live-Editable Settings",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = HbInkPrimary
                    )
                    Text(
                        text = if (hasOpenBasket) "Edits apply live to active basket" else "Every control updates immediately",
                        style = MaterialTheme.typography.labelSmall,
                        color = HbSlateMuted
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (hbState.isApplyingSetting) HbAmber.copy(alpha = 0.14f) else HbEmerald.copy(alpha = 0.14f),
                    border = BorderStroke(
                        1.dp,
                        if (hbState.isApplyingSetting) HbAmber.copy(alpha = 0.38f) else HbEmerald.copy(alpha = 0.38f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = if (hbState.isApplyingSetting) HbAmber else HbEmerald,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (hbState.isApplyingSetting) "Applying..." else "Saved • Live",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = if (hbState.isApplyingSetting) HbAmber else HbEmerald
                        )
                    }
                }
            }

            // 2×2 Primary Quick Steppers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HedgeStepperTile(
                    label = "Hedge Trigger",
                    valueDisplay = cfg.formatTriggerLabel(),
                    testTagPrefix = "hb_trigger",
                    accentColor = HbAmber,
                    onDecrement = {
                        val step = cfg.triggerStep()
                        val next = (cfg.hedgeTriggerDistance - step).coerceAtLeast(step / 2.0)
                        val updated = cfg.copy(hedgeTriggerDistance = next)
                        onProposeConfig(updated, "Trigger → ${updated.formatTriggerLabel()}")
                    },
                    onIncrement = {
                        val step = cfg.triggerStep()
                        val next = cfg.hedgeTriggerDistance + step
                        val updated = cfg.copy(hedgeTriggerDistance = next)
                        onProposeConfig(updated, "Trigger → ${updated.formatTriggerLabel()}")
                    },
                    onValueClick = {
                        onOpenNumericDialog(
                            "Hedge Trigger Distance",
                            cfg.hedgeTriggerDistance.toString(),
                            "Unit: ${cfg.triggerUnit.label}. Must be greater than 0."
                        ) { v ->
                            val updated = cfg.copy(hedgeTriggerDistance = v)
                            onProposeConfig(updated, "Trigger → ${updated.formatTriggerLabel()}")
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                HedgeStepperTile(
                    label = "Max Hedge Legs",
                    valueDisplay = if (cfg.isUnlimitedLegs) "∞ (Unlim.)" else cfg.formatMaxLegsLabel(),
                    testTagPrefix = "hb_max_legs",
                    onDecrement = {
                        val next = when {
                            cfg.isUnlimitedLegs -> HedgeBotDefaults.DEFAULT_MAX_HEDGE_LEGS
                            cfg.maxHedgeLegs <= 2 -> HedgeBotDefaults.UNLIMITED_LEGS_VALUE
                            else -> cfg.maxHedgeLegs - 1
                        }
                        val label = if (next == 0) "∞ (Unlimited)" else next.toString()
                        onProposeConfig(cfg.copy(maxHedgeLegs = next), "Max Hedge Legs → $label")
                    },
                    onIncrement = {
                        val next = if (cfg.isUnlimitedLegs) 2 else cfg.maxHedgeLegs + 1
                        onProposeConfig(cfg.copy(maxHedgeLegs = next), "Max Hedge Legs → $next")
                    },
                    onValueClick = {
                        onOpenNumericDialog(
                            "Max Hedge Legs (0 = Unlimited)",
                            cfg.maxHedgeLegs.toString(),
                            "Total legs including Leg 1. Enter 0 for unlimited (subject to broker limits & margin) or 2+."
                        ) { v ->
                            val raw = v.toInt()
                            val next = if (raw <= 0) 0 else raw.coerceAtLeast(2)
                            val label = if (next == 0) "∞ (Unlimited)" else next.toString()
                            onProposeConfig(cfg.copy(maxHedgeLegs = next), "Max Hedge Legs → $label")
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HedgeStepperTile(
                    label = "Total Profit Target",
                    valueDisplay = "+$${String.format(Locale.US, "%.2f", cfg.basketTpUsd)}",
                    testTagPrefix = "hb_tp",
                    accentColor = HbEmerald,
                    onDecrement = {
                        val next = (cfg.basketTpUsd - 1.0).coerceAtLeast(0.50)
                        onProposeConfig(cfg.copy(basketTpUsd = next), "Total Profit Target → $${String.format(Locale.US, "%.2f", next)}")
                    },
                    onIncrement = {
                        val next = cfg.basketTpUsd + 1.0
                        onProposeConfig(cfg.copy(basketTpUsd = next), "Total Profit Target → $${String.format(Locale.US, "%.2f", next)}")
                    },
                    onValueClick = {
                        onOpenNumericDialog(
                            "Total Hedging Profit Target (USD)",
                            String.format(Locale.US, "%.2f", cfg.basketTpUsd),
                            "Closes ALL open hedging legs (BUY & SELL) when combined net profit (floating + swap + commission + realized) reaches this USD target."
                        ) { v ->
                            onProposeConfig(cfg.copy(basketTpUsd = v), "Total Profit Target → $${String.format(Locale.US, "%.2f", v)}")
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                HedgeStepperTile(
                    label = "Basket Max Loss",
                    valueDisplay = "-$${String.format(Locale.US, "%.2f", cfg.basketMaxLossUsd)}",
                    testTagPrefix = "hb_max_loss",
                    accentColor = HbCoral,
                    onDecrement = {
                        val next = (cfg.basketMaxLossUsd - 5.0).coerceAtLeast(5.0)
                        onProposeConfig(cfg.copy(basketMaxLossUsd = next), "Max Loss → $${String.format(Locale.US, "%.2f", next)}")
                    },
                    onIncrement = {
                        val next = cfg.basketMaxLossUsd + 5.0
                        onProposeConfig(cfg.copy(basketMaxLossUsd = next), "Max Loss → $${String.format(Locale.US, "%.2f", next)}")
                    },
                    onValueClick = {
                        onOpenNumericDialog(
                            "Basket Max Loss Stop (USD)",
                            cfg.basketMaxLossUsd.toString(),
                            "Hard loss ceiling that closes the entire basket."
                        ) { v ->
                            onProposeConfig(cfg.copy(basketMaxLossUsd = v), "Max Loss → $${String.format(Locale.US, "%.2f", v)}")
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // Total Hedging Profit Target (USD) Quick Presets ($1, $2, $5, $10, Custom)
            val isClosingLocked = hbState.closeState.isClosingOrVerifying
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isClosingLocked) "Total Hedging Profit Target (USD) · Locked" else "Total Hedging Profit Target (USD)",
                        style = MaterialTheme.typography.labelMedium,
                        color = HbSlateMuted
                    )
                    Text(
                        text = "$${String.format(Locale.US, "%.2f", cfg.basketTpUsd)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = HbEmerald
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HbObsidianBg, RoundedCornerShape(12.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HedgeBotDefaults.QUICK_PROFIT_TARGETS_USD.forEach { presetUsd ->
                        val selected = kotlin.math.abs(cfg.basketTpUsd - presetUsd) < 0.001
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .clickable(enabled = !isClosingLocked) {
                                    onProposeConfig(
                                        cfg.copy(basketTpUsd = presetUsd),
                                        "Total Profit Target → $${String.format(Locale.US, "%.2f", presetUsd)}"
                                    )
                                }
                                .testTag("hb_tp_preset_${presetUsd.toInt()}"),
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) HbElevated else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, HbEmerald.copy(alpha = 0.55f)) else null
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(
                                    text = "$${presetUsd.toInt()}",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) HbEmerald else HbSlateMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    val isCustomTarget = HedgeBotDefaults.QUICK_PROFIT_TARGETS_USD.none { kotlin.math.abs(cfg.basketTpUsd - it) < 0.001 }
                    Surface(
                        modifier = Modifier
                            .weight(1.25f)
                            .heightIn(min = 44.dp)
                            .clickable(enabled = !isClosingLocked) {
                                onOpenNumericDialog(
                                    "Custom Profit Target (USD)",
                                    String.format(Locale.US, "%.2f", cfg.basketTpUsd),
                                    "Enter any USD target amount (e.g. 1.50, 3.00, 15.00)."
                                ) { v ->
                                    onProposeConfig(
                                        cfg.copy(basketTpUsd = v),
                                        "Total Profit Target → $${String.format(Locale.US, "%.2f", v)}"
                                    )
                                }
                            }
                            .testTag("hb_tp_preset_custom"),
                        shape = RoundedCornerShape(9.dp),
                        color = if (isCustomTarget) HbElevated else Color.Transparent,
                        border = if (isCustomTarget) BorderStroke(1.dp, HbEmerald.copy(alpha = 0.55f)) else null
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = "Custom",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = if (isCustomTarget) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCustomTarget) HbEmerald else HbSlateMuted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Lot Ratio Segmented Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Lot Ratio", style = MaterialTheme.typography.labelMedium, color = HbSlateMuted)
                    Text(
                        text = "${String.format(Locale.US, "%.2f", cfg.effectiveLotRatio)}x (max ${HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING}x)",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = HbEmerald
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HbObsidianBg, RoundedCornerShape(12.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HedgeLotRatioPreset.entries.forEach { preset ->
                        val selected = cfg.lotRatioPreset == preset
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable {
                                    if (preset == HedgeLotRatioPreset.CUSTOM) {
                                        onOpenNumericDialog(
                                            "Custom Lot Ratio",
                                            String.format(Locale.US, "%.2f", cfg.customLotRatio),
                                            "Safety ceiling: 1.0x to ${HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING}x"
                                        ) { v ->
                                            val updated = cfg.copy(
                                                lotRatioPreset = HedgeLotRatioPreset.CUSTOM,
                                                customLotRatio = v.coerceIn(1.0, HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING)
                                            )
                                            onProposeConfig(updated, "Lot Ratio → ${String.format(Locale.US, "%.2f", updated.effectiveLotRatio)}x")
                                        }
                                    } else {
                                        val updated = cfg.copy(lotRatioPreset = preset)
                                        onProposeConfig(updated, "Lot Ratio → ${preset.label}")
                                    }
                                }
                                .testTag("hb_ratio_${preset.name.lowercase(Locale.US)}"),
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) HbElevated else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, HbEmerald.copy(alpha = 0.5f)) else null
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(
                                    text = if (preset == HedgeLotRatioPreset.FLAT_1X) "1.0x" else preset.label,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) HbEmerald else HbSlateMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = HbHairline)

            // Primary Toggles
            HedgeToggleRow(
                title = "Auto-Detect Manual Order",
                subtitle = "Attach new manual trades (Magic #0) on ${cfg.symbol} as Leg 1",
                checked = cfg.autoDetectManualOrder,
                testTag = "hb_toggle_auto_detect",
                onCheckedChange = { on ->
                    onProposeConfig(cfg.copy(autoDetectManualOrder = on), "Auto-Detect Manual → ${if (on) "ON" else "OFF"}")
                }
            )
            HedgeToggleRow(
                title = "MT5 Close By Offsetting",
                subtitle = "Net opposing legs first at mid-price to save one spread",
                checked = cfg.closeByOffsetting,
                testTag = "hb_toggle_close_by",
                onCheckedChange = { on ->
                    onProposeConfig(cfg.copy(closeByOffsetting = on), "Close By Offsetting → ${if (on) "ON" else "OFF"}")
                }
            )

            // Expandable Accordion: All Advanced Settings
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { advancedExpanded = !advancedExpanded }
                    .testTag("hb_advanced_accordion_toggle"),
                shape = RoundedCornerShape(12.dp),
                color = HbElevated,
                border = BorderStroke(1.dp, HbHairline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "All Advanced Settings",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = HbInkPrimary
                    )
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (advancedExpanded) "Collapse" else "Expand",
                        tint = HbSlateMuted
                    )
                }
            }

            AnimatedVisibility(
                visible = advancedExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Pair Picker (locked while basket open)
                    HedgeChipRow(
                        label = if (hasOpenBasket) "Trading Pair (Locked — basket open)" else "Trading Pair",
                        locked = hasOpenBasket,
                        options = SUPPORTED_PAIRS,
                        selected = cfg.symbol,
                        onSelect = { sym ->
                            onProposeConfig(cfg.copy(symbol = sym), "Pair → $sym")
                        }
                    )

                    // Timeframe Picker
                    HedgeChipRow(
                        label = "Timeframe",
                        options = SUPPORTED_TIMEFRAMES,
                        selected = cfg.timeframe,
                        onSelect = { tf ->
                            onProposeConfig(cfg.copy(timeframe = tf), "Timeframe → $tf")
                        }
                    )

                    // Hedge Mode
                    HedgeChipRow(
                        label = "Hedge Mode",
                        options = HedgeBotMode.entries.map { it.label },
                        selected = cfg.hedgeMode.label,
                        onSelect = { lbl ->
                            val m = HedgeBotMode.entries.firstOrNull { it.label == lbl } ?: return@HedgeChipRow
                            onProposeConfig(cfg.copy(hedgeMode = m), "Mode → ${m.label}")
                        }
                    )

                    // Trigger Unit
                    HedgeChipRow(
                        label = "Trigger Unit",
                        options = HedgeTriggerUnit.entries.map { it.label },
                        selected = cfg.triggerUnit.label,
                        onSelect = { lbl ->
                            val u = HedgeTriggerUnit.entries.firstOrNull { it.label == lbl } ?: return@HedgeChipRow
                            onProposeConfig(cfg.copy(triggerUnit = u), "Trigger Unit → ${u.label}")
                        }
                    )

                    // Anchor Mode
                    HedgeChipRow(
                        label = "Hedge Anchor Mode",
                        options = HedgeAnchorMode.entries.map { it.label },
                        selected = cfg.anchorMode.label,
                        onSelect = { lbl ->
                            val a = HedgeAnchorMode.entries.firstOrNull { it.label == lbl } ?: return@HedgeChipRow
                            onProposeConfig(cfg.copy(anchorMode = a), "Anchor → ${a.label}")
                        }
                    )

                    // Lot Basis
                    HedgeChipRow(
                        label = "Lot Sizing Basis",
                        options = HedgeLotBasis.entries.map { it.label },
                        selected = cfg.lotBasis.label,
                        onSelect = { lbl ->
                            val b = HedgeLotBasis.entries.firstOrNull { it.label == lbl } ?: return@HedgeChipRow
                            onProposeConfig(cfg.copy(lotBasis = b), "Lot Basis → ${b.label}")
                        }
                    )

                    // Manual Order Filter
                    HedgeChipRow(
                        label = "Manual Order Filter",
                        options = ManualOrderFilter.entries.map { it.label },
                        selected = cfg.manualOrderFilter.label,
                        onSelect = { lbl ->
                            val f = ManualOrderFilter.entries.firstOrNull { it.label == lbl } ?: return@HedgeChipRow
                            onProposeConfig(cfg.copy(manualOrderFilter = f), "Manual Filter → ${f.label}")
                        }
                    )

                    // Auto-Pause After Basket Close
                    HedgeChipRow(
                        label = "Auto-Pause After Basket Close",
                        options = HedgeAutoPauseOption.entries.map { it.label },
                        selected = cfg.autoPauseAfterClose.label,
                        onSelect = { lbl ->
                            val ap = HedgeAutoPauseOption.entries.firstOrNull { it.label == lbl } ?: return@HedgeChipRow
                            onProposeConfig(cfg.copy(autoPauseAfterClose = ap), "Auto-Pause → ${ap.label}")
                        }
                    )

                    // Max Total Basket Lots + Max Open Positions + Max Spread + Magic Number rows
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HedgeCompactEditField(
                            label = "Max Lots (≤${HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING.toInt()})",
                            value = String.format(Locale.US, "%.2f", cfg.maxTotalBasketLots),
                            onClick = {
                                onOpenNumericDialog(
                                    "Max Total Basket Lots",
                                    String.format(Locale.US, "%.2f", cfg.maxTotalBasketLots),
                                    "Broker ceiling: ${HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING} lots."
                                ) { v ->
                                    val capped = v.coerceIn(HedgeBotDefaults.MIN_LOT, HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING)
                                    onProposeConfig(cfg.copy(maxTotalBasketLots = capped), "Max Basket Lots → ${String.format(Locale.US, "%.2f", capped)}")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        HedgeCompactEditField(
                            label = "Max Open Pos",
                            value = if (cfg.maxOpenPositions <= 0) "∞" else cfg.maxOpenPositions.toString(),
                            onClick = {
                                onOpenNumericDialog(
                                    "Max Open Positions (0 = Unlimited)",
                                    cfg.maxOpenPositions.toString(),
                                    "Blocks new hedge legs when total open positions reach this limit."
                                ) { v ->
                                    val next = v.toInt().coerceAtLeast(0)
                                    onProposeConfig(
                                        cfg.copy(maxOpenPositions = next),
                                        "Max Open Positions → ${if (next == 0) "Unlimited" else next}"
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HedgeCompactEditField(
                            label = "Max Spread (pts)",
                            value = cfg.maxAllowedSpreadPts.toInt().toString(),
                            onClick = {
                                onOpenNumericDialog(
                                    "Max Allowed Spread (Points)",
                                    cfg.maxAllowedSpreadPts.toInt().toString(),
                                    "Blocks opening new hedge legs when live spread exceeds this limit."
                                ) { v ->
                                    onProposeConfig(cfg.copy(maxAllowedSpreadPts = v.coerceAtLeast(1.0)), "Max Spread → ${v.toInt()} pts")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        HedgeCompactEditField(
                            label = if (hasOpenBasket) "Magic # (Locked)" else "Magic #",
                            value = cfg.magicNumber.toString(),
                            locked = hasOpenBasket,
                            onClick = {
                                if (!hasOpenBasket) {
                                    onOpenNumericDialog(
                                        "Bot Magic Number",
                                        cfg.magicNumber.toString(),
                                        "Unique ID for HedgeBot legs so they never clash with other bots (default 202602)."
                                    ) { v ->
                                        val m = v.toInt().coerceAtLeast(1)
                                        onProposeConfig(cfg.copy(magicNumber = m), "Magic # → $m")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    hbState.duplicateMagicWarning?.let { warn ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = HbAmber, modifier = Modifier.size(16.dp))
                            Text(warn, style = MaterialTheme.typography.labelSmall, color = HbAmber)
                        }
                    }

                    HedgeToggleRow(
                        title = "Include Swaps & Commissions",
                        subtitle = "Factor broker fees into live Basket TP / Max Loss exits",
                        checked = cfg.includeSwapsAndCommissions,
                        testTag = "hb_toggle_swaps",
                        onCheckedChange = { on ->
                            onProposeConfig(cfg.copy(includeSwapsAndCommissions = on), "Include Fees → ${if (on) "ON" else "OFF"}")
                        }
                    )

                    // Live Margin & Risk Preview Box
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HbObsidianBg,
                        border = BorderStroke(1.dp, if (worstCase.exceedsLotCap) HbAmber.copy(alpha = 0.5f) else HbHairline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Worst-Case Exposure & Margin Preview",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (worstCase.exceedsLotCap) HbAmber else HbEmerald
                            )
                            Text(
                                text = "Leg plan: ${worstCase.legLots.joinToString(" → ") { String.format(Locale.US, "%.2f", it) }}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbInkSecondary
                            )
                            Text(
                                text = "Total lots: ${String.format(Locale.US, "%.2f", worstCase.totalWorstCaseLots)} · Net unhedged: ${String.format(Locale.US, "%.2f", worstCase.maxNetExposureLots)} · Est. margin: $${String.format(Locale.US, "%.2f", worstCase.estimatedUnhedgedMarginUsd)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = HbSlateMuted
                            )
                            if (worstCase.exceedsLotCap) {
                                Text(
                                    text = "Note: Exceeds Max Basket Lots (${String.format(Locale.US, "%.2f", cfg.maxTotalBasketLots)}) — final leg will cap/block automatically.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HbAmber
                                )
                            }
                        }
                    }

                    // Presets & Reset Buttons
                    if (hbState.presets.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Saved Presets", style = MaterialTheme.typography.labelSmall, color = HbSlateMuted)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                hbState.presets.forEach { preset ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = HbElevated,
                                        border = BorderStroke(1.dp, HbHairline),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clickable { onLoadPreset(preset) }
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = preset.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onResetDefaults,
                            border = BorderStroke(1.dp, HbHairline),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("hb_reset_defaults_button")
                        ) {
                            Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = HbSlateMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Safe Defaults", color = HbInkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { showSavePresetDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = HbElevated, contentColor = HbEmerald),
                            border = BorderStroke(1.dp, HbEmerald.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("hb_save_preset_button")
                        ) {
                            Icon(Icons.Filled.BookmarkAdd, contentDescription = null, tint = HbEmerald, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Save Preset", color = HbEmerald, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = HbCardSurface,
            title = { Text("Save HedgeBot Preset", color = HbInkPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = presetNameText,
                    onValueChange = { presetNameText = it },
                    label = { Text("Preset name", color = HbSlateMuted) },
                    placeholder = { Text("e.g. Gold Safe 1.2x", color = HbSlateMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HbEmerald,
                        unfocusedBorderColor = HbHairline,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = HbElevated,
                        unfocusedContainerColor = HbElevated
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSavePreset(presetNameText)
                        presetNameText = ""
                        showSavePresetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = HbEmerald, contentColor = Color.White)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("Cancel", color = HbSlateMuted)
                }
            }
        )
    }
}

@Composable
private fun HedgeToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = HbInkPrimary, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = HbSlateMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = HbEmerald,
                uncheckedThumbColor = HbSlateMuted,
                uncheckedTrackColor = HbElevated
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun HedgeChipRow(
    label: String,
    options: List<String>,
    selected: String,
    locked: Boolean = false,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = HbSlateMuted)
            if (locked) {
                Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = HbAmber, modifier = Modifier.size(12.dp))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            options.forEach { option ->
                val isSelected = option.equals(selected, ignoreCase = true)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) HbEmerald.copy(alpha = 0.18f) else HbElevated,
                    border = BorderStroke(1.dp, if (isSelected) HbEmerald.copy(alpha = 0.6f) else HbHairline),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(enabled = !locked) { onSelect(option) }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) HbEmerald else if (locked) HbSlateMuted.copy(alpha = 0.55f) else Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HedgeCompactEditField(
    label: String,
    value: String,
    locked: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clickable(enabled = !locked) { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = HbElevated,
        border = BorderStroke(1.dp, if (locked) HbAmber.copy(alpha = 0.25f) else HbHairline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = HbSlateMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.tabular(),
                fontWeight = FontWeight.Bold,
                color = if (locked) HbSlateMuted else Color.White,
                maxLines = 1
            )
        }
    }
}
