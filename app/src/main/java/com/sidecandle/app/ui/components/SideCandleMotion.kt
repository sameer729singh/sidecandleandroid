package com.sidecandle.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared 120fps fintech motion tokens for Side Candle.
 * Maps physics spec: stiffness = 320, damping = 28, mass = 0.9 -> zeta ≈ 0.825f.
 */
object MotionTokens {
    const val INTERACTIVE_STIFFNESS = 320f
    const val INTERACTIVE_DAMPING_RATIO = 0.825f

    const val DURATION_FAST = 150
    const val DURATION_STANDARD = 220
    const val DURATION_REVEAL = 260
    const val DURATION_COUNT_UP = 420
    const val DURATION_FLASH = 220
    const val DURATION_PULSE = 2000

    val EaseOutCurve = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    fun <T> interactiveSpring() = spring<T>(
        dampingRatio = INTERACTIVE_DAMPING_RATIO,
        stiffness = INTERACTIVE_STIFFNESS
    )

    fun <T> bounceSpring() = spring<T>(
        dampingRatio = 0.58f,
        stiffness = 400f
    )

    fun interactiveDpSpring() = spring<Dp>(
        dampingRatio = INTERACTIVE_DAMPING_RATIO,
        stiffness = INTERACTIVE_STIFFNESS
    )

    fun interactiveFloatSpring() = spring<Float>(
        dampingRatio = INTERACTIVE_DAMPING_RATIO,
        stiffness = INTERACTIVE_STIFFNESS
    )

    fun slideIntOffsetTween(durationMillis: Int = DURATION_STANDARD) = tween<IntOffset>(
        durationMillis = durationMillis,
        easing = EaseOutCurve
    )

    fun floatEaseOutTween(durationMillis: Int = DURATION_STANDARD) = tween<Float>(
        durationMillis = durationMillis,
        easing = EaseOutCurve
    )
}

/**
 * Returns a copy of this [TextStyle] with tabular lining figures so animated prices
 * and balances never jitter horizontally.
 */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Zero-subcomposition, GPU-accelerated press scale driven by an [InteractionSource].
 * Replaces legacy `Modifier.composed` to eliminate per-control subcomposition overhead at 120Hz.
 */
@Composable
fun Modifier.tactilePressScale(
    interactionSource: InteractionSource,
    targetScale: Float = 0.95f,
    enableHaptic: Boolean = false
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    if (enableHaptic) {
        val haptic = LocalHapticFeedback.current
        LaunchedEffect(isPressed) {
            if (isPressed) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }
    val scale = animateFloatAsState(
        targetValue = if (isPressed) targetScale else 1f,
        animationSpec = if (isPressed) {
            tween(durationMillis = 65, easing = MotionTokens.EaseOutCurve)
        } else {
            MotionTokens.interactiveFloatSpring()
        },
        label = "tactile_press_scale"
    )
    // Read scale strictly inside graphicsLayer so press animations skip composition & layout phases.
    return graphicsLayer {
        val s = scale.value
        scaleX = s
        scaleY = s
    }
}

/**
 * GPU-friendly diagonal shimmer sweep using draw-phase reads only (zero `Modifier.composed`
 * and zero per-frame composition invalidation).
 */
@Composable
fun Modifier.shimmerSweep(
    enabled: Boolean = true,
    oneShot: Boolean = true,
    initialDelayMs: Long = 350L,
    durationMs: Int = 900,
    highlightColor: Color = Color.White.copy(alpha = 0.22f)
): Modifier {
    if (!enabled) return this

    val progressAnim = if (oneShot) {
        val anim = remember { Animatable(-0.6f) }
        LaunchedEffect(Unit) {
            delay(initialDelayMs)
            anim.animateTo(
                targetValue = 1.6f,
                animationSpec = tween(durationMillis = durationMs, easing = MotionTokens.EaseOutCurve)
            )
        }
        anim.asState()
    } else {
        val transition = rememberInfiniteTransition(label = "shimmer_sweep_inf")
        transition.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmer_sweep_x"
        )
    }

    return drawWithCache {
        val bandWidth = (size.width * 0.42f).coerceAtLeast(1f)
        val brush = Brush.linearGradient(
            colors = listOf(Color.Transparent, highlightColor, Color.Transparent),
            start = Offset(0f, 0f),
            end = Offset(bandWidth, size.height)
        )
        onDrawWithContent {
            drawContent()
            val current = progressAnim.value
            if (current > -0.55f && current < 1.55f) {
                val startX = current * size.width - bandWidth * 0.5f
                drawContext.canvas.save()
                drawContext.canvas.translate(startX, 0f)
                drawRect(
                    brush = brush,
                    size = Size(bandWidth, size.height)
                )
                drawContext.canvas.restore()
            }
        }
    }
}

