package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import java.util.Locale
import kotlin.math.roundToInt

data class DoubleProgressionHint(
    val workingSetsCount: Int,
    val targetRepsMax: Int,
    val suggestedIncrementDisplay: String,
    val unitSuffix: String
)

data class LastTimeProgressionSummary(
    val sets: List<WorkoutSetEntity>,
    val formattedSummary: String,
    val progressionHint: DoubleProgressionHint?
)

/**
 * Pure-Kotlin strength volume, `Last time` summary, and double-progression hint calculations.
 */
object StrengthProgressionHelper {
    private const val KG_INCREMENT = 2.5
    private const val LB_INCREMENT = 5.0
    private const val HUNDREDTH = 100.0
    private const val SECONDS_PER_MINUTE = 60

    fun computeSetVolumeKg(weightKg: Double, reps: Int?, weightBasis: String): Double {
        val validInputs = reps != null && reps > 0 && weightKg > 0.0
        if (!validInputs || weightBasis == WeightBasis.BODYWEIGHT.wireValue) {
            return 0.0
        }
        val multiplier = if (weightBasis == WeightBasis.PER_HAND.wireValue) 2.0 else 1.0
        return ((weightKg * multiplier * reps) * HUNDREDTH).roundToInt() / HUNDREDTH
    }

    fun computeTotalVolumeKg(sets: List<WorkoutSetEntity>, weightBasis: String, completedOnly: Boolean = true): Double {
        val total = sets
            .asSequence()
            .filter { it.deletedUtc == null }
            .filter { !completedOnly || it.completedTsUtc != null }
            .sumOf { computeSetVolumeKg(it.weightKg, it.reps, weightBasis) }
        return (total * HUNDREDTH).roundToInt() / HUNDREDTH
    }

    fun buildLastTimeSummary(
        completedSessions: List<WorkoutSessionEntity>,
        exerciseSets: List<WorkoutSetEntity>,
        currentSessionUuid: String,
        weightBasis: String,
        unitSystem: String,
        targetSets: Int?,
        targetRepsMax: Int?
    ): LastTimeProgressionSummary? {
        val setsBySession = exerciseSets
            .asSequence()
            .filter { it.deletedUtc == null && it.sessionClientUuid != currentSessionUuid }
            .groupBy { it.sessionClientUuid }

        val lastSession = completedSessions
            .asSequence()
            .filter { it.endTsUtc != null && it.deletedUtc == null && it.clientUuid != currentSessionUuid }
            .sortedByDescending { it.startTsUtc }
            .firstOrNull { session -> !setsBySession[session.clientUuid].isNullOrEmpty() }
            ?: return null

        val lastSets = setsBySession[lastSession.clientUuid].orEmpty()
            .sortedBy { it.setNumber }
        if (lastSets.isEmpty()) return null

        val formatted = formatLastTimeSummary(lastSets, weightBasis, unitSystem)
        val hint = computeDoubleProgressionHint(
            previousSets = lastSets,
            targetSets = targetSets,
            targetRepsMax = targetRepsMax,
            unitSystem = unitSystem
        )
        return LastTimeProgressionSummary(
            sets = lastSets,
            formattedSummary = formatted,
            progressionHint = hint
        )
    }

    fun formatLastTimeSummary(sets: List<WorkoutSetEntity>, weightBasis: String, unitSystem: String): String {
        val workingOrAll = sets.filter { it.setType == "working" }.ifEmpty { sets }
        val isTimed = workingOrAll.all { it.reps == null && (it.durationSec ?: 0) > 0 }
        val unitSuffix = WorkoutUnitConverter.weightUnitSuffix(unitSystem)

        val weightLabel = if (weightBasis == WeightBasis.BODYWEIGHT.wireValue &&
            workingOrAll.all { it.weightKg <= 0.0 }
        ) {
            "BW"
        } else {
            val maxWeightKg = workingOrAll.maxOfOrNull { it.weightKg } ?: 0.0
            val displayWeight = WorkoutUnitConverter.kgToDisplay(maxWeightKg, unitSystem)
            val formattedNum = formatDecimal(displayWeight)
            if (weightBasis == WeightBasis.PER_HAND.wireValue) {
                "$formattedNum $unitSuffix/hand"
            } else {
                "$formattedNum $unitSuffix"
            }
        }

        val performanceText = if (isTimed) {
            workingOrAll.joinToString(" / ") { formatDurationMmSs(it.durationSec ?: 0) }
        } else {
            val repList = workingOrAll.joinToString(" / ") { (it.reps ?: 0).toString() }
            "$repList reps"
        }

        return "$weightLabel · $performanceText"
    }

    fun computeDoubleProgressionHint(
        previousSets: List<WorkoutSetEntity>,
        targetSets: Int?,
        targetRepsMax: Int?,
        unitSystem: String
    ): DoubleProgressionHint? {
        val workingSets = previousSets.filter { it.deletedUtc == null && it.setType == "working" }
        val eligible = targetRepsMax != null &&
            targetRepsMax > 0 &&
            workingSets.isNotEmpty() &&
            (targetSets == null || workingSets.size >= targetSets)
        if (!eligible || !workingSets.all { (it.reps ?: 0) >= targetRepsMax }) return null

        val isImperial = unitSystem.equals("imperial", ignoreCase = true)
        val increment = if (isImperial) LB_INCREMENT else KG_INCREMENT
        val unitSuffix = WorkoutUnitConverter.weightUnitSuffix(unitSystem)
        return DoubleProgressionHint(
            workingSetsCount = workingSets.size,
            targetRepsMax = targetRepsMax,
            suggestedIncrementDisplay = formatDecimal(increment),
            unitSuffix = unitSuffix
        )
    }

    fun formatDurationMmSs(totalSec: Int): String {
        val safe = totalSec.coerceAtLeast(0)
        val mins = safe / SECONDS_PER_MINUTE
        val secs = safe % SECONDS_PER_MINUTE
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }

    fun formatDecimal(value: Double): String {
        val rounded = (value * HUNDREDTH).roundToInt() / HUNDREDTH
        return if (rounded % 1.0 == 0.0) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }
}
