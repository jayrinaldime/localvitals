package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class MealSlot(val wireValue: String, val isCoreSlot: Boolean) {
    BREAKFAST("breakfast", true),
    LUNCH("lunch", true),
    POST_WORKOUT("post_workout", true),
    DINNER("dinner", true),
    PRE_WORKOUT("pre_workout", false),
    SNACK("snack", false);

    companion object {
        fun fromWire(value: String?): MealSlot = entries.firstOrNull { it.wireValue == value } ?: SNACK
    }
}

data class DietDayTotals(
    val kcal: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fiberG: Double = 0.0,
    val sugarG: Double = 0.0,
    val sodiumMg: Double = 0.0,
    val alcoholKcal: Double = 0.0,
    val waterMl: Int = 0
)

enum class AdaptiveTdeeStatus {
    OK,
    INSUFFICIENT_DATA
}

data class AdaptiveTdeeSummary(
    val status: AdaptiveTdeeStatus = AdaptiveTdeeStatus.INSUFFICIENT_DATA,
    val adaptiveTdeeKcal: Double? = null,
    val recommendedTargetKcal: Double? = null,
    val weightTrend7dKgPerWeek: Double? = null,
    val loggedDays: Int = 0,
    val weighInCount: Int = 0
)

data class ScaledNutrition(
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val fiberG: Double?,
    val sugarG: Double?,
    val sodiumMg: Double?,
    val alcoholKcal: Double?
)

object DietAnalyticsCalculator {
    private const val KCAL_PER_KG_TISSUE = 7700.0
    private const val SECONDS_PER_DAY = 86400.0
    private const val MIN_LOGGED_DAYS_FOR_TDEE = 14
    private const val MIN_WEIGH_INS_FOR_TDEE = 2
    private const val MIN_SPAN_DAYS = 7.0
    private const val MIN_TDEE_KCAL = 1000.0
    private const val MAX_TDEE_KCAL = 6000.0
    private const val MIN_RECOMMENDED_KCAL = 1200.0

    fun computeDayTotals(entries: List<MealEntryEntity>, waterMl: Int): DietDayTotals {
        var kcal = 0.0
        var protein = 0.0
        var carbs = 0.0
        var fat = 0.0
        var fiber = 0.0
        var sugar = 0.0
        var sodium = 0.0
        var alcohol = 0.0
        entries.asSequence()
            .filter { it.deletedUtc == null }
            .forEach { e ->
                kcal += e.kcal
                protein += e.proteinG ?: 0.0
                carbs += e.carbsG ?: 0.0
                fat += e.fatG ?: 0.0
                fiber += e.fiberG ?: 0.0
                sugar += e.sugarG ?: 0.0
                sodium += e.sodiumMg ?: 0.0
                alcohol += e.alcoholKcal ?: 0.0
            }
        return DietDayTotals(
            kcal = round1(kcal),
            proteinG = round1(protein),
            carbsG = round1(carbs),
            fatG = round1(fat),
            fiberG = round1(fiber),
            sugarG = round1(sugar),
            sodiumMg = round1(sodium),
            alcoholKcal = round1(alcohol),
            waterMl = max(0, waterMl)
        )
    }

