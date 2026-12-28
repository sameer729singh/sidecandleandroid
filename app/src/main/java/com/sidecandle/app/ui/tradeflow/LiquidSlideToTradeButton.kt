package com.sidecandle.app.ui.tradeflow

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 2026 Liquid-Glass Slide-to-Trade pill button.
 *
 * - Idle state: 56.dp full-width pill (`#00A86B`), 1.dp white 22% top specular rim, periodic
 *   shimmer sweeping across the label every 2.4s.
 * - Magnetic thumb: 48.dp white circle with soft elevation and green arrow icon. Scales
 *   `1f -> 1.06f` on touch-down with `HapticFeedbackType.TextHandleMove`.
 * - Dragging physics: Expanding luminous frosted emerald gradient trail (`#00C875 -> #00995E`)
 *   with leading-edge specular highlight; text fades smoothly to `0f` by 55% drag progress.
 * - Release `< 85%`: springs cleanly back (`DampingRatioMediumBouncy`, `StiffnessMedium`).
 * - Release / drag `>= 85%`: strong haptic (`LongPress`) and calls [onConfirmed] to start
 *   the morph -> glide -> dock choreography in the parent overlay.
 */
@Composable
fun LiquidSlideToTradeButton(
    label: String,
    chipLabel: String,
    symbol: String,
    executionPhase: TradeExecutionPhase,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primaryColor: Color = TradeFlowColors.EmeraldPrimary,
    brightColor: Color = TradeFlowColors.EmeraldBright,
    deepColor: Color = TradeFlowColors.EmeraldDeep,
    onBoundsChanged: (androidx.compose.ui.geometry.Rect) -> Unit = {}
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()

    val heightDp = 56.dp
    val thumbSizeDp = 48.dp
    val thumbInsetDp = 4.dp
    val thumbInsetPx = with(density) { thumbInsetDp.toPx() }
    val thumbSizePx = with(density) { thumbSizeDp.toPx() }
    val confirmThreshold = 0.85f

    val dragProgress = remember { Animatable(0f) }
    var isPressed by remember { mutableStateOf(false) }
    var hasTriggered by remember { mutableStateOf(false) }

    // Reset thumb smoothly once the docking choreography completes and slider re-expands
    LaunchedEffect(executionPhase) {
        if (executionPhase == TradeExecutionPhase.IDLE) {
            hasTriggered = false
            isPressed = false
            dragProgress.snapTo(0f)
        }
    }

    val isMorphingInPlace = executionPhase == TradeExecutionPhase.MORPHING_TO_CHIP
    val isDetachedInFlight = executionPhase == TradeExecutionPhase.GLIDING_TO_SLOT ||
        executionPhase == TradeExecutionPhase.DOCKING_INTO_CARD

    val thumbScale by animateFloatAsState(
        targetValue = if (isPressed && executionPhase == TradeExecutionPhase.IDLE) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "magnetic_thumb_scale"
    )

    val containerAlpha by animateFloatAsState(
        targetValue = when {
            isDetachedInFlight -> 0f
            !enabled && executionPhase == TradeExecutionPhase.IDLE -> 0.72f
            else -> 1f
        },
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
        label = "slider_container_alpha"
    )

    val containerScale by animateFloatAsState(
        targetValue = if (isDetachedInFlight) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "slider_container_scale"
    )

    // Periodic 2.4s specular shimmer across the idle label
    val shimmerProgress by if (reducedMotion || executionPhase != TradeExecutionPhase.IDLE) {
        remember { mutableFloatStateOf(-1f) }
    } else {
        val shimmerTransition = rememberInfiniteTransition(label = "liquid_shimmer")
        shimmerTransition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.65f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmer_sweep"
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp)
            .onGloballyPositioned { coords ->
                val pos = coords.localToRoot(Offset.Zero)
                onBoundsChanged(
                    androidx.compose.ui.geometry.Rect(
                        offset = pos,
                        size = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                    )
                )
            }
            .graphicsLayer {
                alpha = containerAlpha
                scaleX = containerScale
                scaleY = containerScale
            }
    ) {
        AnimatedContent(
            targetState = isMorphingInPlace,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(140)) + scaleIn(
                        initialScale = 0.88f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                    )) togetherWith (fadeOut(tween(110)) + scaleOut(targetScale = 0.88f))
                }
            },
            label = "slider_to_chip_morph"
        ) { morphed ->
            if (morphed) {
                FloatingExecutionGlassChip(
                    symbol = symbol,
                    label = chipLabel,
                    reducedMotion = reducedMotion,
                    primaryColor = primaryColor,
                    brightColor = brightColor,
                    deepColor = deepColor
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(
                            elevation = 8.dp,
                            shape = RoundedCornerShape(50),
                            ambientColor = primaryColor.copy(alpha = 0.35f),
                            spotColor = primaryColor.copy(alpha = 0.35f)
                        )
                        .clip(RoundedCornerShape(50))
                        .background(primaryColor)
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.22f),
                                    Color.White.copy(alpha = 0.05f),
                                    Color.Transparent
                                )
                            ),
                            shape = RoundedCornerShape(50)
                        )
                        .semantics { contentDescription = label }
                        .pointerInput(enabled, executionPhase) {
                            if (!enabled || executionPhase != TradeExecutionPhase.IDLE) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val trackWidthPx = size.width.toFloat()
                                val maxDragPx = (trackWidthPx - thumbSizePx - thumbInsetPx * 2f).coerceAtLeast(1f)
                                val currentThumbLeft = thumbInsetPx + dragProgress.value * maxDragPx
                                // Generous magnetic touch zone around thumb
                                val inThumbZone = down.position.x <= currentThumbLeft + thumbSizePx + 36.dp.toPx()
                                if (!inThumbZone) return@awaitEachGesture

                                isPressed = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                down.consume()

                                var confirmedThisGesture = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        isPressed = false
                                        if (!confirmedThisGesture && !hasTriggered) {
                                            if (dragProgress.value >= confirmThreshold) {
                                                hasTriggered = true
                                                confirmedThisGesture = true
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onConfirmed()
                                            } else {
                                                scope.launch {
                                                    dragProgress.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMedium
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                        break
                                    }

                                    val deltaX = change.positionChange().x
                                    change.consume()
                                    val nextProgress = (dragProgress.value + deltaX / maxDragPx).coerceIn(0f, 1f)
                                    scope.launch { dragProgress.snapTo(nextProgress) }

                                    if (nextProgress >= confirmThreshold && !hasTriggered) {
                                        hasTriggered = true
                                        confirmedThisGesture = true
                                        isPressed = false
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onConfirmed()
                                        break
                                    }
                                }
                            }
                        }
                ) {
                    val trackWidthPx = constraints.maxWidth.toFloat()
                    val maxDragPx = (trackWidthPx - thumbSizePx - thumbInsetPx * 2f).coerceAtLeast(1f)
                    val progress = dragProgress.value

                    // Subtle translucent top liquid-glass sheen
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.14f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )

                    // Expanding luminous frosted emerald gradient trail behind thumb
                    if (progress > 0.005f) {
                        val trailWidthPx = thumbInsetPx + progress * maxDragPx + thumbSizePx
                        Box(
                            modifier = Modifier
                                .width(with(density) { trailWidthPx.toDp() })
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            deepColor,
                                            brightColor,
                                            brightColor.copy(alpha = 0.92f)
                                        )
                                    )
                                )
                        ) {
                            // Soft specular highlight along leading edge
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(56.dp)
                                    .fillMaxHeight()
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.White.copy(alpha = 0.30f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }
                    }

                    // Centered label with periodic 2.4s shimmer sweep; fades out by 55% progress
                    val labelAlpha = (1f - (progress / 0.55f)).coerceIn(0f, 1f)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 52.dp, end = 20.dp)
                            .graphicsLayer {
                                alpha = labelAlpha
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                if (shimmerProgress in -0.3f..1.35f) {
                                    val bandWidth = size.width * 0.28f
                                    val startX = shimmerProgress * size.width - bandWidth
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.White.copy(alpha = 0.42f),
                                                Color.Transparent
                                            ),
                                            start = Offset(startX, 0f),
                                            end = Offset(startX + bandWidth, size.height)
                                        ),
                                        blendMode = BlendMode.SrcAtop
                                    )
                                }
                            }
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.1.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // 48.dp magnetic white circular thumb
                    val thumbOffsetX = (thumbInsetPx + progress * maxDragPx).roundToInt()
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset { IntOffset(thumbOffsetX, 0) }
                            .graphicsLayer {
                                scaleX = thumbScale
                                scaleY = thumbScale
                            }
                            .size(thumbSizeDp)
                            .shadow(
                                elevation = if (isPressed) 10.dp else 6.dp,
                                shape = CircleShape,
                                ambientColor = Color.Black.copy(alpha = 0.25f),
                                spotColor = Color.Black.copy(alpha = 0.25f)
                            )
                            .clip(CircleShape)
                            .background(Color.White)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Slide to execute",
                            tint = primaryColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact frosted emerald glass chip used during both:
 * - Phase 1 (0ms–220ms): in-place morph at the slider row
 * - Phase 2 (220ms–580ms): floating overlay gliding along the cubic-bezier arc
 */
