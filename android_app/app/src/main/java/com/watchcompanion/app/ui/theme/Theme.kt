package com.watchcompanion.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

fun resolveDarkTheme(themeMode: ThemeMode, systemInDarkTheme: Boolean): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> systemInDarkTheme
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

fun resolveWatchColors(isDark: Boolean): WatchColors = if (isDark) DarkWatchColors else LightWatchColors

val LocalWatchColors = staticCompositionLocalOf { DarkWatchColors }

object WatchTheme {
    const val DYNAMIC_COLOR_ENABLED: Boolean = false

    val colors: WatchColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWatchColors.current
}

private fun WatchColors.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = metricEnergy,
        onPrimary = bgCanvas,
        primaryContainer = bgElevated,
        onPrimaryContainer = textPrimary,
        secondary = metricHrv,
        onSecondary = bgCanvas,
        secondaryContainer = bgElevated,
        onSecondaryContainer = textPrimary,
        tertiary = metricSpo2,
        onTertiary = bgCanvas,
        background = bgCanvas,
        onBackground = textPrimary,
        surface = bgSurface,
        onSurface = textPrimary,
        surfaceVariant = bgElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = bgCanvas,
        surfaceContainerLow = bgSurface,
        surfaceContainer = bgSurface,
        surfaceContainerHigh = bgElevated,
        surfaceContainerHighest = bgElevated,
        outline = borderSubtle,
        outlineVariant = borderSubtle,
        error = metricSpo2Dip,
        onError = Color.White
    )
} else {
    lightColorScheme(
        primary = metricEnergy,
        onPrimary = Color.White,
        primaryContainer = bgElevated,
        onPrimaryContainer = textPrimary,
        secondary = metricHrv,
        onSecondary = Color.White,
        secondaryContainer = bgElevated,
        onSecondaryContainer = textPrimary,
        tertiary = metricSpo2,
        onTertiary = Color.White,
        background = bgCanvas,
        onBackground = textPrimary,
        surface = bgSurface,
        onSurface = textPrimary,
        surfaceVariant = bgElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = bgCanvas,
        surfaceContainerLow = bgSurface,
        surfaceContainer = bgSurface,
        surfaceContainerHigh = bgElevated,
        surfaceContainerHighest = bgElevated,
        outline = borderSubtle,
        outlineVariant = borderSubtle,
        error = metricHr,
        onError = Color.White
    )
}

@Composable
fun WatchTheme(themeMode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val isDark = resolveDarkTheme(
        themeMode = themeMode,
        systemInDarkTheme = isSystemInDarkTheme()
    )
    val watchColors = resolveWatchColors(isDark)
    val colorScheme = watchColors.toMaterialColorScheme()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !isDark
            insetsController.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(LocalWatchColors provides watchColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WatchTypography,
            content = content
        )
    }
}
