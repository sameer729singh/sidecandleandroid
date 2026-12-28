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
    primary = DarkPrimaryBlue,
    onPrimary = DarkOnPrimaryBlue,
    primaryContainer = DarkPrimaryContainerBlue,
    onPrimaryContainer = DarkOnPrimaryContainerBlue,
    secondary = DarkSecondaryBlue,
    onSecondary = DarkOnSecondaryBlue,
    secondaryContainer = DarkSecondaryContainerBlue,
    onSecondaryContainer = DarkOnSecondaryContainerBlue,
    tertiary = DarkTertiaryPeach,
    onTertiary = DarkOnTertiaryPeach,
    tertiaryContainer = DarkTertiaryContainerPeach,
    onTertiaryContainer = DarkOnTertiaryContainerPeach,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = ObsidianBackground,
    onSurface = TextPrimary,
    surfaceVariant = DarkOutlineVariant,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = TerminalSurface,
    surfaceContainerHigh = TerminalSurfaceElevated,
    surfaceContainerHighest = TerminalSurfaceHighest,
    outline = TerminalOutline,
    outlineVariant = TerminalOutlineSubtle,
    inverseSurface = InverseSurface,
    inverseOnSurface = InverseOnSurface,
    inversePrimary = InversePrimary
)

private val SideCandleShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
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