@Composable
fun FloatingExecutionGlassChip(
    symbol: String,
    label: String,
    modifier: Modifier = Modifier,
    cornerRadiusDp: androidx.compose.ui.unit.Dp = 24.dp,
    reducedMotion: Boolean = rememberReducedMotion(),
    showCheckmark: Boolean = true,
    primaryColor: Color = TradeFlowColors.EmeraldPrimary,
    brightColor: Color = TradeFlowColors.EmeraldBright,
    deepColor: Color = TradeFlowColors.EmeraldDeep
) {
    val checkProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(showCheckmark, reducedMotion) {
        if (showCheckmark && !reducedMotion) {
            checkProgress.snapTo(0f)
            checkProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
        } else {
            checkProgress.snapTo(if (showCheckmark) 1f else 0f)
        }
    }

    val shape = RoundedCornerShape(cornerRadiusDp)
    val animatedCorner by animateDpAsState(targetValue = cornerRadiusDp, label = "chip_corner")

    Surface(
        shape = RoundedCornerShape(animatedCorner),
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.50f),
                    Color.White.copy(alpha = 0.16f)
                )
            )
        ),
        shadowElevation = 14.dp,
        modifier = modifier
            .height(48.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = brightColor.copy(alpha = 0.55f),
                spotColor = brightColor.copy(alpha = 0.55f)
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        brightColor.copy(alpha = 0.96f),
                        primaryColor.copy(alpha = 0.94f),
                        deepColor.copy(alpha = 0.96f)
                    )
                )
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            // Animated white checkmark badge morphed from the arrow
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .background(Color.White.copy(alpha = 0.22f), CircleShape)
            ) {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val fullPath = Path().apply {
                        moveTo(size.width * 0.18f, size.height * 0.52f)
                        lineTo(size.width * 0.42f, size.height * 0.76f)
                        lineTo(size.width * 0.84f, size.height * 0.26f)
                    }
                    val measure = PathMeasure().apply { setPath(fullPath, false) }
                    val segment = Path()
                    measure.getSegment(0f, measure.length * checkProgress.value, segment, true)
                    drawPath(
                        path = segment,
                        color = Color.White,
                        style = Stroke(
                            width = size.width * 0.18f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            CryptoIcon(symbol = symbol, size = 24.dp)

            Text(
                text = label,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.1.sp,
                maxLines = 1
            )
        }
    }
}
