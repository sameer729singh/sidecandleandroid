package com.sidecandle.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MidnightGlowBlue
import com.example.ui.theme.MidnightGlowPurple
import com.example.ui.theme.SideCandleTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * V3.0 Borderless 24dp rounded tonal card with diffused shadow in Light Mode
 * and clean surface-shift contrast in Dark Mode (no grey card outlines).
 */
@Composable
fun FintechCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    borderColor: Color = Color.Transparent,
    containerColor: Color = SideCandleTheme.palette.cardSurface,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = SideCandleTheme.palette
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (!palette.isDark) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = shape,
                        ambientColor = palette.cardShadowColor,
                        spotColor = palette.cardShadowColor
                    )
                } else {
                    Modifier
                }
            ),
        shape = shape,
        color = containerColor,
        border = when {
            borderColor != Color.Transparent -> BorderStroke(1.dp, borderColor)
            palette.isDark -> BorderStroke(1.dp, Color(0x40424754))
            else -> null
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/**
 * Pure formatting helper that splits a currency amount into whole-dollar and fractional parts
 * for V3.0 split-weight typography (e.g., 9953.69 -> "$9,953" and ".69").
 */
fun splitCurrencyParts(amountUsd: Double, showSign: Boolean = false): Pair<String, String> {
    val sign = when {
        amountUsd < -0.004 -> "-"
        showSign && amountUsd > 0.004 -> "+"
        else -> ""
    }
    val absVal = kotlin.math.abs(amountUsd)
    val whole = absVal.toLong()
    val cents = kotlin.math.round((absVal - whole) * 100.0).toInt().coerceIn(0, 99)
    val carryWhole = if (cents == 100) whole + 1 else whole
    val finalCents = if (cents == 100) 0 else cents
    val wholeFormatted = String.format(java.util.Locale.US, "%,d", carryWhole)
    val centsFormatted = String.format(java.util.Locale.US, ".%02d", finalCents)
    return "${sign}$${wholeFormatted}" to centsFormatted
}

/**
 * V3.0 Split-Weight Currency Display: bold whole dollars + smaller, lighter muted decimals
 * with tabular numerals so live price ticks never jitter horizontally.
 */
@Composable
fun SplitCurrencyText(
    amountUsd: Double,
    modifier: Modifier = Modifier,
    showSign: Boolean = false,
    wholeSizeSp: Float = 32f,
    decimalSizeSp: Float = 18f,
    wholeColor: Color = SideCandleTheme.palette.textPrimary,
    decimalColor: Color = SideCandleTheme.palette.textMuted
) {
    val (wholePart, decimalPart) = remember(amountUsd, showSign) {
        splitCurrencyParts(amountUsd, showSign)
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = wholePart,
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = wholeSizeSp.sp,
                lineHeight = (wholeSizeSp * 1.08f).sp,
                letterSpacing = (-0.6).sp
            ).tabular(),
            fontWeight = FontWeight.Bold,
            color = wholeColor,
            maxLines = 1
        )
        Text(
            text = decimalPart,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = decimalSizeSp.sp,
                lineHeight = (decimalSizeSp * 1.25f).sp
            ).tabular(),
            fontWeight = FontWeight.Medium,
            color = decimalColor,
            modifier = Modifier.padding(bottom = 3.dp),
            maxLines = 1
        )
    }
}

/**
 * Signature Deep Midnight Navy -> Indigo focal card with subtle translucent radial glow accents.
 */
