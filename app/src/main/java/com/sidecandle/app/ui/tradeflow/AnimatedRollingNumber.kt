package com.sidecandle.app.ui.tradeflow

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset

/**
 * Extracts a numeric value from a formatted currency/counter string (e.g. "+$1,234.56" -> 1234.56,
 * "Open (1)" -> 1.0) so odometer roll direction matches the semantic increase or decrease.
 */
internal fun parseComparableNumeric(formatted: String): Double? {
    val cleaned = buildString {
        for (ch in formatted) {
            if (ch.isDigit() || ch == '.' || ch == '-') append(ch)
        }
    }
    return cleaned.toDoubleOrNull()
}

/**
 * Determines whether the new formatted number represents an increase (rolls upward from bottom)
 * or a decrease (rolls downward from top).
 */
internal fun computeRollUpward(previous: String, current: String): Boolean {
    val prevNum = parseComparableNumeric(previous)
    val currNum = parseComparableNumeric(current)
    return if (prevNum != null && currNum != null && prevNum != currNum) {
        currNum > prevNum
    } else {
        current >= previous
    }
}

/**
 * Mechanical odometer-style rolling number composable.
 *
 * - Splits [value] into individual characters, keeping static symbols (`$`, `,`, `.`, `+`, `-`, etc.)
 *   anchored while only numeric digits animate.
 * - Uses `AnimatedContent` with vertical slide + fade:
 *   - Increasing value: new digit slides in from bottom (`+height`), old exits to top (`-height`).
 *   - Decreasing value: new digit slides in from top (`-height`), old exits to bottom (`+height`).
 * - Applies `fontFeatureSettings = "tnum"` so digits never jitter horizontally while rolling.
 * - Respects system reduced-motion settings.
 */
@Composable
fun AnimatedRollingNumber(
    value: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    reducedMotion: Boolean = rememberReducedMotion()
) {
    val tabularStyle = remember(style) { style.tabularNums() }
    val lastValueHolder = remember { arrayOf(value) }
    val previousValue = lastValueHolder[0]
    val isIncreasing = computeRollUpward(previousValue, value)

    SideEffect {
        lastValueHolder[0] = value
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clipToBounds()
            .semantics(mergeDescendants = true) {
                contentDescription = value
            }
    ) {
        // Right-aligned index stability ensures trailing digits stay paired when length changes
        // (e.g. "$9,999.00" <-> "$10,000.00" or "9" <-> "10").
        val len = value.length
        for (i in 0 until len) {
            val ch = value[i]
            val slotKey = len - 1 - i
            if (ch.isDigit() && !reducedMotion) {
                androidx.compose.runtime.key(slotKey) {
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            val springSpec = spring<IntOffset>(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            val fadeSpec = spring<Float>(
                                dampingRatio = 0.82f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            val enter = slideInVertically(animationSpec = springSpec) { height ->
                                if (isIncreasing) height else -height
                            } + fadeIn(animationSpec = fadeSpec)
                            val exit = slideOutVertically(animationSpec = springSpec) { height ->
                                if (isIncreasing) -height else height
                            } + fadeOut(animationSpec = fadeSpec)
                            (enter togetherWith exit).using(SizeTransform(clip = true))
                        },
                        label = "odometer_digit_$slotKey"
                    ) { digit ->
                        Text(
                            text = digit.toString(),
                            style = tabularStyle,
                            color = color,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    }
                }
            } else {
                Text(
                    text = ch.toString(),
                    style = tabularStyle,
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}
