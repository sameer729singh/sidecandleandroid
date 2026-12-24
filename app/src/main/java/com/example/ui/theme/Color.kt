package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// V3.0 Borderless Light-Mode Fintech Design System Tokens (Default)
val FintechBackground = Color(0xFFF4F6FA) // cool alabaster
val FintechCardSurface = Color(0xFFFFFFFF) // pure borderless white
val FintechInputSurface = Color(0xFFEEF2F7) // soft tonal surface (inputs, chips, steppers)
val FintechSubtleSurface = Color(0xFFF8FAFC)
val FintechHairline = Color(0x140F172A) // subtle group divider only
val FintechOutlineStrong = Color(0xFFCBD5E1)

val MidnightNavyStart = Color(0xFF0F172A)
val MidnightNavyEnd = Color(0xFF1E293B)
val MidnightGlowBlue = Color(0xFF2563EB)
val MidnightGlowPurple = Color(0xFF6366F1)

// Disciplined Semantic Colors (90% Neutral / 10% Accent)
val RoyalBlue = Color(0xFF2563EB) // Electric Cobalt
val RoyalBlueSoft = Color(0x1A2563EB) // rgba(37,99,235,0.10)
val RoyalBluePressed = Color(0xFF1D4ED8)

val SoftPurple = Color(0xFF6366F1)
val SoftPurpleSoft = Color(0x1A6366F1)

val MintEmerald = Color(0xFF059669) // V3.0 Emerald
val MintEmeraldSoft = Color(0x1F059669) // rgba(5,150,105,0.12)

val WarmAmber = Color(0xFFD97706) // V3.0 Warm Amber
val WarmAmberSoft = Color(0x1FD97706) // rgba(217,119,6,0.12)

val SoftCoral = Color(0xFFE11D48) // V3.0 Rose
val SoftCoralSoft = Color(0x1FE11D48) // rgba(225,29,72,0.12)

val PaperSkyBlue = Color(0xFF0284C7) // Paper Mode Guard Accent
val PaperSkyBlueSoft = Color(0x1F0284C7)

val InkPrimary = Color(0xFF0F172A)
val InkSecondary = Color(0xFF475569)
val InkMuted = Color(0xFF94A3B8)

// V3.0 Borderless Dark Mode Palette (Settings > Appearance)
val ObsidianBackground = Color(0xFF0B0E14)
val ObsidianAtmosphereTop = Color(0xFF0F141D)
val SurfaceContainerLowest = Color(0xFF070A0F)
val SurfaceContainerLow = Color(0xFF10151E)
val TerminalSurface = Color(0xFF141923) // borderless card surface
val TerminalSurfaceElevated = Color(0xFF1D2432) // soft tonal surface
val TerminalSurfaceHighest = Color(0xFF252D3D)
val TerminalOutline = Color(0xFF334155)
val TerminalOutlineSubtle = Color(0x0FFFFFFF) // rgba(255,255,255,0.06)

// Backwards-compatible semantic tokens (used across legacy screens)
val DarkPrimary = Color(0xFF059669)
val DarkOnPrimary = Color(0xFFFFFFFF)
val BullishEmerald = Color(0xFF059669)
val BullishEmeraldContainer = Color(0x1F059669)
val OnBullishEmerald = Color(0xFFFFFFFF)

val BearishCrimson = Color(0xFFE11D48)
val BearishCrimsonContainer = Color(0x1FE11D48)
val OnBearishCrimson = Color(0xFFFFFFFF)
val DarkError = Color(0xFFFB7185)
val DarkOnError = Color(0xFF4C0519)
val DarkErrorContainer = Color(0xFF4C0519)
val DarkOnErrorContainer = Color(0xFFFFE4E6)

val GoldAmber = Color(0xFFD97706)
val DarkTertiary = Color(0xFFD97706)
val GoldAmberContainer = Color(0x1FD97706)
val OnGoldAmber = Color(0xFF451A03)

val DiagnosticCyan = Color(0xFF2563EB)
val DarkOnSecondary = Color(0xFFFFFFFF)
val DiagnosticCyanContainer = Color(0x1A2563EB)