@Composable
fun MidnightNavyHeroCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = SideCandleTheme.palette
    val shape = RoundedCornerShape(cornerRadius)
    val cardModifier = modifier
        .fillMaxWidth()
        .shadow(
            elevation = if (palette.isDark) 0.dp else 14.dp,
            shape = shape,
            ambientColor = Color(0x330F172A),
            spotColor = Color(0x330F172A)
        )
        .clip(shape)
        .drawBehind {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(palette.heroNavyStart, palette.heroNavyEnd),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(MidnightGlowPurple.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.22f),
                    radius = size.maxDimension * 0.58f
                ),
                center = Offset(size.width * 0.88f, size.height * 0.22f),
                radius = size.maxDimension * 0.58f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(MidnightGlowBlue.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.14f, size.height * 0.92f),
                    radius = size.maxDimension * 0.48f
                ),
                center = Offset(size.width * 0.14f, size.height * 0.92f),
                radius = size.maxDimension * 0.48f
            )
        }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = Color.Transparent,
            modifier = cardModifier
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    } else {
        Box(modifier = cardModifier) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}

/**
 * Compact soft-tinted pill badge for statuses, P&L deltas, and categories.
 */
@Composable
fun SoftPillBadge(
    text: String,
    contentColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    leadingDot: Boolean = false,
    pulsingDot: Boolean = false
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            if (leadingDot) {
                RadarPulseDot(
                    color = contentColor,
                    dotSize = 6.dp,
                    active = pulsingDot
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Live Exness connection status pill shown in top headers:
 * EXNESS DEMO (emerald), EXNESS LIVE (royal blue), or DISCONNECTED (coral).
 */
@Composable
fun ModeStatusPill(
    exnessMode: com.sidecandle.app.exnessapi.ExnessAccountMode,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val palette = SideCandleTheme.palette
    val (bg, fg, dotColor) = when (exnessMode) {
        com.sidecandle.app.exnessapi.ExnessAccountMode.DEMO -> Triple(
            if (palette.isDark) Color(0xFF064E3B) else palette.emeraldSoft,
            if (palette.isDark) Color(0xFFA7F3D0) else palette.emerald,
            palette.emerald
        )
        com.sidecandle.app.exnessapi.ExnessAccountMode.LIVE -> Triple(
            if (palette.isDark) Color(0xFF304671) else palette.royalBlue.copy(alpha = 0.16f),
            if (palette.isDark) Color(0xFF9FB5E7) else palette.royalBlue,
            palette.emerald
        )
        com.sidecandle.app.exnessapi.ExnessAccountMode.DISCONNECTED -> Triple(
            palette.coralSoft,
            if (palette.isDark) Color(0xFFFECACA) else palette.coral,
            palette.coral
        )
    }
    val pill = @Composable {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            RadarPulseDot(color = dotColor, dotSize = 6.dp, active = exnessMode.isConnected)
            Text(
                text = exnessMode.badgeLabel,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1
            )
        }
    }
    val border = if (palette.isDark) null else BorderStroke(1.dp, fg.copy(alpha = 0.25f))
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = bg,
            border = border,
            modifier = modifier.testTag("mode_status_pill")
        ) { pill() }
    } else {
        Surface(
            shape = CircleShape,
            color = bg,
            border = border,
            modifier = modifier.testTag("mode_status_pill")
        ) { pill() }
    }
}

@Composable
fun ModeStatusPill(
    isLiveMode: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    ModeStatusPill(
        exnessMode = if (isLiveMode) com.sidecandle.app.exnessapi.ExnessAccountMode.LIVE
        else com.sidecandle.app.exnessapi.ExnessAccountMode.DISCONNECTED,
        modifier = modifier,
        onClick = onClick
    )
}

/**
 * Slim top edge indicator reflecting Exness API status (coral when disconnected).
 */
@Composable
fun PaperModeTopStrip(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible) return
    val palette = SideCandleTheme.palette
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(palette.coral)
    )
}

/**
 * V3.0 Capsule slide-to-confirm trade bar supporting direction-colored Emerald (BUY)
 * and Rose (SELL) tracks with smooth draggable white thumb & haptic confirmation.
 */
