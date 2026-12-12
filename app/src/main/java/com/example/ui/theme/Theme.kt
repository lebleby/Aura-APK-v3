package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.AuraThemeType

/**
 * Material 3 ColorScheme dışındaki tema bazlı özel vurguları (favori kalp rengi, gradyan) sağlar.
 */
data class AuraThemeExtras(
    val themeType: AuraThemeType = AuraThemeType.AURORA,
    val favoriteHeartColor: Color = Color(0xFFFF6B9D),
    val accentGradient: List<Color> = listOf(Color(0xFF00D9C0), Color(0xFFB388FF))
)

val LocalAuraThemeExtras = staticCompositionLocalOf { AuraThemeExtras() }

/**
 * Verilen AuraPaletteSpec paletini Material 3 ColorScheme nesnesine dönüştürür.
 */
private fun buildColorScheme(spec: AuraPaletteSpec): ColorScheme {
    val scLow = if (spec.isDark) {
        spec.surface.copy(alpha = 0.85f)
    } else {
        Color(0xFFFAFAFC)
    }
    val scHigh = spec.surfaceVariant
    val scHighest = if (spec.isDark) {
        Color(
            red = (spec.surfaceVariant.red + 0.04f).coerceAtMost(1f),
            green = (spec.surfaceVariant.green + 0.04f).coerceAtMost(1f),
            blue = (spec.surfaceVariant.blue + 0.05f).coerceAtMost(1f)
        )
    } else {
        Color(0xFFE2E2E7)
    }

    return if (spec.isDark) {
        darkColorScheme(
            primary = spec.accentPrimary,
            onPrimary = spec.onAccentPrimary,
            primaryContainer = spec.primaryContainer,
            onPrimaryContainer = spec.onPrimaryContainer,
            secondary = spec.accentSecondary,
            onSecondary = spec.onAccentSecondary,
            secondaryContainer = spec.secondaryContainer,
            onSecondaryContainer = spec.onSecondaryContainer,
            background = spec.background,
            onBackground = spec.text,
            surface = spec.surface,
            onSurface = spec.text,
            surfaceVariant = spec.surfaceVariant,
            onSurfaceVariant = spec.textMuted,
            surfaceContainerLowest = spec.background,
            surfaceContainerLow = scLow,
            surfaceContainer = spec.surface,
            surfaceContainerHigh = scHigh,
            surfaceContainerHighest = scHighest,
            outline = spec.outline,
            outlineVariant = spec.outlineVariant,
            error = AuraDarkError
        )
    } else {
        lightColorScheme(
            primary = spec.accentPrimary,
            onPrimary = spec.onAccentPrimary,
            primaryContainer = spec.primaryContainer,
            onPrimaryContainer = spec.onPrimaryContainer,
            secondary = spec.accentSecondary,
            onSecondary = spec.onAccentSecondary,
            secondaryContainer = spec.secondaryContainer,
            onSecondaryContainer = spec.onSecondaryContainer,
            background = spec.background,
            onBackground = spec.text,
            surface = spec.surface,
            onSurface = spec.text,
            surfaceVariant = spec.surfaceVariant,
            onSurfaceVariant = spec.textMuted,
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = scLow,
            surfaceContainer = spec.surface,
            surfaceContainerHigh = scHigh,
            surfaceContainerHighest = scHighest,
            outline = spec.outline,
            outlineVariant = spec.outlineVariant,
            error = AuraLightError
        )
    }
}

val AuraShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/**
 * Tema değişikliklerinde tüm Material 3 renklerini akıcı biçimde animasyonlar.
 */
@Composable
private fun animatedColorScheme(target: ColorScheme): ColorScheme {
    val spec = tween<Color>(durationMillis = 360)
    val primary by animateColorAsState(target.primary, spec, label = "primary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "onPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, spec, label = "secondary")
    val onSecondary by animateColorAsState(target.onSecondary, spec, label = "onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "onSecondaryContainer")
    val background by animateColorAsState(target.background, spec, label = "background")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "onBackground")
    val surface by animateColorAsState(target.surface, spec, label = "surface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "onSurfaceVariant")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "scLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "scLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "sc")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "scHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "scHighest")
    val outline by animateColorAsState(target.outline, spec, label = "outline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "outlineVariant")
    val error by animateColorAsState(target.error, spec, label = "error")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        outline = outline,
        outlineVariant = outlineVariant,
        error = error
    )
}

/**
 * Aura uygulamasının 6 temalı Material 3 temasını uygular ve tema geçişlerini animasyonlar.
 */
@Composable
fun AuraTheme(
    selectedTheme: AuraThemeType = AuraThemeType.AURORA,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val effectiveTheme = if (!darkTheme && selectedTheme != AuraThemeType.LIGHT) {
        AuraThemeType.LIGHT
    } else {
        selectedTheme
    }
    val palette = paletteForTheme(effectiveTheme)
    val animatedScheme = animatedColorScheme(buildColorScheme(palette))
    val heartColor by animateColorAsState(
        targetValue = palette.favoriteHeartColor,
        animationSpec = tween(360),
        label = "favoriteHeartColor"
    )
    val extras = AuraThemeExtras(
        themeType = effectiveTheme,
        favoriteHeartColor = heartColor,
        accentGradient = listOf(palette.accentPrimary, palette.accentSecondary)
    )

    CompositionLocalProvider(LocalAuraThemeExtras provides extras) {
        MaterialTheme(
            colorScheme = animatedScheme,
            typography = AuraTypography,
            shapes = AuraShapes,
            content = content
        )
    }
}