val TextPrimary = Color(0xFFF3F6FB)
val TextSecondary = Color(0xFF94A0B4)
val TextMuted = Color(0xFF647084)
val InverseSurface = Color(0xFF0F172A)
val InverseOnSurface = Color(0xFFFFFFFF)
val InversePrimary = Color(0xFF60A5FA)

@Immutable
data class SideCandlePalette(
    val isDark: Boolean,
    val background: Color,
    val cardSurface: Color,
    val inputSurface: Color,
    val subtleSurface: Color,
    val hairline: Color,
    val heroNavyStart: Color,
    val heroNavyEnd: Color,
    val heroInkPrimary: Color,
    val heroInkSecondary: Color,
    val royalBlue: Color,
    val royalBlueSoft: Color,
    val softPurple: Color,
    val softPurpleSoft: Color,
    val emerald: Color,
    val emeraldSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val coral: Color,
    val coralSoft: Color,
    val paperBlue: Color,
    val paperBlueSoft: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val cardShadowColor: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    val chartGrid: Color,
    val navBarSurface: Color
)

val LightSideCandlePalette = SideCandlePalette(
    isDark = false,
    background = FintechBackground,
    cardSurface = FintechCardSurface,
    inputSurface = FintechInputSurface,
    subtleSurface = FintechSubtleSurface,
    hairline = FintechHairline,
    heroNavyStart = MidnightNavyStart,
    heroNavyEnd = MidnightNavyEnd,
    heroInkPrimary = Color(0xFFFFFFFF),
    heroInkSecondary = Color(0xFFCBD5E1),
    royalBlue = RoyalBlue,
    royalBlueSoft = RoyalBlueSoft,
    softPurple = SoftPurple,
    softPurpleSoft = SoftPurpleSoft,
    emerald = MintEmerald,
    emeraldSoft = MintEmeraldSoft,
    amber = WarmAmber,
    amberSoft = WarmAmberSoft,
    coral = SoftCoral,
    coralSoft = SoftCoralSoft,
    paperBlue = PaperSkyBlue,
    paperBlueSoft = PaperSkyBlueSoft,
    textPrimary = InkPrimary,
    textSecondary = InkSecondary,
    textMuted = InkMuted,
    cardShadowColor = Color(0x140F172A),
    shimmerBase = Color(0xFFEEF2F7),
    shimmerHighlight = Color(0xFFE2E8F0),
    chartGrid = Color(0x140F172A),
    navBarSurface = Color(0xE0FFFFFF) // rgba(255,255,255,0.88) frosted glass
)

val DarkSideCandlePalette = SideCandlePalette(
    isDark = true,
    background = ObsidianBackground,
    cardSurface = TerminalSurface,
    inputSurface = TerminalSurfaceElevated,
    subtleSurface = SurfaceContainerLow,
    hairline = TerminalOutlineSubtle,
    heroNavyStart = Color(0xFF141923),
    heroNavyEnd = Color(0xFF1E293B),
    heroInkPrimary = Color(0xFFF3F6FB),
    heroInkSecondary = Color(0xFF94A0B4),
    royalBlue = Color(0xFF3B82F6),
    royalBlueSoft = Color(0x263B82F6),
    softPurple = Color(0xFF818CF8),
    softPurpleSoft = Color(0x26818CF8),
    emerald = Color(0xFF10B981),
    emeraldSoft = Color(0x2410B981),
    amber = Color(0xFFF59E0B),
    amberSoft = Color(0x24F59E0B),
    coral = Color(0xFFF43F5E),
    coralSoft = Color(0x24F43F5E),
    paperBlue = Color(0xFF38BDF8),
    paperBlueSoft = Color(0x2438BDF8),
    textPrimary = TextPrimary,
    textSecondary = TextSecondary,
    textMuted = TextMuted,
    cardShadowColor = Color(0x55000000),
    shimmerBase = Color(0xFF141923),
    shimmerHighlight = Color(0xFF1D2432),
    chartGrid = Color(0x14FFFFFF),
    navBarSurface = Color(0xDE141923) // rgba(20,25,35,0.87) frosted glass
)