@Composable
fun SlideToPlaceTradePill(
    label: String,
    enabled: Boolean,
    isSubmitting: Boolean,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    confirmedLabel: String = "Order Sent",
    accentStart: Color? = null,
    accentEnd: Color? = null
) {
    val palette = SideCandleTheme.palette
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var dragProgress by remember { mutableFloatStateOf(0f) }
    var confirmed by remember { mutableStateOf(false) }
    val thumbOffsetAnim = remember { Animatable(0f) }

    val activeStart = accentStart ?: palette.heroNavyStart
    val activeEnd = accentEnd ?: palette.heroNavyEnd
    val trackColor by animateColorAsState(
        targetValue = when {
            confirmed -> palette.emerald
            !enabled -> palette.inputSurface
            else -> activeStart
        },
        animationSpec = tween(220),
        label = "slide_track_color"
    )
    val labelColor = if (!enabled && !confirmed) palette.textMuted else Color.White

    LaunchedEffect(isSubmitting) {
        if (!isSubmitting && confirmed) {
            confirmed = false
            dragProgress = 0f
            thumbOffsetAnim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f))
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(CircleShape)
            .background(
                if (enabled && !confirmed) {
                    Brush.horizontalGradient(listOf(activeStart, activeEnd))
                } else {
                    Brush.horizontalGradient(listOf(trackColor, trackColor))
                }
            )
            .semantics { contentDescription = label }
            .testTag("slide_to_place_trade_pill"),
        contentAlignment = Alignment.CenterStart
    ) {
        val thumbSize = 46.dp
        val padding = 6.dp
        val maxDragPx = with(density) { (maxWidth - thumbSize - padding * 2).toPx().coerceAtLeast(1f) }

        // Subtle luminous sweep behind thumb as user drags
        if (dragProgress > 0.02f && !confirmed) {
            Box(
                modifier = Modifier
                    .height(58.dp)
                    .fillMaxWidth((dragProgress * 0.94f).coerceIn(0f, 1f))
                    .background(Color.White.copy(alpha = 0.16f))
            )
        }

        // Centered CTA label fading gently as thumb slides across
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            if (isSubmitting) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Text(
                    text = if (confirmed) confirmedLabel else label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = labelColor.copy(alpha = if (confirmed) 1f else (1f - dragProgress * 0.7f).coerceIn(0.25f, 1f)),
                    modifier = Modifier.padding(horizontal = 56.dp)
                )
            }
        }

        // Draggable white circular thumb
        Surface(
            shape = CircleShape,
            color = if (confirmed) Color.White else if (enabled) Color.White else palette.hairline,
            shadowElevation = if (enabled) 5.dp else 0.dp,
            modifier = Modifier
                .padding(start = padding)
                .offset { IntOffset(thumbOffsetAnim.value.roundToInt(), 0) }
                .size(thumbSize)
                .pointerInput(enabled, isSubmitting, maxDragPx) {
                    if (!enabled || isSubmitting) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (dragProgress >= 0.78f && !confirmed) {
                                    confirmed = true
                                    thumbOffsetAnim.animateTo(maxDragPx, spring(stiffness = 380f, dampingRatio = 0.82f))
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onConfirmed()
                                } else {
                                    dragProgress = 0f
                                    thumbOffsetAnim.animateTo(0f, spring(stiffness = 320f, dampingRatio = 0.78f))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                dragProgress = 0f
                                thumbOffsetAnim.animateTo(0f, spring(stiffness = 320f, dampingRatio = 0.78f))
                            }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            if (confirmed) return@detectHorizontalDragGestures
                            val next = (thumbOffsetAnim.value + dragAmount).coerceIn(0f, maxDragPx)
                            dragProgress = next / maxDragPx
                            scope.launch { thumbOffsetAnim.snapTo(next) }
                        }
                    )
                }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (confirmed) Icons.Filled.Check else Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = if (confirmed) "Confirmed" else "Slide to confirm",
                    tint = if (confirmed) palette.emerald else if (enabled) activeStart else palette.textMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/**
 * V3.0 Calm Rose press-and-hold Kill Switch capsule with filling progress sweep
 * so emergency halts never trigger from an accidental single tap.
 */
