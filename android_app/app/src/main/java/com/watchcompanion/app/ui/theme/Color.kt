@file:Suppress("MatchingDeclarationName")

package com.watchcompanion.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Semantic color palette with 1:1 visual parity against `web_dashboard/frontend/src/index.css`.
 * Material You wallpaper tinting (`dynamicColor`) is intentionally disabled so health metric
 * colors remain consistent between desktop and Android.
 */
@Immutable
data class WatchColors(
    val isDark: Boolean,
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgElevated: Color,
    val borderSubtle: Color,
    val borderFocus: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val metricEnergy: Color,
    val metricHr: Color,
    val metricHrv: Color,
    val metricSteps: Color,
    val metricSpo2: Color,
    val metricSpo2Dip: Color,
    val sleepDeep: Color,
    val sleepRem: Color,
    val sleepLight: Color,
    val sleepAwake: Color,
    val sleepNap: Color,
    val stressRelaxed: Color,
    val stressNormal: Color,
    val stressMedium: Color,
    val stressHigh: Color
)

val DarkWatchColors = WatchColors(
    isDark = true,
    bgCanvas = Color(0xFF090C12),
    bgSurface = Color(0xFF111622),
    bgElevated = Color(0xFF182032),
    borderSubtle = Color(0x14FFFFFF),
    borderFocus = Color(0x7338BDF8),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),
    metricEnergy = Color(0xFF38BDF8),
    metricHr = Color(0xFFFB7185),
    metricHrv = Color(0xFF34D399),
    metricSteps = Color(0xFFFBBF24),
    metricSpo2 = Color(0xFF818CF8),
    metricSpo2Dip = Color(0xFFF43F5E),
    sleepDeep = Color(0xFF3B82F6),
    sleepRem = Color(0xFFA855F7),
    sleepLight = Color(0xFF60A5FA),
    sleepAwake = Color(0xFFF97316),
    sleepNap = Color(0xFF2DD4BF),
    stressRelaxed = Color(0xFF2DD4BF),
    stressNormal = Color(0xFF60A5FA),
    stressMedium = Color(0xFFFBBF24),
    stressHigh = Color(0xFFF43F5E)
)

val LightWatchColors = WatchColors(
    isDark = false,
    bgCanvas = Color(0xFFF8FAFC),
    bgSurface = Color(0xFFFFFFFF),
    bgElevated = Color(0xFFF1F5F9),
    borderSubtle = Color(0x1A0F172A),
    borderFocus = Color(0x730284C7),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF64748B),
    metricEnergy = Color(0xFF0284C7),
    metricHr = Color(0xFFE11D48),
    metricHrv = Color(0xFF059669),
    metricSteps = Color(0xFFB45309),
    metricSpo2 = Color(0xFF4F46E5),
    metricSpo2Dip = Color(0xFFF43F5E),
    sleepDeep = Color(0xFF3B82F6),
    sleepRem = Color(0xFFA855F7),
    sleepLight = Color(0xFF60A5FA),
    sleepAwake = Color(0xFFF97316),
    sleepNap = Color(0xFF2DD4BF),
    stressRelaxed = Color(0xFF0F766E),
    stressNormal = Color(0xFF2563EB),
    stressMedium = Color(0xFFB45309),
    stressHigh = Color(0xFFE11D48)
)
