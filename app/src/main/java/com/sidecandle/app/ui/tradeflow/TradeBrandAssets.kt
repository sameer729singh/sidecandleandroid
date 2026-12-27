package com.sidecandle.app.ui.tradeflow

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * Palette constants matching the 2026 liquid-glass trading execution design system.
 */
object TradeFlowColors {
    val EmeraldPrimary = Color(0xFF00A86B)
    val EmeraldBright = Color(0xFF00C875)
    val EmeraldDeep = Color(0xFF00995E)
    val EmeraldSoftBg = Color(0xFFE6F9F0)
    val CoralLoss = Color(0xFFEF4444)
    val CoralSoftBg = Color(0xFFFEE2E2)
    val ExnessNavy = Color(0xFF111827)
    val ExnessPillBg = Color(0xFFEFF6FF)
    val ExnessPillText = Color(0xFF2563EB)
    val SurfaceScreen = Color(0xFFF5F7FA)
    val SurfaceCard = Color(0xFFFFFFFF)
    val SurfaceInput = Color(0xFFF1F5F9)
    val BorderLight = Color(0xFFE5E7EB)
    val TextPrimary = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF64748B)
    val TextMuted = Color(0xFF94A3B8)
    val BitcoinOrange = Color(0xFFF7931A)
    val BitcoinOrangeLight = Color(0xFFFFB340)
    val BitcoinOrangeDark = Color(0xFFE07A00)
}

/**
 * Applies OpenType tabular lining figures (`tnum`) so rolling digits maintain fixed horizontal width.
 */
fun TextStyle.tabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Reads system animator duration scale safely across Android API levels (and defaults to
 * animations enabled inside Android Studio `@Preview` inspection mode).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale <= 0.01f
        }.getOrDefault(false)
    }
}

/**
 * Reads the current system motion duration multiplier (0f when animations are disabled).
 */
@Composable
fun rememberMotionScale(): Float {
    if (LocalInspectionMode.current) return 1f
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ).coerceIn(0f, 5f)
        }.getOrDefault(1f)
    }
}

/**
 * Crisp vector-rendered circular asset badge extensible by symbol (`BTCUSDT`, `ETHUSDT`, `XAUUSD`, etc.).
 * Renders sharply at any DPI without bitmap scaling artifacts.
 */
