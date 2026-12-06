package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class GoalType(val wireValue: String) {
    FAT_LOSS("fat_loss"),
    LEAN_BULK("lean_bulk"),
    RECOMP("recomp"),
    MAINTENANCE("maintenance"),
    PERFORMANCE("performance");

    companion object {
        fun fromWire(value: String?): GoalType = entries.firstOrNull { it.wireValue == value } ?: MAINTENANCE
    }
}

enum class AlertPolarity {
    ON_TRACK,
    OVER_CUT,
    UNDER_CUT,
    UNDER_BULK,
    OVER_BULK,
    ABOVE_BAND,
    BELOW_BAND,
    NO_GOAL
}

data class DefaultNutritionGoal(
    val goalType: GoalType,
    val targetRateKgPerWeek: Double,
    val targetBodyFatPct: Double?,
    val targetKcal: Double,
    val targetProteinG: Double,
    val targetCarbsG: Double,
    val targetFatG: Double,
    val workoutEatbackPct: Int,
    val waterGoalMl: Int
)

data class RankedFoodItem(
    val item: FoodItemEntity,
    val smartScore: Double,
    val timesLogged: Int,
    val lastLoggedUtc: Long?
)

private data class FoodHistoryStats(
    var count: Int = 0,
    var lastTs: Long = 0L,
    var weeklyMatch: Boolean = false,
    var mealMatch: Boolean = false
)

/**
 * Pure Kotlin nutrition goal, budget, alert polarity, and smart-picker calculator
 * matching `core/src/core/queries/diet.py` 1:1.
 */
object NutritionGoalCalculator {
    private const val KCAL_PER_KG_TISSUE = 7700.0
    private const val DEFAULT_WEIGHT_KG = 70.0
    private const val DEFAULT_HEIGHT_CM = 170.0
    private const val DEFAULT_AGE_YEARS = 30
    private const val MIN_TARGET_KCAL = 1200.0
    private const val SECONDS_PER_DAY = 86400.0

    private val defaultRatesKgPerWeek = mapOf(
        GoalType.FAT_LOSS to -0.5,
        GoalType.LEAN_BULK to 0.25,
        GoalType.RECOMP to 0.0,
        GoalType.MAINTENANCE to 0.0,
        GoalType.PERFORMANCE to 0.15
    )

    fun computeMifflinStJeorBmr(weightKg: Double?, heightCm: Double?, ageYears: Int?, sex: String?): Double {
        val w = if (weightKg != null && weightKg > 0.0) weightKg else DEFAULT_WEIGHT_KG
        val h = if (heightCm != null && heightCm > 0.0) heightCm else DEFAULT_HEIGHT_CM
        val a = if (ageYears != null && ageYears in 10..120) ageYears else DEFAULT_AGE_YEARS
        val sOffset = when (sex?.trim()?.lowercase()) {
            "male", "m" -> 5.0
            "female", "f" -> -161.0
            else -> -78.0
        }
        return 10.0 * w + 6.25 * h - 5.0 * a + sOffset
    }

    fun computeDefaultNutritionGoal(
        weightKg: Double? = null,
        heightCm: Double? = null,
        ageYears: Int? = null,
        sex: String? = null,
        goalType: GoalType = GoalType.MAINTENANCE,
        targetRateKgPerWeek: Double? = null,
        targetBodyFatPct: Double? = null,
        activityMultiplier: Double = 1.45,
        workoutEatbackPct: Int = 0
    ): DefaultNutritionGoal {
        val w = if (weightKg != null && weightKg > 0.0) weightKg else DEFAULT_WEIGHT_KG
        val rate = targetRateKgPerWeek ?: (defaultRatesKgPerWeek[goalType] ?: 0.0)
        val bmr = computeMifflinStJeorBmr(weightKg = w, heightCm = heightCm, ageYears = ageYears, sex = sex)
        val tdee = bmr * activityMultiplier
        val targetKcal = max(MIN_TARGET_KCAL, round(tdee + (rate * KCAL_PER_KG_TISSUE) / 7.0))

        val proteinPerKg = if (goalType == GoalType.FAT_LOSS || goalType == GoalType.RECOMP) 2.0 else 1.8
        val targetProteinG = round(proteinPerKg * w)
        val targetFatG = max(round(0.7 * w), round((0.25 * targetKcal) / 9.0))
        val targetCarbsG = max(0.0, round((targetKcal - targetProteinG * 4.0 - targetFatG * 9.0) / 4.0))
        val waterGoalMl = (round((35.0 * w) / 50.0) * 50.0).toInt().coerceIn(1500, 4500)

        return DefaultNutritionGoal(
            goalType = goalType,
            targetRateKgPerWeek = rate,
            targetBodyFatPct = targetBodyFatPct,
            targetKcal = targetKcal,
            targetProteinG = targetProteinG,
            targetCarbsG = targetCarbsG,
            targetFatG = targetFatG,
            workoutEatbackPct = workoutEatbackPct.coerceIn(0, 100),
            waterGoalMl = waterGoalMl
        )
    }

