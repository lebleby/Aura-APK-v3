package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.data.AuraThemeType

/**
 * Her Aura temasının görsel önizleme ve Material 3 renk paletini tanımlar.
 */
data class AuraPaletteSpec(
    val type: AuraThemeType,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val text: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val onAccentPrimary: Color,
    val accentSecondary: Color,
    val onAccentSecondary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val outline: Color,
    val outlineVariant: Color,
    val isDark: Boolean,
    val favoriteHeartColor: Color = Color(0xFFE53935)
)

// 1. Aurora (VARSAYILAN): #0A0A12 bg, #181A28 surface, #F0F0F5 text, #00D9C0 -> #B388FF gradient, #FF6B9D kalp
val AuroraPalette = AuraPaletteSpec(
    type = AuraThemeType.AURORA,
    background = Color(0xFF0A0A12),
    surface = Color(0xFF181A28),
    surfaceVariant = Color(0xFF23263A),
    text = Color(0xFFF0F0F5),
    textMuted = Color(0xFFA8ACBD),
    accentPrimary = Color(0xFF00D9C0),
    onAccentPrimary = Color(0xFF021F1C),
    accentSecondary = Color(0xFFB388FF),
    onAccentSecondary = Color(0xFF1B0938),
    primaryContainer = Color(0xFF0C3836),
    onPrimaryContainer = Color(0xFFA6FFF3),
    secondaryContainer = Color(0xFF2B1D47),
    onSecondaryContainer = Color(0xFFE5D4FF),
    outline = Color(0xFF343852),
    outlineVariant = Color(0xFF272A3E),
    isDark = true,
    favoriteHeartColor = Color(0xFFFF6B9D)
)

// 2. Karanlık (Obsidian): #0A0A0A bg, #1E1E1E surface, #F5F5F5 text, #8E8E93 accent
val DarkPalette = AuraPaletteSpec(
    type = AuraThemeType.DARK,
    background = Color(0xFF0A0A0A),
    surface = Color(0xFF1E1E1E),
    surfaceVariant = Color(0xFF2A2A2D),
    text = Color(0xFFF5F5F5),
    textMuted = Color(0xFFA6A6B0),
    accentPrimary = Color(0xFF8E8E93),
    onAccentPrimary = Color(0xFF0B0B0D),
    accentSecondary = Color(0xFFB0B0B6),
    onAccentSecondary = Color(0xFF111114),
    primaryContainer = Color(0xFF2C2C30),
    onPrimaryContainer = Color(0xFFF0F0F4),
    secondaryContainer = Color(0xFF26262A),
    onSecondaryContainer = Color(0xFFE0E0E6),
    outline = Color(0xFF3A3A40),
    outlineVariant = Color(0xFF27272C),
    isDark = true
)

// 3. Aydınlık: #FFFFFF bg, #F5F5F5 surface, #1A1A1A text, #8E8E93 accent
val LightPalette = AuraPaletteSpec(
    type = AuraThemeType.LIGHT,
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFFEBEBEE),
    text = Color(0xFF1A1A1A),
    textMuted = Color(0xFF61616A),
    accentPrimary = Color(0xFF6E6E73),
    onAccentPrimary = Color(0xFFFFFFFF),
    accentSecondary = Color(0xFF8E8E93),
    onAccentSecondary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE4E4E9),
    onPrimaryContainer = Color(0xFF1A1A1D),
    secondaryContainer = Color(0xFFECECF0),
    onSecondaryContainer = Color(0xFF222226),
    outline = Color(0xFFD0D0D6),
    outlineVariant = Color(0xFFE2E2E7),
    isDark = false
)

// 4. Zümrüt (Emerald): #0A1410 bg, #14201A surface, #E8F5E9 text, #00E676 accent
val EmeraldPalette = AuraPaletteSpec(
    type = AuraThemeType.EMERALD,
    background = Color(0xFF0A1410),
    surface = Color(0xFF14201A),
    surfaceVariant = Color(0xFF1E2E26),
    text = Color(0xFFE8F5E9),
    textMuted = Color(0xFF9BBCA4),
    accentPrimary = Color(0xFF00E676),
    onAccentPrimary = Color(0xFF022112),
    accentSecondary = Color(0xFF69F0AE),
    onAccentSecondary = Color(0xFF032314),
    primaryContainer = Color(0xFF0E3924),
    onPrimaryContainer = Color(0xFFB9F6CA),
    secondaryContainer = Color(0xFF163526),
    onSecondaryContainer = Color(0xFFD0FBE0),
    outline = Color(0xFF2A4235),
    outlineVariant = Color(0xFF1E3227),
    isDark = true
)

