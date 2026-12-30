package com.sidecandle.app.ui.hedgebot

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sidecandle.app.autobotrun.formatCountdownMmSs
import com.sidecandle.app.hedgebot.HedgeActiveBasket
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotDefaults
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotRuntimeState
import com.sidecandle.app.hedgebot.HedgeBotStatus
import com.sidecandle.app.hedgebot.HedgeTriggerUnit
import androidx.compose.runtime.ReadOnlyComposable
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.ui.components.RadarPulseDot
import com.sidecandle.app.ui.components.tabular
import java.util.Locale

internal val HbObsidianBg: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.background
internal val HbCardSurface: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.cardSurface
internal val HbElevated: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.inputSurface
internal val HbHairline: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.hairline
internal val HbInkPrimary: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.textPrimary
internal val HbInkSecondary: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.textSecondary
internal val HbEmerald = Color(0xFF10B981)
internal val HbCoral = Color(0xFFEF4444)
internal val HbAmber = Color(0xFFF59E0B)
internal val HbSlateMuted: Color
    @Composable @ReadOnlyComposable get() = SideCandleTheme.palette.textMuted
internal val HbPaperBlue = Color(0xFF0284C7)

@Composable
internal fun HedgeBotHeroCard(
    hbState: HedgeBotRuntimeState,
    isLiveMode: Boolean,
    nowEpochMs: Long,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenPausePicker: () -> Unit,
    onResumeNow: () -> Unit,
    onStopBot: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cfg = hbState.config
    val status = hbState.status
    val pauseRemainingMs = ((cfg.pauseUntilUtcMs ?: 0L) - nowEpochMs).coerceAtLeast(0L)

    val (badgeLabel, badgeColor, showPulse) = when (status) {
        HedgeBotStatus.ACTIVE_MANAGING -> Triple("ACTIVE & MANAGING", HbEmerald, true)
        HedgeBotStatus.WAITING -> Triple("WAITING FOR MANUAL ENTRY", HbAmber, true)
        HedgeBotStatus.PAUSED -> Triple("PAUSED · ${formatCountdownMmSs(pauseRemainingMs)}", HbAmber, false)
        HedgeBotStatus.OFF -> Triple("OFF", HbSlateMuted, false)
    }
    val animBadgeColor by animateColorAsState(badgeColor, tween(220), label = "hb_badge_color")

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hedgebot_hero_card"),
        shape = RoundedCornerShape(18.dp),
        color = HbCardSurface,
        border = BorderStroke(1.dp, HbHairline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(HbElevated)
                            .border(1.dp, HbHairline, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CandlestickChart,
                            contentDescription = "HedgeBot icon",
                            tint = animBadgeColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = HedgeBotDefaults.BOT_NAME,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = HbInkPrimary
                        )
                        Surface(
                            shape = CircleShape,
                            color = SideCandleTheme.palette.amberSoft,
                            border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.45f)),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = "First Trade Manual",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = HbAmber,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Switch(
                    checked = cfg.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = HbEmerald,
                        uncheckedThumbColor = HbSlateMuted,
                        uncheckedTrackColor = HbElevated
                    ),
                    modifier = Modifier.testTag("hedgebot_master_switch")
                )
            }

            // Dynamic Status Badge + Live Mode tag
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = animBadgeColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, animBadgeColor.copy(alpha = 0.38f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when {
                            status == HedgeBotStatus.PAUSED -> Icon(
                                imageVector = Icons.Filled.Pause,
                                contentDescription = "Paused",
                                tint = animBadgeColor,
                                modifier = Modifier.size(12.dp)
                            )
                            showPulse -> RadarPulseDot(color = animBadgeColor, dotSize = 7.dp)
                            else -> Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(animBadgeColor)
                            )
                        }
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = animBadgeColor
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isLiveMode) HbEmerald.copy(alpha = 0.14f) else HbPaperBlue.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, if (isLiveMode) HbEmerald.copy(alpha = 0.42f) else HbPaperBlue.copy(alpha = 0.42f))
                ) {
                    Text(
                        text = if (isLiveMode) "LIVE · HEDGING" else "DEMO · HEDGING",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = if (isLiveMode) HbEmerald else HbPaperBlue,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // Metadata line
            Text(
                text = "${cfg.symbol} · ${cfg.timeframe} · ${cfg.formatTriggerLabel()} · ${String.format(Locale.US, "%.2f", cfg.effectiveLotRatio)}x · Max ${cfg.formatMaxLegsLabel()} legs · Magic #${cfg.magicNumber}",
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = HbInkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Netting mode warning banner (if blocked)
            hbState.liveModeBlockedReason?.let { blocked ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HbCoral.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, HbCoral.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Block,
                            contentDescription = "Blocked",
                            tint = HbCoral,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = blocked,
                            style = MaterialTheme.typography.bodySmall,
                            color = HbCoral
                        )
                    }
                }
            }

            // Mandatory Amber Callout: First Trade Entered Manually
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = HbAmber.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.28f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Manual first trade",
                        tint = HbAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "First Trade Entered Manually — HedgeBot never opens Leg 1 on its own. It protects your trade after entry.",
                        style = MaterialTheme.typography.bodySmall,
                        color = HbAmber.copy(alpha = 0.95f)
                    )
                }
            }

            // Quick Pause / Resume / Stop Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (status == HedgeBotStatus.PAUSED) {
                    Button(
                        onClick = onResumeNow,
                        colors = ButtonDefaults.buttonColors(containerColor = HbEmerald, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("hedgebot_resume_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume Now", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenPausePicker,
                        enabled = cfg.isEnabled,
                        border = BorderStroke(1.dp, if (cfg.isEnabled) HbAmber.copy(alpha = 0.5f) else HbHairline),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("hedgebot_pause_button")
                    ) {
                        Icon(
                            Icons.Filled.Pause,
                            contentDescription = null,
                            tint = if (cfg.isEnabled) HbAmber else HbSlateMuted,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Pause",
                            color = if (cfg.isEnabled) HbAmber else HbSlateMuted,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                OutlinedButton(
                    onClick = onStopBot,
                    enabled = cfg.isEnabled || status == HedgeBotStatus.PAUSED,
                    border = BorderStroke(1.dp, if (cfg.isEnabled) HbCoral.copy(alpha = 0.45f) else HbHairline),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("hedgebot_stop_button")
                ) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = null,
                        tint = if (cfg.isEnabled) HbCoral else HbSlateMuted,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Stop Bot",
                        color = if (cfg.isEnabled) HbCoral else HbSlateMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
internal fun HedgeBotDiagramCard(
    config: HedgeBotConfig,
    activeBasket: HedgeActiveBasket?,
    livePrice: Double?,
    modifier: Modifier = Modifier
) {
    val firstLeg = activeBasket?.manualLeg ?: activeBasket?.legs?.firstOrNull()
    val nextLot = activeBasket?.nextLotSize ?: HedgeBotEngine.computeNextHedgeLot(
        config = config,
        leg1Lot = 0.01,
        latestLegLot = 0.01,
        currentTotalLots = 0.01
    )
    val anchorPrice = activeBasket?.nextTriggerPrice
    val triggerText = config.formatTriggerLabel()
    val modeLabel = config.hedgeMode.label

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hedgebot_diagram_card"),
        shape = RoundedCornerShape(18.dp),
        color = HbCardSurface,
        border = BorderStroke(1.dp, HbHairline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live Visual Diagram",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = HbInkPrimary
                )
                Text(
                    text = "$modeLabel · ${config.anchorMode.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = HbSlateMuted
                )
            }

            // Flow Nodes: User Entry -> Trigger -> Bot Hedge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Node 1: User Entry
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = HbElevated,
                    border = BorderStroke(1.dp, HbAmber.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = "Manual user entry",
                            tint = HbAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Leg 1 · MANUAL",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = HbAmber
                        )
                        Text(
                            text = if (firstLeg != null) {
                                "${firstLeg.direction} ${String.format(Locale.US, "%.2f", firstLeg.lotSize)}"
                            } else {
                                "Your entry"
                            },
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = HbInkPrimary
                        )
                    }
                }

                // Dashed Trigger Bridge
                Column(
                    modifier = Modifier
                        .width(86.dp)
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = triggerText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = HbAmber,
                        maxLines = 1
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                    ) {
                        val y = size.height / 2f
                        drawLine(
                            color = HbAmber.copy(alpha = 0.85f),
                            start = Offset(0f, y),
                            end = Offset(size.width - 6f, y),
                            strokeWidth = 2.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        )
                        drawLine(
                            color = HbAmber,
                            start = Offset(size.width - 10f, y - 4f),
                            end = Offset(size.width, y),
                            strokeWidth = 2.5f
                        )
                        drawLine(
                            color = HbAmber,
                            start = Offset(size.width - 10f, y + 4f),
                            end = Offset(size.width, y),
                            strokeWidth = 2.5f
                        )
                    }
                    Text(
                        text = "if adverse",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = HbSlateMuted
                    )
                }

                // Node 2: Bot Hedge
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = HbElevated,
                    border = BorderStroke(1.dp, HbEmerald.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = "Auto bot hedge",
                            tint = HbEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Legs 2–${config.formatMaxLegsLabel()} · BOT",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = HbEmerald
                        )
                        Text(
                            text = "${activeBasket?.nextDirection ?: "OPP"} ${String.format(Locale.US, "%.2f", nextLot.coerceAtLeast(0.01))}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = HbInkPrimary
                        )
                    }
                }
            }

            // Live Upper Lock / Lower Trigger corridor bar
            val diagramInk = HbInkPrimary
            val diagramMuted = HbSlateMuted
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HbObsidianBg)
                    .border(1.dp, HbHairline, RoundedCornerShape(10.dp))
            ) {
                val padX = 16f
                val w = (size.width - padX * 2f).coerceAtLeast(10f)
                val upperY = size.height * 0.25f
                val lowerY = size.height * 0.75f
                val midY = size.height * 0.5f

                // Translucent hedge zone band
                drawRect(
                    color = HbAmber.copy(alpha = 0.08f),
                    topLeft = Offset(padX, upperY),
                    size = androidx.compose.ui.geometry.Size(w, lowerY - upperY)
                )
                // Upper Profit Lock dashed line
                drawLine(
                    color = HbEmerald.copy(alpha = 0.75f),
                    start = Offset(padX, upperY),
                    end = Offset(padX + w, upperY),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
                )
                // Lower Hedge Trigger dashed line
                drawLine(
                    color = HbAmber.copy(alpha = 0.85f),
                    start = Offset(padX, lowerY),
                    end = Offset(padX + w, lowerY),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f)
                )
                // Current live price dot
                drawLine(
                    color = diagramInk.copy(alpha = 0.16f),
                    start = Offset(padX, midY),
                    end = Offset(padX + w, midY),
                    strokeWidth = 1f
                )
                drawCircle(
                    color = if (activeBasket != null) HbEmerald else diagramMuted,
                    radius = 5.5f,
                    center = Offset(padX + w * 0.52f, midY)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TP Lock: +$${String.format(Locale.US, "%.2f", config.basketTpUsd)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = HbEmerald
                )
                Text(
                    text = if (anchorPrice != null) {
                        "Next Trigger: ${formatPriceCompact(config.symbol, anchorPrice)}"
                    } else if (livePrice != null) {
                        "Live: ${formatPriceCompact(config.symbol, livePrice)}"
                    } else {
                        "Max Loss: -$${String.format(Locale.US, "%.2f", config.basketMaxLossUsd)}"
                    },
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = HbAmber
                )
                Text(
                    text = "SL: -$${String.format(Locale.US, "%.2f", config.basketMaxLossUsd)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = HbCoral
                )
            }
        }
    }
}