    fun computeAdaptiveTdeeAndTrend(
        entries28d: List<MealEntryEntity>,
        weights: List<BodyWeightEntity>,
        targetRateKgPerWeek: Double,
        endDate: LocalDate
    ): AdaptiveTdeeSummary {
        val startDate = endDate.minusDays(27)
        val startStr = startDate.toString()
        val endStr = endDate.toString()

        val kcalByDay = HashMap<String, Double>()
        entries28d.asSequence()
            .filter { it.deletedUtc == null && it.localDate in startStr..endStr }
            .forEach { e -> kcalByDay[e.localDate] = (kcalByDay[e.localDate] ?: 0.0) + e.kcal }
        val loggedDays = kcalByDay.size

        val activeWeights = weights.asSequence()
            .filter { it.deletedUtc == null }
            .sortedBy { it.measuredTsUtc }
            .toList()
        val weightTrend7d = compute7dWeightRateKgPerWeek(activeWeights, endDate)

        val windowWeights = activeWeights.filter { it.localDate in startStr..endStr }
        if (loggedDays < MIN_LOGGED_DAYS_FOR_TDEE || windowWeights.size < MIN_WEIGH_INS_FOR_TDEE) {
            return AdaptiveTdeeSummary(
                status = AdaptiveTdeeStatus.INSUFFICIENT_DATA,
                weightTrend7dKgPerWeek = weightTrend7d,
                loggedDays = loggedDays,
                weighInCount = windowWeights.size
            )
        }

        val firstTs = windowWeights.first().measuredTsUtc
        val lastTs = windowWeights.last().measuredTsUtc
        val spanDays = (lastTs - firstTs) / SECONDS_PER_DAY
        if (spanDays < MIN_SPAN_DAYS) {
            return AdaptiveTdeeSummary(
                status = AdaptiveTdeeStatus.INSUFFICIENT_DATA,
                weightTrend7dKgPerWeek = weightTrend7d,
                loggedDays = loggedDays,
                weighInCount = windowWeights.size
            )
        }

        val startWindowEnd = firstTs + 7L * 86400L
        val endWindowStart = lastTs - 7L * 86400L
        val startPts = windowWeights.filter { it.measuredTsUtc <= startWindowEnd }
        val endPts = windowWeights.filter { it.measuredTsUtc >= endWindowStart }
        if (startPts.isEmpty() || endPts.isEmpty()) {
            return AdaptiveTdeeSummary(
                status = AdaptiveTdeeStatus.INSUFFICIENT_DATA,
                weightTrend7dKgPerWeek = weightTrend7d,
                loggedDays = loggedDays,
                weighInCount = windowWeights.size
            )
        }

        val startW = startPts.map { it.weightKg }.average()
        val endW = endPts.map { it.weightKg }.average()
        val startMeanTs = startPts.map { it.measuredTsUtc.toDouble() }.average()
        val endMeanTs = endPts.map { it.measuredTsUtc.toDouble() }.average()
        val effectiveSpan = max(MIN_SPAN_DAYS, (endMeanTs - startMeanTs) / SECONDS_PER_DAY)

        val dailySurplus = ((endW - startW) * KCAL_PER_KG_TISSUE) / effectiveSpan
        val avgDailyKcal = kcalByDay.values.sum() / loggedDays
        val rawTdee = avgDailyKcal - dailySurplus
        val adaptiveTdee = min(MAX_TDEE_KCAL, max(MIN_TDEE_KCAL, round(rawTdee)))
        val recommended = max(MIN_RECOMMENDED_KCAL, round(adaptiveTdee + targetRateKgPerWeek * 1100.0))

        return AdaptiveTdeeSummary(
            status = AdaptiveTdeeStatus.OK,
            adaptiveTdeeKcal = adaptiveTdee,
            recommendedTargetKcal = recommended,
            weightTrend7dKgPerWeek = weightTrend7d,
            loggedDays = loggedDays,
            weighInCount = windowWeights.size
        )
    }

    private fun compute7dWeightRateKgPerWeek(sortedWeights: List<BodyWeightEntity>, endDate: LocalDate): Double? {
        val recentStart = endDate.minusDays(6).toString()
        val prevStart = endDate.minusDays(13).toString()
        val prevEnd = endDate.minusDays(7).toString()
        val endStr = endDate.toString()

        val recent = sortedWeights.filter { it.localDate in recentStart..endStr }
        val prev = sortedWeights.filter { it.localDate in prevStart..prevEnd }
        if (recent.isEmpty() || prev.isEmpty()) return null
        val diff = recent.map { it.weightKg }.average() - prev.map { it.weightKg }.average()
        return round1(diff)
    }

    fun scaleFoodNutrition(item: FoodItemEntity, multiplier: Double): ScaledNutrition {
        val mult = max(0.05, multiplier)
        return ScaledNutrition(
            kcal = round1(item.kcal * mult),
            proteinG = item.proteinG?.let { round1(it * mult) },
            carbsG = item.carbsG?.let { round1(it * mult) },
            fatG = item.fatG?.let { round1(it * mult) },
            fiberG = item.fiberG?.let { round1(it * mult) },
            sugarG = item.sugarG?.let { round1(it * mult) },
            sodiumMg = item.sodiumMg?.let { round1(it * mult) },
            alcoholKcal = item.alcoholKcal?.let { round1(it * mult) }
        )
    }

    fun multiplierFromGrams(item: FoodItemEntity, grams: Double): Double? {
        val base = item.servingGrams ?: return null
        if (base <= 0.0 || grams <= 0.0) return null
        return round(grams / base * 100.0) / 100.0
    }

    fun effectiveGoalOrDefault(
        savedGoal: NutritionGoalEntity?,
        latestWeightKg: Double?,
        heightCm: Double?,
        birthYear: Int?,
        sex: String?,
        currentYear: Int
    ): NutritionGoalEntity {
        if (savedGoal != null && savedGoal.deletedUtc == null) return savedGoal
        val age = birthYear?.let { (currentYear - it).takeIf { a -> a in 10..120 } }
        val defaults = NutritionGoalCalculator.computeDefaultNutritionGoal(
            weightKg = latestWeightKg,
            heightCm = heightCm,
            ageYears = age,
            sex = sex
        )
        return NutritionGoalEntity(
            userId = 0L,
            clientUuid = "",
            goalType = defaults.goalType.wireValue,
            targetRateKgPerWeek = defaults.targetRateKgPerWeek,
            targetBodyFatPct = defaults.targetBodyFatPct,
            targetKcal = defaults.targetKcal,
            targetProteinG = defaults.targetProteinG,
            targetCarbsG = defaults.targetCarbsG,
            targetFatG = defaults.targetFatG,
            workoutEatbackPct = defaults.workoutEatbackPct,
            waterGoalMl = defaults.waterGoalMl,
            isActive = true,
            createdUtc = 0L,
            updatedUtc = 0L
        )
    }

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0
}