// 5. Turkuaz (Turquoise): #0A1214 bg, #141E20 surface, #E0F7F5 text, #00D9C0 accent
val TurquoisePalette = AuraPaletteSpec(
    type = AuraThemeType.TURQUOISE,
    background = Color(0xFF0A1214),
    surface = Color(0xFF141E20),
    surfaceVariant = Color(0xFF1D2B2E),
    text = Color(0xFFE0F7F5),
    textMuted = Color(0xFF96B8B6),
    accentPrimary = Color(0xFF00D9C0),
    onAccentPrimary = Color(0xFF02201D),
    accentSecondary = Color(0xFF4DD0E1),
    onAccentSecondary = Color(0xFF021E22),
    primaryContainer = Color(0xFF0B3734),
    onPrimaryContainer = Color(0xFFA7FFEB),
    secondaryContainer = Color(0xFF12323A),
    onSecondaryContainer = Color(0xFFC2F5FC),
    outline = Color(0xFF294145),
    outlineVariant = Color(0xFF1D3033),
    isDark = true
)

// 6. Gece Zarafeti (Night Elegance): #120A1A bg, #1E1428 surface, #F3E5F5 text, #B388FF accent
val NightElegancePalette = AuraPaletteSpec(
    type = AuraThemeType.NIGHT_ELEGANCE,
    background = Color(0xFF120A1A),
    surface = Color(0xFF1E1428),
    surfaceVariant = Color(0xFF2B1D38),
    text = Color(0xFFF3E5F5),
    textMuted = Color(0xFFB69EC4),
    accentPrimary = Color(0xFFB388FF),
    onAccentPrimary = Color(0xFF1C083B),
    accentSecondary = Color(0xFFEA80FC),
    onAccentSecondary = Color(0xFF2D0438),
    primaryContainer = Color(0xFF331D54),
    onPrimaryContainer = Color(0xFFEDE0FF),
    secondaryContainer = Color(0xFF3D1A4C),
    onSecondaryContainer = Color(0xFFF9D8FF),
    outline = Color(0xFF453159),
    outlineVariant = Color(0xFF322242),
    isDark = true
)

// 7. Yaldız (Luxury Gold): #0A0806 bg, #1A1410 surface, #F5F0E8 text, #D4A857 -> #F0C674 altın vurgu, #E8B84B kalp
val LuxuryGoldPalette = AuraPaletteSpec(
    type = AuraThemeType.LUXURY_GOLD,
    background = Color(0xFF0A0806),
    surface = Color(0xFF1A1410),
    surfaceVariant = Color(0xFF261E18),
    text = Color(0xFFF5F0E8),
    textMuted = Color(0xFFA89880),
    accentPrimary = Color(0xFFD4A857),
    onAccentPrimary = Color(0xFF1C1304),
    accentSecondary = Color(0xFFF0C674),
    onAccentSecondary = Color(0xFF1C1304),
    primaryContainer = Color(0xFF332612),
    onPrimaryContainer = Color(0xFFFFE5AE),
    secondaryContainer = Color(0xFF2B2114),
    onSecondaryContainer = Color(0xFFF6DFB0),
    outline = Color(0xFF4A3B28),
    outlineVariant = Color(0xFF30261A),
    isDark = true,
    favoriteHeartColor = Color(0xFFE8B84B)
)

val AuraAllPalettes = listOf(
    AuroraPalette,
    DarkPalette,
    LightPalette,
    EmeraldPalette,
    TurquoisePalette,
    NightElegancePalette,
    LuxuryGoldPalette
)

/**
 * Verilen tema türüne ait renk paleti tanımını döndürür.
 */
fun paletteForTheme(type: AuraThemeType): AuraPaletteSpec = when (type) {
    AuraThemeType.AURORA -> AuroraPalette
    AuraThemeType.DARK -> DarkPalette
    AuraThemeType.LIGHT -> LightPalette
    AuraThemeType.EMERALD -> EmeraldPalette
    AuraThemeType.TURQUOISE -> TurquoisePalette
    AuraThemeType.NIGHT_ELEGANCE -> NightElegancePalette
    AuraThemeType.LUXURY_GOLD -> LuxuryGoldPalette
}

val AuraDarkError = Color(0xFFFF5B6E)
val AuraLightError = Color(0xFFC62839)