@Composable
internal fun HedgeStepperTile(
    label: String,
    valueDisplay: String,
    testTagPrefix: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onValueClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = Color.White
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = HbElevated,
        border = BorderStroke(1.dp, HbHairline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = HbSlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HbCardSurface)
                        .border(1.dp, HbHairline, RoundedCornerShape(10.dp))
                        .clickable { onDecrement() }
                        .testTag("${testTagPrefix}_dec"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = "Decrease $label",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable { onValueClick() }
                        .testTag("${testTagPrefix}_val"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = valueDisplay,
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(HbCardSurface)
                        .border(1.dp, HbHairline, RoundedCornerShape(10.dp))
                        .clickable { onIncrement() }
                        .testTag("${testTagPrefix}_inc"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Increase $label",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun HedgeNumericEditDialog(
    title: String,
    initialValue: String,
    helperText: String,
    allowZero: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HbCardSurface,
        title = { Text(title, color = HbInkPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(helperText, style = MaterialTheme.typography.bodySmall, color = HbSlateMuted)
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = error != null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HbEmerald,
                        unfocusedBorderColor = HbHairline,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = HbElevated,
                        unfocusedContainerColor = HbElevated
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hedge_numeric_dialog_input")
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = HbCoral)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = text.trim().toDoubleOrNull()
                    val invalid = parsed == null || !parsed.isFinite() || (if (allowZero) parsed < 0.0 else parsed <= 0.0)
                    if (invalid) {
                        error = if (allowZero) "Enter 0 (unlimited) or a positive number." else "Enter a valid number greater than 0."
                    } else {
                        onConfirm(parsed)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = HbEmerald, contentColor = Color.White),
                modifier = Modifier.testTag("hedge_numeric_dialog_confirm")
            ) {
                Text("Apply Live")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = HbSlateMuted)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualLeg1Sheet(
    symbol: String,
    liveBid: Double?,
    liveAsk: Double?,
    onDismiss: () -> Unit,
    onExecute: (direction: String, lotSize: Double, sl: Double?, tp: Double?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var lotText by remember { mutableStateOf("0.01") }
    var slText by remember { mutableStateOf("") }
    var tpText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HbCardSurface,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Manual Trade Entry (Leg 1)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = HbInkPrimary
                    )
                    Text(
                        text = "$symbol · Magic #0 · Attaches immediately to HedgeBot",
                        style = MaterialTheme.typography.bodySmall,
                        color = HbAmber
                    )
                }
            }

            // Lot Size + Quick Chips
            OutlinedTextField(
                value = lotText,
                onValueChange = {
                    lotText = it
                    errorText = null
                },
                label = { Text("Lot Size (max 0.50)", color = HbSlateMuted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = HbEmerald,
                    unfocusedBorderColor = HbHairline,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = HbElevated,
                    unfocusedContainerColor = HbElevated
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hedge_manual_lot_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("0.01", "0.02", "0.05", "0.10").forEach { preset ->
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable { lotText = preset; errorText = null },
                        shape = RoundedCornerShape(10.dp),
                        color = if (lotText == preset) HbEmerald.copy(alpha = 0.2f) else HbElevated,
                        border = BorderStroke(1.dp, if (lotText == preset) HbEmerald else HbHairline)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = if (lotText == preset) HbEmerald else Color.White
                            )
                        }
                    }
                }
            }

            // Optional SL / TP
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = slText,
                    onValueChange = { slText = it },
                    label = { Text("SL (optional)", color = HbSlateMuted) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HbCoral,
                        unfocusedBorderColor = HbHairline,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = HbElevated,
                        unfocusedContainerColor = HbElevated
                    ),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = tpText,
                    onValueChange = { tpText = it },
                    label = { Text("TP (optional)", color = HbSlateMuted) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HbEmerald,
                        unfocusedBorderColor = HbHairline,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = HbElevated,
                        unfocusedContainerColor = HbElevated
                    ),
                    modifier = Modifier.weight(1f)
                )
            }

            errorText?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = HbCoral)
            }

            // Live SELL / BUY Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        val lot = lotText.toDoubleOrNull()
                        if (lot == null || lot <= 0.0) {
                            errorText = "Enter a valid lot size (e.g. 0.01)."
                        } else {
                            onExecute(
                                "SELL",
                                lot.coerceIn(0.01, HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING),
                                slText.toDoubleOrNull(),
                                tpText.toDoubleOrNull()
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = HbCoral, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .testTag("hedge_manual_sell_button")
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("SELL", fontWeight = FontWeight.Bold)
                        if (liveBid != null) {
                            Text(
                                text = formatPriceCompact(symbol, liveBid),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
                Button(
                    onClick = {
                        val lot = lotText.toDoubleOrNull()
                        if (lot == null || lot <= 0.0) {
                            errorText = "Enter a valid lot size (e.g. 0.01)."
                        } else {
                            onExecute(
                                "BUY",
                                lot.coerceIn(0.01, HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING),
                                slText.toDoubleOrNull(),
                                tpText.toDoubleOrNull()
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = HbEmerald, contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .testTag("hedge_manual_buy_button")
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("BUY", fontWeight = FontWeight.Bold)
                        if (liveAsk != null) {
                            Text(
                                text = formatPriceCompact(symbol, liveAsk),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HedgeWarningConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HbCardSurface,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = if (isDestructive) HbCoral else HbAmber
            )
        },
        title = { Text(title, color = HbInkPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium, color = HbInkSecondary) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) HbCoral else HbAmber,
                    contentColor = if (isDestructive) Color.White else HbObsidianBg
                )
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = HbSlateMuted)
            }
        }
    )
}

internal fun formatPriceCompact(symbol: String, price: Double): String {
    val s = symbol.uppercase(Locale.US)
    val dec = when {
        s.contains("JPY") -> 3
        s.contains("XAU") || s.contains("BTC") || s.contains("ETH") || s.contains("SOL") -> 2
        else -> 5
    }
    return String.format(Locale.US, "%.${dec}f", price)
}

internal fun HedgeBotConfig.triggerStep(): Double = when (triggerUnit) {
    HedgeTriggerUnit.POINTS -> 25.0
    HedgeTriggerUnit.PIPS -> 2.5
    HedgeTriggerUnit.PRICE -> if (symbol.contains("XAU", ignoreCase = true) || symbol.contains("BTC", ignoreCase = true)) 1.0 else 0.001
}