    fun computeEffectiveTargetKcal(targetKcal: Double, workoutBurnKcal: Double, workoutEatbackPct: Int): Double {
        val pct = workoutEatbackPct.coerceIn(0, 100)
        val raw = targetKcal + max(0.0, workoutBurnKcal) * (pct / 100.0)
        return round(raw * 10.0) / 10.0
    }

    fun evaluateGoalAlert(goalType: GoalType, consumedKcal: Double, effectiveTargetKcal: Double): AlertPolarity {
        if (effectiveTargetKcal <= 0.0) return AlertPolarity.NO_GOAL
        val tolerance = max(100.0, effectiveTargetKcal * 0.08)
        return when (goalType) {
            GoalType.FAT_LOSS -> evaluateFatLossAlert(consumedKcal, effectiveTargetKcal, tolerance)
            GoalType.LEAN_BULK -> evaluateLeanBulkAlert(consumedKcal, effectiveTargetKcal, tolerance)
            GoalType.RECOMP, GoalType.MAINTENANCE, GoalType.PERFORMANCE ->
                evaluateBandAlert(consumedKcal, effectiveTargetKcal, tolerance)
        }
    }

    private fun evaluateFatLossAlert(consumed: Double, target: Double, tolerance: Double): AlertPolarity {
        val underThreshold = max(250.0, target * 0.25)
        return when {
            consumed > target + tolerance -> AlertPolarity.OVER_CUT
            consumed > 0.0 && consumed < target - underThreshold -> AlertPolarity.UNDER_CUT
            else -> AlertPolarity.ON_TRACK
        }
    }

    private fun evaluateLeanBulkAlert(consumed: Double, target: Double, tolerance: Double): AlertPolarity {
        val overThreshold = max(250.0, target * 0.20)
        return when {
            consumed < target - tolerance -> AlertPolarity.UNDER_BULK
            consumed > target + overThreshold -> AlertPolarity.OVER_BULK
            else -> AlertPolarity.ON_TRACK
        }
    }

    private fun evaluateBandAlert(consumed: Double, target: Double, tolerance: Double): AlertPolarity = when {
        consumed > target + tolerance -> AlertPolarity.ABOVE_BAND
        consumed > 0.0 && consumed < target - tolerance -> AlertPolarity.BELOW_BAND
        else -> AlertPolarity.ON_TRACK
    }

    fun smartRankFoodItems(
        items: List<FoodItemEntity>,
        recentEntries: List<MealEntryEntity>,
        mealType: String? = null,
        nowUtc: Long
    ): List<RankedFoodItem> {
        val statsMap = collectFoodStats(recentEntries, mealType, nowUtc)
        return items.asSequence()
            .filter { it.deletedUtc == null }
            .map { scoreFoodItem(it, statsMap[it.clientUuid], nowUtc) }
            .sortedWith(
                compareByDescending<RankedFoodItem> { it.smartScore }
                    .thenByDescending { it.item.isFavorite }
                    .thenByDescending { it.item.updatedUtc }
                    .thenBy { it.item.name.lowercase() }
            )
            .toList()
    }

    private fun collectFoodStats(
        recentEntries: List<MealEntryEntity>,
        mealType: String?,
        nowUtc: Long
    ): Map<String, FoodHistoryStats> {
        val statsMap = HashMap<String, FoodHistoryStats>()
        recentEntries.asSequence()
            .filter { it.deletedUtc == null && it.foodClientUuid != null }
            .forEach { entry ->
                val fid = entry.foodClientUuid ?: return@forEach
                val st = statsMap.getOrPut(fid) { FoodHistoryStats() }
                st.count += 1
                if (entry.loggedTsUtc > st.lastTs) st.lastTs = entry.loggedTsUtc
                val daysAgo = (nowUtc - entry.loggedTsUtc) / SECONDS_PER_DAY
                if (daysAgo in 5.0..9.0) st.weeklyMatch = true
                if (mealType != null && entry.mealType == mealType && daysAgo <= 14.0) st.mealMatch = true
            }
        return statsMap
    }

    private fun scoreFoodItem(item: FoodItemEntity, st: FoodHistoryStats?, nowUtc: Long): RankedFoodItem {
        val count = st?.count ?: 0
        val lastTs = st?.lastTs?.takeIf { it > 0L }
        val daysSince = if (lastTs != null) (nowUtc - lastTs) / SECONDS_PER_DAY else 999.0

        var score = if (item.isFavorite) 50.0 else 0.0
        score += min(count, 30) * 2.0
        if (lastTs != null) score += max(0.0, 30.0 - daysSince)
        if (st?.weeklyMatch == true) score += 25.0
        if (st?.mealMatch == true) score += 15.0

        return RankedFoodItem(item = item, smartScore = score, timesLogged = count, lastLoggedUtc = lastTs)
    }
}