/**
 * 120fps-tuned numeric readout replacing heavy per-digit AnimatedContent subcompositions.
 * Renders a single `Text` node with tabular lining figures (`tnum`) and a GPU-only subtle
 * vertical nudge + opacity settle whenever the text updates (zero layout thrash).
 */
@Composable
fun OdometerText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val tabularStyle = remember(style) { style.tabular() }
    var lastText by remember { mutableStateOf(text) }
    val nudgeY = remember { Animatable(0f) }
    val pulseAlpha = remember { Animatable(1f) }

    LaunchedEffect(text) {
        if (text != lastText) {
            val prev = extractNumericValue(lastText)
            val curr = extractNumericValue(text)
            val dir = if (prev != null && curr != null && curr < prev) -1f else 1f
            lastText = text
            nudgeY.snapTo(dir * 3.5f)
            pulseAlpha.snapTo(0.76f)
            launch {
                nudgeY.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve)
                )
            }
            launch {
                pulseAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve)
                )
            }
        }
    }

    Text(
        text = text,
        style = tabularStyle,
        color = color,
        maxLines = maxLines,
        softWrap = false,
        overflow = overflow,
        modifier = modifier.graphicsLayer {
            translationY = nudgeY.value * density
            alpha = pulseAlpha.value
        }
    )
}

private fun extractNumericValue(raw: String): Double? {
    val sb = StringBuilder(raw.length)
    var seenDot = false
    for (c in raw) {
        when {
            c.isDigit() -> sb.append(c)
            c == '.' && !seenDot -> {
                seenDot = true
                sb.append(c)
            }
            c == '-' && sb.isEmpty() -> sb.append(c)
        }
    }
    return sb.toString().toDoubleOrNull()
}

/**
 * Animates an integer count smoothly using ease-out.
 */
@Composable
fun rememberCountUpInt(target: Int, durationMillis: Int = MotionTokens.DURATION_COUNT_UP): Int {
    val animatable = remember { Animatable(0f) }
    LaunchedEffect(target) {
        animatable.animateTo(
            targetValue = target.toFloat(),
            animationSpec = tween(durationMillis = durationMillis, easing = MotionTokens.EaseOutCurve)
        )
    }
    return animatable.value.toInt()
}

/**
 * Animates a double value smoothly using ease-out.
 */
@Composable
fun rememberCountUpDouble(
    target: Double,
    durationMillis: Int = MotionTokens.DURATION_COUNT_UP,
    startFromZero: Boolean = true
): Double {
    val animatable = remember { Animatable(if (startFromZero) 0f else target.toFloat()) }
    LaunchedEffect(target) {
        animatable.animateTo(
            targetValue = target.toFloat(),
            animationSpec = tween(durationMillis = durationMillis, easing = MotionTokens.EaseOutCurve)
        )
    }
    return animatable.value.toDouble()
}

/**
 * Holds a draw-phase decaying flash alpha [0f..1f] and uptick direction so quote cards
 * flash cleanly on the GPU without forcing recomposition on every frame.
 */
@Stable
class PriceFlashHandle(
    val alpha: State<Float>,
    val isUptick: State<Boolean>
) {
    val intensity: Float get() = alpha.value
}

@Composable
fun rememberPriceFlash(price: Double?): PriceFlashHandle {
    var previousPrice by remember { mutableDoubleStateOf(price ?: Double.NaN) }
    val flashAlpha = remember { Animatable(0f) }
    val isUptick = remember { mutableStateOf(true) }

    LaunchedEffect(price) {
        if (price != null && !price.isNaN()) {
            if (!previousPrice.isNaN() && price != previousPrice) {
                isUptick.value = price > previousPrice
                flashAlpha.snapTo(1f)
                flashAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = MotionTokens.DURATION_FLASH,
                        easing = MotionTokens.EaseOutCurve
                    )
                )
            }
            previousPrice = price
        }
    }
    return remember(flashAlpha, isUptick) { PriceFlashHandle(flashAlpha.asState(), isUptick) }
}

/**
 * Status dot with a soft radar-pulse ring expanding every 2s.
 * When [active] is false, NO infinite transition is created so zero background frames are scheduled.
 */