@Composable
fun PressHoldKillSwitch(
    label: String,
    activeLabel: String = "Release to cancel · Hold…",
    enabled: Boolean = true,
    onTriggered: () -> Unit,
    modifier: Modifier = Modifier,
    holdDurationMs: Int = 1100
) {
    val palette = SideCandleTheme.palette
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var holding by remember { mutableStateOf(false) }

    val baseBg = if (enabled) palette.coral else palette.inputSurface
    val fgColor = if (enabled) Color.White else palette.textMuted

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(baseBg)
            .pointerInput(enabled, holdDurationMs) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val down = event.changes.any { it.pressed }
                        if (down && !holding) {
                            holding = true
                            val job = scope.launch {
                                progress.snapTo(0f)
                                progress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(durationMillis = holdDurationMs, easing = androidx.compose.animation.core.LinearEasing)
                                )
                                if (progress.value >= 0.99f && holding) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    holding = false
                                    progress.snapTo(0f)
                                    onTriggered()
                                }
                            }
                            while (true) {
                                val next = awaitPointerEvent()
                                if (next.changes.none { it.pressed }) {
                                    holding = false
                                    job.cancel()
                                    scope.launch { progress.animateTo(0f, tween(180)) }
                                    break
                                }
                            }
                        }
                    }
                }
            }
            .semantics { contentDescription = label }
            .testTag("press_hold_kill_switch"),
        contentAlignment = Alignment.Center
    ) {
        if (progress.value > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.CenterStart)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(Color.Transparent)
                )
                Box(
                    modifier = Modifier
                        .height(52.dp)
                        .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                        .background(Color.Black.copy(alpha = 0.22f))
                )
            }
        }
        Text(
            text = if (holding) activeLabel else label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = fgColor,
            maxLines = 1
        )
    }
}

/**
 * Slim V3.0 animated circular ring gauge (7dp stroke) used for Daily Loss Limit progress.
 */
@Composable
fun CircularLossGauge(
    progressFraction: Float,
    percentLabel: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    size: Dp = 152.dp,
    strokeWidth: Dp = 7.dp
) {
    val palette = SideCandleTheme.palette
    val clamped = progressFraction.coerceIn(0f, 1f)
    val animatedSweep by animateFloatAsState(
        targetValue = clamped * 360f,
        animationSpec = tween(durationMillis = 650, easing = MotionTokens.EaseOutCurve),
        label = "daily_loss_ring_sweep"
    )
    val activeColor = when {
        clamped >= 0.90f -> palette.coral
        clamped >= 0.70f -> palette.amber
        else -> palette.royalBlue
    }
    val trackColor = palette.inputSurface

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            if (animatedSweep > 0.5f) {
                drawArc(
                    color = activeColor,
                    startAngle = -90f,
                    sweepAngle = animatedSweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = percentLabel,
                style = MaterialTheme.typography.displaySmall.tabular(),
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }
    }
}

/**
 * Clean lightweight mini sparkline for position/basket rows.
 */
@Composable
fun MiniSparkline(
    values: List<Double>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (values.size < 2) {
            val y = size.height / 2f
            drawLine(
                color = lineColor.copy(alpha = 0.6f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            return@Canvas
        }
        val minVal = values.minOrNull() ?: 0.0
        val maxVal = values.maxOrNull() ?: 1.0
        val range = (maxVal - minVal).takeIf { it > 1e-6 } ?: 1.0
        val stepX = size.width / (values.size - 1).coerceAtLeast(1)

        val linePath = Path()
        val fillPath = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val norm = ((v - minVal) / range).toFloat().coerceIn(0f, 1f)
            val y = size.height - norm * (size.height * 0.82f) - size.height * 0.09f
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.22f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
