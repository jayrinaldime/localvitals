package com.watchcompanion.app.domain

import java.time.Year
import kotlin.math.roundToInt

/**
 * Pure-Kotlin Tanaka max HR and 5-zone HR calculator.
 * Mirrors `core/src/core/queries/workouts.py` (`compute_tanaka_max_hr` & `compute_hr_zone`).
 */
object HrZoneCalculator {
    private const val FALLBACK_MAX_HR = 190
    private const val MIN_AGE = 10
    private const val MAX_AGE = 110
    private const val MIN_MAX_HR = 120
    private const val MAX_MAX_HR = 220
    private const val TANAKA_INTERCEPT = 208.0
    private const val TANAKA_SLOPE = 0.7

    private const val ZONE_1_UPPER_PCT = 0.60
    private const val ZONE_2_UPPER_PCT = 0.70
    private const val ZONE_3_UPPER_PCT = 0.80
    private const val ZONE_4_UPPER_PCT = 0.90

    fun computeMaxHr(birthYear: Int?, referenceYear: Int = Year.now().value): Int {
        if (birthYear == null) return FALLBACK_MAX_HR
        val age = referenceYear - birthYear
        if (age < MIN_AGE || age > MAX_AGE) return FALLBACK_MAX_HR
        return (TANAKA_INTERCEPT - TANAKA_SLOPE * age).roundToInt().coerceIn(MIN_MAX_HR, MAX_MAX_HR)
    }

    fun computeZone(bpm: Int, maxHr: Int): Int {
        if (maxHr <= 0 || bpm <= 0) return 1
        val pct = bpm.toDouble() / maxHr.toDouble()
        return when {
            pct < ZONE_1_UPPER_PCT -> 1
            pct < ZONE_2_UPPER_PCT -> 2
            pct < ZONE_3_UPPER_PCT -> 3
            pct < ZONE_4_UPPER_PCT -> 4
            else -> 5
        }
    }

    fun zoneRangeBpm(zone: Int, maxHr: Int): IntRange {
        val safeMax = maxHr.coerceAtLeast(MIN_MAX_HR)
        return when (zone.coerceIn(1, 5)) {
            1 -> 0 until (safeMax * ZONE_1_UPPER_PCT).roundToInt()
            2 -> (safeMax * ZONE_1_UPPER_PCT).roundToInt() until (safeMax * ZONE_2_UPPER_PCT).roundToInt()
            3 -> (safeMax * ZONE_2_UPPER_PCT).roundToInt() until (safeMax * ZONE_3_UPPER_PCT).roundToInt()
            4 -> (safeMax * ZONE_3_UPPER_PCT).roundToInt() until (safeMax * ZONE_4_UPPER_PCT).roundToInt()
            else -> (safeMax * ZONE_4_UPPER_PCT).roundToInt()..safeMax
        }
    }
}
