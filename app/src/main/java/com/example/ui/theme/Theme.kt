package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val LocalSideCandlePalette = staticCompositionLocalOf { LightSideCandlePalette }

private val SideCandleLightColorScheme = lightColorScheme(
    primary = RoyalBlue,
    onPrimary = Color.White,
    primaryContainer = RoyalBlueSoft,
    onPrimaryContainer = RoyalBlue,
    secondary = SoftPurple,
    onSecondary = Color.White,
    secondaryContainer = SoftPurpleSoft,
    onSecondaryContainer = SoftPurple,
    tertiary = WarmAmber,
    onTertiary = OnGoldAmber,
    tertiaryContainer = WarmAmberSoft,
    onTertiaryContainer = Color(0xFF92400E),
    error = SoftCoral,
    onError = Color.White,
    errorContainer = SoftCoralSoft,
    onErrorContainer = Color(0xFF991B1B),
    background = FintechBackground,
    onBackground = InkPrimary,
    surface = FintechBackground,
    onSurface = InkPrimary,
    surfaceVariant = FintechInputSurface,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = FintechCardSurface,
    surfaceContainerLow = FintechSubtleSurface,
    surfaceContainer = FintechCardSurface,
    surfaceContainerHigh = FintechInputSurface,
    surfaceContainerHighest = FintechHairline,
    outline = FintechOutlineStrong,
    outlineVariant = FintechHairline,
    inverseSurface = MidnightNavyStart,
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFF60A5FA)
)

private val SideCandleDarkColorScheme = darkColorScheme(
    primary = Color(0xFF10B981),
    onPrimary = Color(0xFF032312),
    primaryContainer = Color(0xFF0C2B1D),
    onPrimaryContainer = Color(0xFF6EE7B7),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF042A3D),
    secondaryContainer = Color(0xFF0F2536),
    onSecondaryContainer = Color(0xFF7DD3FC),
    tertiary = Color(0xFFF5B731),
    onTertiary = Color(0xFF2B1C00),
    tertiaryContainer = Color(0xFF2C2312),
    onTertiaryContainer = Color(0xFFFAC858),
    error = Color(0xFFEF4444),
    onError = Color.White,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = ObsidianBackground,
    onSurface = TextPrimary,
    surfaceVariant = TerminalOutlineSubtle,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = TerminalSurface,
    surfaceContainerHigh = TerminalSurfaceElevated,
    surfaceContainerHighest = TerminalSurfaceHighest,
    outline = TerminalOutline,
    outlineVariant = TerminalOutlineSubtle,
    inverseSurface = Color(0xFFF5F7FA),
    inverseOnSurface = TerminalSurface,
    inversePrimary = Color(0xFF10B981)
)

private val SideCandleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

object SideCandleTheme {
    val palette: SideCandlePalette
        @Composable
        @ReadOnlyComposable
        get() = LocalSideCandlePalette.current
}

@Composable
fun SideCandleTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SideCandleDarkColorScheme else SideCandleLightColorScheme
    val palette = if (darkTheme) DarkSideCandlePalette else LightSideCandlePalette
    CompositionLocalProvider(LocalSideCandlePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SideCandleTypography,
            shapes = SideCandleShapes,
            content = content
        )
    }
}