@Composable
fun RadarPulseDot(
    color: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 7.dp,
    active: Boolean = true
) {
    Box(
        modifier = modifier.size(dotSize * 2.2f),
        contentAlignment = Alignment.Center
    ) {
        if (active) {
            val transition = rememberInfiniteTransition(label = "radar_pulse")
            val ringProgress = transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = MotionTokens.DURATION_PULSE, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "radar_ring_progress"
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .graphicsLayer {
                        val p = ringProgress.value
                        val scale = 1f + p * 1.45f
                        scaleX = scale
                        scaleY = scale
                        alpha = (1f - p) * 0.55f
                    }
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/**
 * Staggered GPU-accelerated entrance wrapper (fade + 12.dp upward slide).
 * Reads animation values strictly inside graphicsLayer (zero recomposition per frame).
 */
@Composable
fun StaggeredFadeSlideItem(
    index: Int,
    modifier: Modifier = Modifier,
    key: Any? = Unit,
    content: @Composable () -> Unit
) {
    val alphaAnim = remember(key) { Animatable(0f) }
    val offsetAnim = remember(key) { Animatable(12f) }

    LaunchedEffect(key) {
        val staggerMs = (index.coerceIn(0, 6) * 28L)
        if (staggerMs > 0L) delay(staggerMs)
        launch {
            alphaAnim.animateTo(
                1f,
                tween(durationMillis = MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)
            )
        }
        launch {
            offsetAnim.animateTo(
                0f,
                tween(durationMillis = MotionTokens.DURATION_REVEAL, easing = MotionTokens.EaseOutCurve)
            )
        }
    }

    Box(
        modifier = modifier.graphicsLayer {
            alpha = alphaAnim.value
            translationY = offsetAnim.value * density
        }
    ) {
        content()
    }
}

/**
 * Dark-mode skeleton shimmer block (#131820 -> #1D2633) with cached Brush and draw-phase reads.
 */
@Composable
fun SkeletonShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp
) {
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val translate = transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skeleton_shimmer_x"
    )
    val baseColor = Color(0xFF131820)
    val highlightColor = Color(0xFF1D2633)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(baseColor)
            .drawWithCache {
                val width = size.width
                val band = (width * 0.45f).coerceAtLeast(1f)
                val brush = Brush.linearGradient(
                    colors = listOf(baseColor, highlightColor, baseColor),
                    start = Offset.Zero,
                    end = Offset(band, size.height * 0.35f)
                )
                onDrawBehind {
                    val startX = translate.value * width - band * 0.5f
                    drawContext.canvas.save()
                    drawContext.canvas.translate(startX, 0f)
                    drawRect(brush = brush, size = Size(band, size.height))
                    drawContext.canvas.restore()
                }
            }
    )
}

@Composable
fun SkeletonShimmerCard(
    modifier: Modifier = Modifier,
    height: Dp = 96.dp
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(com.example.ui.theme.SideCandleTheme.palette.cardSurface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SkeletonShimmerBox(modifier = Modifier.width(120.dp).height(14.dp), cornerRadius = 6.dp)
            SkeletonShimmerBox(modifier = Modifier.width(64.dp).height(14.dp), cornerRadius = 6.dp)
        }
        SkeletonShimmerBox(
            modifier = Modifier.fillMaxWidth().height((height - 58.dp).coerceAtLeast(24.dp)),
            cornerRadius = 10.dp
        )
    }
}

/**
 * Draw-in checkmark icon using cached Path & PathMeasure (zero per-frame allocations).
 */