@Composable
fun CryptoIcon(
    symbol: String,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    val clean = symbol.trim().uppercase(Locale.US)
    val isBtc = clean.startsWith("BTC")
    val isEth = clean.startsWith("ETH")
    val isXau = clean.startsWith("XAU")

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .semantics { contentDescription = "$clean logo" }
    ) {
        when {
            isBtc -> {
                Canvas(modifier = Modifier.size(size)) {
                    val w = this.size.width
                    val h = this.size.height
                    // #F7931A gradient circle
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                TradeFlowColors.BitcoinOrangeLight,
                                TradeFlowColors.BitcoinOrange,
                                TradeFlowColors.BitcoinOrangeDark
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(w, h)
                        )
                    )
                    // Subtle top inner specular arc
                    drawCircle(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.28f), Color.Transparent),
                            startY = 0f,
                            endY = h * 0.55f
                        )
                    )
                    // Crisp white vector ₿ symbol
                    val strokeW = w * 0.088f
                    val stemLeftX = w * 0.43f
                    val stemRightX = w * 0.56f
                    val stemTopY = h * 0.17f
                    val stemBottomY = h * 0.83f
                    val bodyTopY = h * 0.27f
                    val bodyMidY = h * 0.49f
                    val bodyBottomY = h * 0.73f

                    // Vertical stems (top and bottom serifs)
                    drawLine(
                        color = Color.White,
                        start = Offset(stemLeftX, stemTopY),
                        end = Offset(stemLeftX, stemBottomY),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(stemRightX, stemTopY),
                        end = Offset(stemRightX, bodyTopY + strokeW * 0.4f),
                        strokeWidth = strokeW * 0.9f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(stemRightX, bodyBottomY - strokeW * 0.4f),
                        end = Offset(stemRightX, stemBottomY),
                        strokeWidth = strokeW * 0.9f,
                        cap = StrokeCap.Round
                    )

                    // Left serif ticks + double bowls of B
                    val bPath = Path().apply {
                        // Top horizontal bar into upper bowl
                        moveTo(w * 0.31f, bodyTopY)
                        lineTo(w * 0.57f, bodyTopY)
                        cubicTo(
                            w * 0.72f, bodyTopY,
                            w * 0.72f, bodyMidY,
                            w * 0.56f, bodyMidY
                        )
                        lineTo(w * 0.38f, bodyMidY)
                        // Lower slightly wider bowl
                        moveTo(w * 0.55f, bodyMidY)
                        cubicTo(
                            w * 0.75f, bodyMidY,
                            w * 0.75f, bodyBottomY,
                            w * 0.57f, bodyBottomY
                        )
                        lineTo(w * 0.31f, bodyBottomY)
                    }
                    drawPath(
                        path = bPath,
                        color = Color.White,
                        style = Stroke(
                            width = strokeW,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            isEth -> {
                Canvas(modifier = Modifier.size(size)) {
                    val w = this.size.width
                    val h = this.size.height
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFF7B8CDE), Color(0xFF4F5FD5), Color(0xFF3341A8))
                        )
                    )
                    val cx = w * 0.5f
                    val upper = Path().apply {
                        moveTo(cx, h * 0.19f)
                        lineTo(w * 0.72f, h * 0.51f)
                        lineTo(cx, h * 0.62f)
                        lineTo(w * 0.28f, h * 0.51f)
                        close()
                    }
                    val lower = Path().apply {
                        moveTo(cx, h * 0.68f)
                        lineTo(w * 0.71f, h * 0.56f)
                        lineTo(cx, h * 0.82f)
                        lineTo(w * 0.29f, h * 0.56f)
                        close()
                    }
                    drawPath(upper, color = Color.White)
                    drawPath(lower, color = Color.White.copy(alpha = 0.85f))
                }
            }

            isXau -> {
                Canvas(modifier = Modifier.size(size)) {
                    val w = this.size.width
                    val h = this.size.height
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFFFDE047), Color(0xFFEAB308), Color(0xFFB45309))
                        )
                    )
                    val bar = Path().apply {
                        moveTo(w * 0.28f, h * 0.66f)
                        lineTo(w * 0.36f, h * 0.36f)
                        lineTo(w * 0.64f, h * 0.36f)
                        lineTo(w * 0.72f, h * 0.66f)
                        close()
                    }
                    drawPath(bar, color = Color.White)
                }
            }

            else -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(size)
                        .background(
                            brush = Brush.linearGradient(
                                listOf(Color(0xFF334155), Color(0xFF0F172A))
                            ),
                            shape = CircleShape
                        )
                ) {
                    Text(
                        text = clean.take(2).ifEmpty { "$" },
                        color = Color.White,
                        fontSize = (size.value * 0.36f).sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Compact rounded-square broker badge (`EX`) in deep navy/charcoal (#111827).
 * Reusable both in the Exness Account card and as a mini-badge inside live position cards.
 */
@Composable
fun ExnessBadge(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    cornerRadius: Dp = 4.dp
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(TradeFlowColors.ExnessNavy)
            .semantics { contentDescription = "Exness broker badge" }
    ) {
        Text(
            text = "EX",
            color = Color.White,
            fontSize = (size.value * 0.44f).sp,
            lineHeight = (size.value * 0.46f).sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.2).sp
        )
    }
}

/**
 * Live status indicator with a 6.dp emerald dot (#00C875) and an infinite expanding/fading
 * halo ring (1200ms, FastOutSlowInEasing) paired with a compact "LIVE" pill label.
 */
@Composable
fun PulsingLiveDot(
    modifier: Modifier = Modifier,
    label: String = "LIVE",
    dotColor: Color = TradeFlowColors.EmeraldBright,
    showPill: Boolean = true
) {
    val reducedMotion = rememberReducedMotion()
    val pulseProgress by if (reducedMotion) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        val transition = rememberInfiniteTransition(label = "live_dot_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "live_halo_progress"
        )
    }

    val content: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = if (showPill) {
                Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            } else {
                Modifier
            }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(12.dp)
            ) {
                if (!reducedMotion) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .graphicsLayer {
                                val scale = 1f + pulseProgress * 1.45f
                                scaleX = scale
                                scaleY = scale
                                alpha = (1f - pulseProgress) * 0.55f
                            }
                            .background(dotColor, CircleShape)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(dotColor, CircleShape)
                )
            }
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    color = TradeFlowColors.EmeraldPrimary,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
            }
        }
    }

    if (showPill) {
        Surface(
            shape = CircleShape,
            color = TradeFlowColors.EmeraldSoftBg,
            border = BorderStroke(0.6.dp, dotColor.copy(alpha = 0.25f)),
            modifier = modifier
        ) {
            content()
        }
    } else {
        Box(modifier = modifier) { content() }
    }
}
