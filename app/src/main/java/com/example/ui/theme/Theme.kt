package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class GrowzerExtendedColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentSecondary: Color,
    val warning: Color,
    val danger: Color,
    val incognitoBg: Color,
    val incognitoSurface: Color,
    val incognitoBorder: Color,
    val incognitoAccent: Color
)

val LocalGrowzerColors = staticCompositionLocalOf {
    GrowzerExtendedColors(
        isDark = true,
        bg = GrowzerBgDark,
        surface = GrowzerSurfaceDark,
        surfaceSecondary = GrowzerSurfaceSecondaryDark,
        border = GrowzerBorderDark,
        textPrimary = GrowzerTextPrimaryDark,
        textSecondary = GrowzerTextSecondaryDark,
        accent = GrowzerSage,
        accentSecondary = GrowzerTeal,
        warning = GrowzerWarning,
        danger = GrowzerDanger,
        incognitoBg = GrowzerIncognitoBg,
        incognitoSurface = GrowzerIncognitoSurface,
        incognitoBorder = GrowzerIncognitoBorder,
        incognitoAccent = GrowzerIncognitoAccent
    )
}

val GrowzerShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun GrowzerTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPreset: AccentPreset = AccentPreset.SAGE,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val extendedColors = if (isDark) {
        GrowzerExtendedColors(
            isDark = true,
            bg = GrowzerBgDark,
            surface = GrowzerSurfaceDark,
            surfaceSecondary = GrowzerSurfaceSecondaryDark,
            border = GrowzerBorderDark,
            textPrimary = GrowzerTextPrimaryDark,
            textSecondary = GrowzerTextSecondaryDark,
            accent = accentPreset.primary,
            accentSecondary = accentPreset.secondary,
            warning = GrowzerWarning,
            danger = GrowzerDanger,
            incognitoBg = GrowzerIncognitoBg,
            incognitoSurface = GrowzerIncognitoSurface,
            incognitoBorder = GrowzerIncognitoBorder,
            incognitoAccent = GrowzerIncognitoAccent
        )
    } else {
        GrowzerExtendedColors(
            isDark = false,
            bg = GrowzerBgLight,
            surface = GrowzerSurfaceLight,
            surfaceSecondary = GrowzerSurfaceSecondaryLight,
            border = GrowzerBorderLight,
            textPrimary = GrowzerTextPrimaryLight,
            textSecondary = GrowzerTextSecondaryLight,
            accent = accentPreset.primary,
            accentSecondary = accentPreset.secondary,
            warning = Color(0xFFB77B20),
            danger = Color(0xFFC8434D),
            incognitoBg = GrowzerIncognitoBg,
            incognitoSurface = GrowzerIncognitoSurface,
            incognitoBorder = GrowzerIncognitoBorder,
            incognitoAccent = GrowzerIncognitoAccent
        )
    }

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = accentPreset.primary,
            onPrimary = Color(0xFF0A140B),
            primaryContainer = accentPreset.primary.copy(alpha = 0.16f),
            onPrimaryContainer = accentPreset.primary,
            secondary = accentPreset.secondary,
            onSecondary = Color(0xFF071412),
            background = GrowzerBgDark,
            onBackground = GrowzerTextPrimaryDark,
            surface = GrowzerSurfaceDark,
            onSurface = GrowzerTextPrimaryDark,
            surfaceVariant = GrowzerSurfaceSecondaryDark,
            onSurfaceVariant = GrowzerTextSecondaryDark,
            outline = GrowzerBorderDark,
            outlineVariant = GrowzerBorderDark.copy(alpha = 0.6f),
            error = GrowzerDanger,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = accentPreset.primary,
            onPrimary = Color(0xFF0A140B),
            primaryContainer = accentPreset.primary.copy(alpha = 0.18f),
            onPrimaryContainer = Color(0xFF1A3A1E),
            secondary = accentPreset.secondary,
            onSecondary = Color.White,
            background = GrowzerBgLight,
            onBackground = GrowzerTextPrimaryLight,
            surface = GrowzerSurfaceLight,
            onSurface = GrowzerTextPrimaryLight,
            surfaceVariant = GrowzerSurfaceSecondaryLight,
            onSurfaceVariant = GrowzerTextSecondaryLight,
            outline = GrowzerBorderLight,
            outlineVariant = GrowzerBorderLight.copy(alpha = 0.7f),
            error = Color(0xFFC8434D),
            onError = Color.White
        )
    }

    CompositionLocalProvider(LocalGrowzerColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = GrowzerTypography,
            shapes = GrowzerShapes,
            content = content
        )
    }
}

object GrowzerThemeTokens {
    val colors: GrowzerExtendedColors
        @Composable
        get() = LocalGrowzerColors.current
}
