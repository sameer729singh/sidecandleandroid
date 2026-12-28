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

// V4 Dark Material 3 Design System Tokens (Default)
val ObsidianBackground = Color(0xFF10131A) // dark-surface / dark-background
val ObsidianAtmosphereTop = Color(0xFF10131A)
val SurfaceContainerLowest = Color(0xFF0B0E15)
val SurfaceContainerLow = Color(0xFF191B23) // primary cards
val TerminalSurface = Color(0xFF1D2027) // nested cards / nav bar
val TerminalSurfaceElevated = Color(0xFF272A31) // buttons / active tabs
val TerminalSurfaceHighest = Color(0xFF32353C) // switch tracks / muted badges
val TerminalOutline = Color(0xFF8C909F) // dark-outline
val TerminalOutlineSubtle = Color(0x40424754) // dark-outline-variant @ 25%
val DarkOutlineVariant = Color(0xFF424754)

// Exact semantic tokens from design spec
val ProfitGreen = Color(0xFF34D399)
val OnProfitGreen = Color(0xFF003824)
val ProfitContainerDark = Color(0xFF064E3B)
val OnProfitContainerDark = Color(0xFFA7F3D0)

val LossRed = Color(0xFFF87171)
val OnLossRed = Color(0xFF450A0A)
val LossContainerDark = Color(0xFF7F1D1D)
val OnLossContainerDark = Color(0xFFFECACA)

val HedgeAmber = Color(0xFFFBBF24)
val OnHedgeAmber = Color(0xFF451A03)
val HedgeContainerDark = Color(0xFF422006)
val OnHedgeContainerDark = Color(0xFFFDE68A)

val DarkPrimaryBlue = Color(0xFFADC6FF)
val DarkOnPrimaryBlue = Color(0xFF002E6A)
val DarkPrimaryContainerBlue = Color(0xFF4D8EFF)
val DarkOnPrimaryContainerBlue = Color(0xFF001C46)
val DarkSecondaryBlue = Color(0xFFB1C6F9)
val DarkOnSecondaryBlue = Color(0xFF182F59)
val DarkSecondaryContainerBlue = Color(0xFF304671)
val DarkOnSecondaryContainerBlue = Color(0xFF9FB5E7)
val DarkTertiaryPeach = Color(0xFFFFB786)
val DarkOnTertiaryPeach = Color(0xFF502400)
val DarkTertiaryContainerPeach = Color(0xFFDF7412)
val DarkOnTertiaryContainerPeach = Color(0xFF351600)

// Backwards-compatible semantic tokens (used across legacy screens)
val DarkPrimary = DarkPrimaryBlue
val DarkOnPrimary = DarkOnPrimaryBlue
val BullishEmerald = ProfitGreen
val BullishEmeraldContainer = ProfitContainerDark
val OnBullishEmerald = OnProfitGreen

val BearishCrimson = LossRed
val BearishCrimsonContainer = LossContainerDark
val OnBearishCrimson = OnLossRed
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)

val GoldAmber = HedgeAmber
val DarkTertiary = DarkTertiaryPeach
val GoldAmberContainer = HedgeContainerDark
val OnGoldAmber = OnHedgeAmber

val DiagnosticCyan = DarkPrimaryBlue
val DarkOnSecondary = DarkOnSecondaryBlue
val DiagnosticCyanContainer = DarkSecondaryContainerBlue

val TextPrimary = Color(0xFFE1E2EC)
val TextSecondary = Color(0xFFC2C6D6)
val TextMuted = Color(0xFF8C909F)
val InverseSurface = Color(0xFFE1E2EC)
val InverseOnSurface = Color(0xFF2E3038)
val InversePrimary = Color(0xFF005AC2)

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
    cardSurface = SurfaceContainerLow, // #191B23
    inputSurface = TerminalSurfaceElevated, // #272A31
    subtleSurface = TerminalSurface, // #1D2027
    hairline = TerminalOutlineSubtle, // #424754 @ 25%
    heroNavyStart = TerminalSurface, // #1D2027
    heroNavyEnd = Color(0xFF232732),
    heroInkPrimary = TextPrimary,
    heroInkSecondary = TextSecondary,
    royalBlue = DarkPrimaryBlue, // #ADC6FF
    royalBlueSoft = DarkSecondaryContainerBlue, // #304671
    softPurple = DarkSecondaryBlue, // #B1C6F9
    softPurpleSoft = DarkSecondaryContainerBlue, // #304671
    emerald = ProfitGreen, // #34D399
    emeraldSoft = ProfitContainerDark, // #064E3B
    amber = HedgeAmber, // #FBBF24
    amberSoft = HedgeContainerDark, // #422006
    coral = LossRed, // #F87171
    coralSoft = LossContainerDark, // #7F1D1D
    paperBlue = DarkPrimaryContainerBlue, // #4D8EFF
    paperBlueSoft = DarkSecondaryContainerBlue, // #304671
    textPrimary = TextPrimary, // #E1E2EC
    textSecondary = TextSecondary, // #C2C6D6
    textMuted = TextMuted, // #8C909F
    cardShadowColor = Color(0x55000000),
    shimmerBase = SurfaceContainerLow,
    shimmerHighlight = TerminalSurfaceElevated,
    chartGrid = Color(0x59424754),
    navBarSurface = TerminalSurface // #1D2027
)
