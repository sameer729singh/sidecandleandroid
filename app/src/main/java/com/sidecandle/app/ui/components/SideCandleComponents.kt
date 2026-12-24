package com.sidecandle.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.SideCandleTheme
import com.example.ui.theme.SourceCodeProFontFamily
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.TerminalOutlineSubtle
import com.example.ui.theme.TerminalSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.sidecandle.app.ui.navigation.TopLevelDestination
import androidx.compose.ui.draw.shadow

/**
 * Clean deep obsidian surface backdrop matching the reference screenshots.
 */
fun Modifier.obsidianAmbientGlow(
    backgroundColor: Color = ObsidianBackground,
    glowColor: Color = BullishEmerald,
    glowAlpha: Float = 0.032f
): Modifier = this.drawWithCache {
    val glowBrush = Brush.radialGradient(
        colors = listOf(glowColor.copy(alpha = glowAlpha), Color.Transparent),
        center = Offset(size.width * 0.5f, 0f),
        radius = (size.width * 0.9f).coerceAtLeast(1f)
    )
    onDrawBehind {
        drawRect(color = backgroundColor)
        drawCircle(brush = glowBrush)
    }
}

/**
 * Circular dual-candle Side Candle brand mark adapting cleanly to Light & Dark themes.
 */
@Composable
fun SideCandleBrandLogoIcon(
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    Surface(
        shape = CircleShape,
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.hairline),
        modifier = modifier.size(36.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val stroke = (w * 0.11f).coerceAtLeast(1.8f)

                val leftX = w * 0.30f
                drawLine(
                    color = BullishEmerald,
                    start = Offset(leftX, h * 0.10f),
                    end = Offset(leftX, h * 0.90f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawRoundRect(
                    color = BullishEmerald,
                    topLeft = Offset(w * 0.15f, h * 0.28f),
                    size = Size(w * 0.30f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )

                val rightX = w * 0.70f
                drawLine(
                    color = BearishCrimson,
                    start = Offset(rightX, h * 0.14f),
                    end = Offset(rightX, h * 0.86f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawRoundRect(
                    color = BearishCrimson,
                    topLeft = Offset(w * 0.55f, h * 0.24f),
                    size = Size(w * 0.30f, h * 0.36f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                )
            }
        }
    }
}

/**
 * V3.0 Floating frosted-glass capsule dock (5 tabs: Home, Chart, Trade, Open, Bots):
 * positioned 12dp above the bottom safe-area inset with 16dp side margins, 999dp capsule radius,
 * translucent surface, soft drop shadow, and a sliding Cobalt pill indicator behind the active tab.
 */
@Composable
fun FloatingPillBottomBar(
    tabs: List<TopLevelDestination>,
    currentRoute: String,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier,
    badgeCounts: Map<String, Int> = emptyMap()
) {
    val palette = SideCandleTheme.palette
    val activeAccent = if (palette.isDark) Color(0xFF60A5FA) else palette.royalBlue
    val activePillBg = if (palette.isDark) palette.royalBlue.copy(alpha = 0.22f) else palette.royalBlue.copy(alpha = 0.11f)
    val inactiveTint = palette.textMuted
    val dockShape = CircleShape

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .testTag("floating_pill_bottom_nav"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = palette.navBarSurface,
            tonalElevation = 0.dp,
            shadowElevation = if (palette.isDark) 10.dp else 14.dp,
            shape = dockShape,
            border = if (palette.isDark) BorderStroke(0.8.dp, Color(0x1FFFFFFF)) else BorderStroke(0.8.dp, Color(0xCCFFFFFF)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .clip(dockShape)
                .background(
                    Brush.verticalGradient(
                        if (palette.isDark) {
                            listOf(Color(0xE8171D29), Color(0xEC111621))
                        } else {
                            listOf(Color(0xEBFFFFFF), Color(0xE0F8FAFE))
                        }
                    )
                )
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                val tabCount = tabs.size.coerceAtLeast(1)
                val tabWidth = maxWidth / tabCount
                val tabWidthPx = with(LocalDensity.current) { tabWidth.toPx() }
                val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
                val indicatorTx = animateFloatAsState(
                    targetValue = tabWidthPx * selectedIndex,
                    animationSpec = MotionTokens.interactiveFloatSpring(),
                    label = "nav_indicator_tx"
                )

                // Sliding soft Cobalt capsule behind the active tab
                Box(
                    modifier = Modifier
                        .graphicsLayer { translationX = indicatorTx.value }
                        .width(tabWidth)
                        .height(52.dp)
                        .padding(horizontal = 2.dp)
                        .clip(CircleShape)
                        .background(activePillBg)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        val badgeCount = badgeCounts[tab.route] ?: 0
                        val interactionSource = remember { MutableInteractionSource() }
                        val contentTint by animateColorAsState(
                            targetValue = if (selected) activeAccent else inactiveTint,
                            animationSpec = tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve),
                            label = "nav_tint_${tab.route}"
                        )
                        val bounceScale = remember { Animatable(1f) }
                        LaunchedEffect(selected) {
                            if (selected) {
                                bounceScale.snapTo(1f)
                                bounceScale.animateTo(1.09f, tween(110, easing = MotionTokens.EaseOutCurve))
                                bounceScale.animateTo(1f, MotionTokens.interactiveFloatSpring())
                            }
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .tactilePressScale(interactionSource, targetScale = 0.94f)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) { onSelectTab(tab.route) }
                                .padding(horizontal = 2.dp, vertical = 4.dp)
                                .testTag(tab.testTag)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.TopEnd,
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = bounceScale.value
                                        scaleY = bounceScale.value
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                        tint = contentTint,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    if (badgeCount > 0) {
                                        val badgeScale = remember { Animatable(1f) }
                                        LaunchedEffect(badgeCount) {
                                            badgeScale.snapTo(1.22f)
                                            badgeScale.animateTo(1f, MotionTokens.bounceSpring())
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = palette.royalBlue,
                                            modifier = Modifier
                                                .padding(start = 15.dp)
                                                .heightIn(min = 14.dp)
                                                .graphicsLayer {
                                                    scaleX = badgeScale.value
                                                    scaleY = badgeScale.value
                                                }
                                        ) {
                                            Text(
                                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 8.5.sp,
                                                    lineHeight = 10.sp
                                                ).tabular(),
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = stringResource(tab.labelRes),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = contentTint,
                                    maxLines = 1,
                                    softWrap = false,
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

/**
 * V3.0 Borderless 24dp tonal card with diffused drop shadow in Light Mode
 * and clean surface-shift contrast in Dark Mode (no harsh 1dp card outlines).
 */
@Composable
fun TerminalCard(
    modifier: Modifier = Modifier,
    borderColor: Color = Color.Transparent,
    containerColor: Color = SideCandleTheme.palette.cardSurface,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = SideCandleTheme.palette
    val shape = RoundedCornerShape(24.dp)
    Card(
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
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = null,
        shape = shape,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/**
 * Smooth spring-animated expandable card for progressive disclosure of advanced options.
 */
@Composable
fun ExpandableSectionCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.secondary,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeColor: Color = MaterialTheme.colorScheme.secondary,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    headerTestTag: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve),
        label = "expand_chevron_$title"
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(0.9.dp, borderColor),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onToggle)
                    .then(if (headerTestTag != null) Modifier.testTag(headerTestTag) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (icon != null) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(iconTint.copy(alpha = 0.13f))
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!badgeText.isNullOrBlank()) {
                        StatusBadge(
                            label = badgeText,
                            containerColor = badgeColor.copy(alpha = 0.14f),
                            contentColor = badgeColor,
                            borderColor = badgeColor.copy(alpha = 0.30f)
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(rotation)
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)) +
                    expandVertically(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)),
                exit = fadeOut(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve)) +
                    shrinkVertically(tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        thickness = 0.8.dp
                    )
                    content()
                }
            }
        }
    }
}

/**
 * Clean tappable row item for Settings and navigation hubs.
 */
@Composable
fun SettingsRowItem(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    trailingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    showIconBackground: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showIconBackground) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(iconTint.copy(alpha = 0.13f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(19.dp)
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = SourceCodeProFontFamily,
                    color = trailingColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

enum class SegmentPillStyle {
    EMERALD_SOLID,
    EMERALD_TINTED,
    ELEVATED_DARK
}

/**
 * Clean 2- or 3-option segmented pill switch with smooth active surface transition,
 * supporting solid-emerald tabs (Positions/History), emerald-tinted tabs (Trade), or elevated dark.
 */
@Composable
fun SegmentedPillSwitch(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "segment",
    activeStyle: SegmentPillStyle = SegmentPillStyle.EMERALD_SOLID
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        val count = options.size.coerceAtLeast(1)
        val clampedIndex = selectedIndex.coerceIn(0, count - 1)
        val pillBg = when (activeStyle) {
            SegmentPillStyle.EMERALD_SOLID -> BullishEmerald
            SegmentPillStyle.EMERALD_TINTED -> BullishEmeraldContainer
            SegmentPillStyle.ELEVATED_DARK -> TerminalSurfaceElevated
        }
        val pillBorder = if (activeStyle == SegmentPillStyle.EMERALD_TINTED) {
            BorderStroke(0.8.dp, BullishEmerald.copy(alpha = 0.4f))
        } else {
            null
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp)
        ) {
            val slotWidth = maxWidth / count
            val slotWidthPx = with(LocalDensity.current) { slotWidth.toPx() }
            val pillTx = animateFloatAsState(
                targetValue = slotWidthPx * clampedIndex,
                animationSpec = MotionTokens.interactiveFloatSpring(),
                label = "seg_slide_tx"
            )

            // Smooth sliding active pill background driven purely on GPU layer
            Surface(
                color = pillBg,
                shape = RoundedCornerShape(9.dp),
                border = pillBorder,
                modifier = Modifier
                    .graphicsLayer { translationX = pillTx.value }
                    .width(slotWidth)
                    .height(42.dp)
            ) {}

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEachIndexed { idx, label ->
                    val active = idx == clampedIndex
                    val targetFg = when {
                        !active -> MaterialTheme.colorScheme.onSurfaceVariant
                        activeStyle == SegmentPillStyle.EMERALD_SOLID -> OnBullishEmerald
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    val fg by animateColorAsState(
                        targetValue = targetFg,
                        animationSpec = tween(MotionTokens.DURATION_FAST, easing = MotionTokens.EaseOutCurve),
                        label = "seg_fg_$idx"
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .tactilePressScale(interactionSource, targetScale = 0.96f)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) { onSelect(idx) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("${testTagPrefix}_$idx")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatusBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    borderColor: Color = contentColor.copy(alpha = 0.28f),
    leadingIcon: ImageVector? = null,
    showDot: Boolean = false,
    pulseDot: Boolean = false
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
        border = BorderStroke(0.8.dp, borderColor)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp)
                )
            } else if (pulseDot) {
                RadarPulseDot(
                    color = contentColor,
                    dotSize = 6.dp,
                    active = true
                )
            } else if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(contentColor)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.secondary,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(iconTint.copy(alpha = 0.13f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    supportingText: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = MaterialTheme.colorScheme.secondary,
    useMonospaceValue: Boolean = true
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = if (useMonospaceValue) SourceCodeProFontFamily else MaterialTheme.typography.titleMedium.fontFamily,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!supportingText.isNullOrBlank()) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    badgeStyle: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        if (badgeStyle) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = SourceCodeProFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.5.sp,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        } else {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = SourceCodeProFontFamily,
                fontWeight = FontWeight.Medium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.secondary,
    action: (@Composable () -> Unit)? = null
) {
    val entranceAlpha = remember { Animatable(0f) }
    val entranceOffset = remember { Animatable(10f) }
    LaunchedEffect(Unit) {
        entranceAlpha.animateTo(1f, tween(MotionTokens.DURATION_STANDARD, easing = MotionTokens.EaseOutCurve))
    }
    LaunchedEffect(Unit) {
        entranceOffset.animateTo(0f, tween(MotionTokens.DURATION_REVEAL, easing = MotionTokens.EaseOutCurve))
    }
    TerminalCard(
        modifier = modifier.graphicsLayer {
            alpha = entranceAlpha.value
            translationY = entranceOffset.value * density
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.13f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (action != null) {
                action()
            }
        }
    }
}
