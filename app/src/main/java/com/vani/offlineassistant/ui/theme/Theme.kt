package com.vani.offlineassistant.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class VaniExtendedColors(
    val border: Color,
    val surfaceMuted: Color,
    val accentSoft: Color,
    val okGreen: Color,
    val okGreenSoft: Color,
    val warnAmber: Color,
    val warnAmberSoft: Color
)

val LocalVaniColors = staticCompositionLocalOf {
    VaniExtendedColors(
        border = PaperBorder,
        surfaceMuted = PaperSurfaceMuted,
        accentSoft = SignalVermilionSoft,
        okGreen = ForestOffline,
        okGreenSoft = ForestOfflineSoft,
        warnAmber = AmberWarn,
        warnAmberSoft = AmberWarnSoft
    )
}

private val LightColorScheme = lightColorScheme(
    primary = SignalVermilion,
    onPrimary = Color.White,
    secondary = InkPrimary,
    onSecondary = Color.White,
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceMuted,
    onSurfaceVariant = InkSecondary,
    outline = PaperBorder
)

private val DarkColorScheme = darkColorScheme(
    primary = SignalVermilionDark,
    onPrimary = Color.White,
    secondary = BonePrimary,
    onSecondary = CharcoalBackground,
    background = CharcoalBackground,
    onBackground = BonePrimary,
    surface = CharcoalSurface,
    onSurface = BonePrimary,
    surfaceVariant = CharcoalSurfaceMuted,
    onSurfaceVariant = BoneSecondary,
    outline = CharcoalBorder
)

@Composable
fun VaniTheme(
    themeMode: Int = 1,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }

    val extended = if (useDark) {
        VaniExtendedColors(
            border = CharcoalBorder,
            surfaceMuted = CharcoalSurfaceMuted,
            accentSoft = SignalVermilionDarkSoft,
            okGreen = ForestDark,
            okGreenSoft = ForestDarkSoft,
            warnAmber = Color(0xFFE09F3E),
            warnAmberSoft = Color(0xFF2D2415)
        )
    } else {
        VaniExtendedColors(
            border = PaperBorder,
            surfaceMuted = PaperSurfaceMuted,
            accentSoft = SignalVermilionSoft,
            okGreen = ForestOffline,
            okGreenSoft = ForestOfflineSoft,
            warnAmber = AmberWarn,
            warnAmberSoft = AmberWarnSoft
        )
    }

    CompositionLocalProvider(LocalVaniColors provides extended) {
        MaterialTheme(
            colorScheme = if (useDark) DarkColorScheme else LightColorScheme,
            typography = VaniTypography,
            content = content
        )
    }
}
