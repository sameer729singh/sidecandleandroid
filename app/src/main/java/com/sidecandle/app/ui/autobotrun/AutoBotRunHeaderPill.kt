package com.sidecandle.app.ui.autobotrun

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.GoldAmber
import com.sidecandle.app.ui.components.RadarPulseDot
import com.sidecandle.app.ui.components.tabular
import com.sidecandle.app.ui.components.tactilePressScale

@Composable
fun AutoBotRunHeaderPill(
    runningCount: Int,
    pausedCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    val palette = com.example.ui.theme.SideCandleTheme.palette
    val (dotColor, bgColor, borderColor, textColor, label) = when {
        runningCount > 0 -> PillStyle(
            dot = palette.emerald,
            bg = palette.emeraldSoft,
            border = palette.emerald.copy(alpha = 0.45f),
            text = palette.emerald,
            label = "AutoBot Run · $runningCount"
        )
        pausedCount > 0 -> PillStyle(
            dot = palette.amber,
            bg = palette.amberSoft,
            border = palette.amber.copy(alpha = 0.45f),
            text = palette.amber,
            label = "AutoBot Run · $pausedCount"
        )
        else -> PillStyle(
            dot = palette.textMuted,
            bg = palette.inputSurface,
            border = palette.hairline,
            text = palette.textSecondary,
            label = "AutoBot Run"
        )
    }

    Surface(
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .tactilePressScale(interactionSource, targetScale = 0.96f, enableHaptic = false)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .testTag("autobot_run_header_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            RadarPulseDot(
                color = dotColor,
                dotSize = 7.dp,
                active = runningCount > 0 || pausedCount > 0
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class PillStyle(
    val dot: Color,
    val bg: Color,
    val border: Color,
    val text: Color,
    val label: String
)