@Composable
fun AnimatedCheckmarkIcon(
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 2.5.dp,
    animationKey: Any = Unit
) {
    val progress = remember(animationKey) { Animatable(0f) }
    val fullPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }
    var lastW by remember { mutableFloatStateOf(-1f) }
    var lastH by remember { mutableFloatStateOf(-1f) }

    LaunchedEffect(animationKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 300, easing = MotionTokens.EaseOutCurve)
        )
    }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w != lastW || h != lastH) {
            lastW = w
            lastH = h
            fullPath.reset()
            fullPath.moveTo(w * 0.18f, h * 0.52f)
            fullPath.lineTo(w * 0.42f, h * 0.76f)
            fullPath.lineTo(w * 0.84f, h * 0.28f)
            pathMeasure.setPath(fullPath, false)
        }
        segmentPath.reset()
        pathMeasure.getSegment(0f, pathMeasure.length * progress.value, segmentPath, true)
        drawPath(
            path = segmentPath,
            color = color,
            style = Stroke(
                width = strokeWidth.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

/**
 * Sleek slide-down confirmation toast with an animated checkmark for order executions.
 */
@Composable
fun TradeConfirmationToast(
    visible: Boolean,
    message: String,
    isSuccess: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (isSuccess) Color(0xFF00E06C) else Color(0xFFFF4D5E)
    AnimatedVisibility(
        visible = visible && message.isNotBlank(),
        modifier = modifier,
        enter = slideInVertically(
            animationSpec = tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
            initialOffsetY = { -it - 24 }
        ) + fadeIn(tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve)),
        exit = slideOutVertically(
            animationSpec = tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve),
            targetOffsetY = { -it - 24 }
        ) + fadeOut(tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve))
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF141C27),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
            shadowElevation = 10.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSuccess) {
                        AnimatedCheckmarkIcon(
                            color = accent,
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.4.dp,
                            animationKey = message
                        )
                    } else {
                        Text(
                            text = "!",
                            color = accent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                    }
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color(0xFFF0F5FB),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Branded cold-launch splash overlay (cached radial glow, GPU-only exit).
 */
@Composable
fun SideCandleSplashOverlay(
    onFinished: () -> Unit
) {
    val redCandle = remember { Animatable(0f) }
    val greenCandle = remember { Animatable(0f) }
    val glowRing = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        redCandle.animateTo(1f, tween(240, easing = MotionTokens.EaseOutCurve))
        launch {
            greenCandle.animateTo(1f, tween(260, easing = MotionTokens.EaseOutCurve))
        }
        launch {
            delay(100)
            glowRing.animateTo(1f, tween(450, easing = MotionTokens.EaseOutCurve))
        }
        launch {
            delay(150)
            titleAlpha.animateTo(1f, tween(220, easing = MotionTokens.EaseOutCurve))
        }
        delay(560)
        launch {
            exitScale.animateTo(1.05f, tween(240, easing = MotionTokens.EaseOutCurve))
        }
        exitAlpha.animateTo(0f, tween(220, easing = MotionTokens.EaseOutCurve))
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .background(com.example.ui.theme.SideCandleTheme.palette.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(132.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val maxRadius = size.minDimension * 0.48f
                            val radial = Brush.radialGradient(
                                colors = listOf(Color(0xFF00E06C), Color.Transparent),
                                center = center,
                                radius = maxRadius
                            )
                            val baseStrokePx = 3.dp.toPx()
                            onDrawBehind {
                                val p = glowRing.value
                                if (p > 0.01f) {
                                    drawCircle(
                                        color = Color(0xFF00E06C).copy(alpha = (1f - p) * 0.45f),
                                        radius = maxRadius * (0.55f + p * 0.45f),
                                        center = center,
                                        style = Stroke(width = baseStrokePx * (1f - p * 0.5f))
                                    )
                                    drawCircle(
                                        brush = radial,
                                        radius = maxRadius,
                                        center = center,
                                        alpha = 0.22f * p
                                    )
                                }
                            }
                        }
                )

                Surface(
                    modifier = Modifier.size(84.dp),
                    shape = CircleShape,
                    color = com.example.ui.theme.SideCandleTheme.palette.cardSurface,
                    border = BorderStroke(1.2.dp, com.example.ui.theme.SideCandleTheme.palette.hairline)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(18.dp)) {
                        val w = size.width
                        val h = size.height
                        val stroke = 2.4.dp.toPx()
                        val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

                        val rp = redCandle.value
                        if (rp > 0f) {
                            val rx = w * 0.30f
                            val wickBottom = h * 0.90f
                            val wickTop = wickBottom - (h * 0.68f * rp)
                            drawLine(
                                color = Color(0xFFFF4D5E),
                                start = Offset(rx, wickBottom),
                                end = Offset(rx, wickTop),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                            val bodyBottom = h * 0.78f
                            val bodyHeight = h * 0.42f * rp
                            drawRoundRect(
                                color = Color(0xFFFF4D5E),
                                topLeft = Offset(rx - w * 0.13f, bodyBottom - bodyHeight),
                                size = Size(w * 0.26f, bodyHeight),
                                cornerRadius = radius
                            )
                        }

                        val gp = greenCandle.value
                        if (gp > 0f) {
                            val gx = w * 0.70f
                            val wickBottom = h * 0.80f
                            val wickTop = wickBottom - (h * 0.74f * gp)
                            drawLine(
                                color = Color(0xFF00E06C),
                                start = Offset(gx, wickBottom),
                                end = Offset(gx, wickTop),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                            val bodyBottom = h * 0.68f
                            val bodyHeight = h * 0.46f * gp
                            drawRoundRect(
                                color = Color(0xFF00E06C),
                                topLeft = Offset(gx - w * 0.13f, bodyBottom - bodyHeight),
                                size = Size(w * 0.26f, bodyHeight),
                                cornerRadius = radius
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Side Candle",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp
                ),
                color = Color(0xFFF0F5FB),
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha.value
                    translationY = (1f - titleAlpha.value) * 8f * density
                }
            )
        }
    }
}
