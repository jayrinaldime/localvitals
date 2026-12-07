package com.watchcompanion.app.domain

import java.net.URI
import kotlin.math.roundToInt

enum class WorkoutType(val wireValue: String) {
    STRENGTH("strength"),
    CARDIO("cardio"),
    MIXED("mixed");

    companion object {
        fun fromWire(value: String?): WorkoutType =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: STRENGTH
    }
}

enum class WorkoutGoal(val wireValue: String) {
    STRENGTH("strength"),
    HYPERTROPHY("hypertrophy"),
    FAT_LOSS("fat_loss"),
    ENDURANCE("endurance"),
    GENERAL_FITNESS("general_fitness");

    companion object {
        fun fromWire(value: String?): WorkoutGoal =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: GENERAL_FITNESS
    }
}

enum class WeightBasis(val wireValue: String) {
    TOTAL("total"),
    PER_HAND("per_hand"),
    BODYWEIGHT("bodyweight");

    companion object {
        fun fromWire(value: String?): WeightBasis =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: TOTAL
    }
}

enum class EquipmentType(val wireValue: String) {
    MACHINE("machine"),
    CABLE("cable"),
    DUMBBELL("dumbbell"),
    BARBELL("barbell"),
    BODYWEIGHT("bodyweight"),
    CARDIO("cardio");

    companion object {
        fun fromWire(value: String?): EquipmentType =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: MACHINE
    }
}

enum class MuscleGroup(val wireValue: String) {
    CHEST("chest"),
    BACK("back"),
    SHOULDERS("shoulders"),
    LEGS("legs"),
    ARMS("arms"),
    CORE("core"),
    CARDIO("cardio");

    companion object {
        fun fromWire(value: String?): MuscleGroup =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: CHEST
    }
}

object WorkoutUrlValidator {
    fun normalizeOptionalUrl(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Validates optional exercise demo video URLs: blank/null is valid,
     * otherwise requires `https://` with a non-empty host and no whitespace.
     */
    fun isValidDemoVideoUrl(raw: String?): Boolean {
        val trimmed = normalizeOptionalUrl(raw) ?: return true
        if (trimmed.any { it.isWhitespace() }) return false
        return runCatching {
            val uri = URI(trimmed)
            uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}

object WorkoutUnitConverter {
    private const val LB_PER_KG = 2.20462262
    private const val TENTH = 10.0
    private const val HUNDREDTH = 100.0

    fun kgToDisplay(kg: Double, unitSystem: String): Double = if (unitSystem.equals("imperial", ignoreCase = true)) {
        ((kg * LB_PER_KG) * TENTH).roundToInt() / TENTH
    } else {
        (kg * TENTH).roundToInt() / TENTH
    }

    fun displayToKg(displayValue: Double, unitSystem: String): Double =
        if (unitSystem.equals("imperial", ignoreCase = true)) {
            ((displayValue / LB_PER_KG) * HUNDREDTH).roundToInt() / HUNDREDTH
        } else {
            (displayValue * HUNDREDTH).roundToInt() / HUNDREDTH
        }

    fun weightUnitSuffix(unitSystem: String): String =
        if (unitSystem.equals("imperial", ignoreCase = true)) "lb" else "kg"
}
