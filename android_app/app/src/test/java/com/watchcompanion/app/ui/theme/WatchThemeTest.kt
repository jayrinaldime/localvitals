package com.watchcompanion.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchThemeTest {
    @Test
    fun darkColors_matchWebDashboardIndexCssHexTokens() {
        assertTrue(DarkWatchColors.isDark)
        assertEquals(Color(0xFF090C12), DarkWatchColors.bgCanvas)
        assertEquals(Color(0xFF111622), DarkWatchColors.bgSurface)
        assertEquals(Color(0xFF182032), DarkWatchColors.bgElevated)
        assertEquals(Color(0xFFF1F5F9), DarkWatchColors.textPrimary)
        assertEquals(Color(0xFF94A3B8), DarkWatchColors.textSecondary)
        assertEquals(Color(0xFF64748B), DarkWatchColors.textMuted)
        assertEquals(Color(0xFF38BDF8), DarkWatchColors.metricEnergy)
        assertEquals(Color(0xFFFB7185), DarkWatchColors.metricHr)
        assertEquals(Color(0xFF34D399), DarkWatchColors.metricHrv)
        assertEquals(Color(0xFFFBBF24), DarkWatchColors.metricSteps)
        assertEquals(Color(0xFF818CF8), DarkWatchColors.metricSpo2)
        assertEquals(Color(0xFFF43F5E), DarkWatchColors.metricSpo2Dip)
        assertEquals(Color(0xFF3B82F6), DarkWatchColors.sleepDeep)
        assertEquals(Color(0xFFA855F7), DarkWatchColors.sleepRem)
        assertEquals(Color(0xFF60A5FA), DarkWatchColors.sleepLight)
        assertEquals(Color(0xFFF97316), DarkWatchColors.sleepAwake)
        assertEquals(Color(0xFF2DD4BF), DarkWatchColors.sleepNap)
    }

    @Test
    fun lightColors_matchWebDashboardIndexCssHexTokens() {
        assertFalse(LightWatchColors.isDark)
        assertEquals(Color(0xFFF8FAFC), LightWatchColors.bgCanvas)
        assertEquals(Color(0xFFFFFFFF), LightWatchColors.bgSurface)
        assertEquals(Color(0xFFF1F5F9), LightWatchColors.bgElevated)
        assertEquals(Color(0xFF0F172A), LightWatchColors.textPrimary)
        assertEquals(Color(0xFF475569), LightWatchColors.textSecondary)
        assertEquals(Color(0xFF64748B), LightWatchColors.textMuted)
        assertEquals(Color(0xFF0284C7), LightWatchColors.metricEnergy)
        assertEquals(Color(0xFFE11D48), LightWatchColors.metricHr)
        assertEquals(Color(0xFF059669), LightWatchColors.metricHrv)
        assertEquals(Color(0xFFB45309), LightWatchColors.metricSteps)
        assertEquals(Color(0xFF4F46E5), LightWatchColors.metricSpo2)
        assertEquals(Color(0xFF0F766E), LightWatchColors.stressRelaxed)
        assertEquals(Color(0xFF2563EB), LightWatchColors.stressNormal)
        assertEquals(Color(0xFFB45309), LightWatchColors.stressMedium)
        assertEquals(Color(0xFFE11D48), LightWatchColors.stressHigh)
    }

    @Test
    fun dynamicColor_isIntentionallyDisabled() {
        assertFalse(WatchTheme.DYNAMIC_COLOR_ENABLED)
    }

    @Test
    fun resolveDarkTheme_resolvesSystemLightAndDarkDeterministically() {
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, systemInDarkTheme = true))
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, systemInDarkTheme = false))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemInDarkTheme = true))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemInDarkTheme = false))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemInDarkTheme = false))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemInDarkTheme = true))
    }

    @Test
    fun resolveWatchColors_selectsPaletteForDarkFlag() {
        assertEquals(DarkWatchColors, resolveWatchColors(isDark = true))
        assertEquals(LightWatchColors, resolveWatchColors(isDark = false))
    }
}
