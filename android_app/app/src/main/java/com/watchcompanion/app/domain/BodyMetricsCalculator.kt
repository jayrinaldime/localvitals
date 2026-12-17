package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import java.time.LocalDate
import java.util.Locale
import kotlin.math.round
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class UnitSystem(val dbValue: String) {
    METRIC("metric"),
    IMPERIAL("imperial");

    companion object {
        fun fromDbValue(raw: String?): UnitSystem = if (raw == IMPERIAL.dbValue) IMPERIAL else METRIC
    }
}

enum class WeightUnit(val dbValue: String, val label: String) {
    KG("kg", "kg"),
    LB("lb", "lb");

    companion object {
        fun fromDbValue(raw: String?, fallback: UnitSystem = UnitSystem.METRIC): WeightUnit = when (raw) {
            KG.dbValue -> KG
            LB.dbValue -> LB
            else -> if (fallback == UnitSystem.IMPERIAL) LB else KG
        }
    }
}

enum class HeightUnit(val dbValue: String) {
    CM("cm"),
    FT_IN("ft_in");

    companion object {
        fun fromDbValue(raw: String?, fallback: UnitSystem = UnitSystem.METRIC): HeightUnit = when (raw) {
            CM.dbValue -> CM
            FT_IN.dbValue -> FT_IN
            else -> if (fallback == UnitSystem.IMPERIAL) FT_IN else CM
        }
    }
}

enum class TapeUnit(val dbValue: String, val label: String) {
    CM("cm", "cm"),
    IN("in", "in");

    companion object {
        fun fromDbValue(raw: String?, fallback: UnitSystem = UnitSystem.METRIC): TapeUnit = when (raw) {
            CM.dbValue -> CM
            IN.dbValue -> IN
            else -> if (fallback == UnitSystem.IMPERIAL) IN else CM
        }
    }
}

data class ProfileUnits(
    val weightUnit: WeightUnit = WeightUnit.KG,
    val heightUnit: HeightUnit = HeightUnit.CM,
    val tapeUnit: TapeUnit = TapeUnit.CM
) {
    companion object {
        fun resolve(
            unitSystem: String?,
            weightUnit: String? = null,
            heightUnit: String? = null,
            tapeUnit: String? = null
        ): ProfileUnits {
            val sys = UnitSystem.fromDbValue(unitSystem)
            return ProfileUnits(
                weightUnit = WeightUnit.fromDbValue(weightUnit, sys),
                heightUnit = HeightUnit.fromDbValue(heightUnit, sys),
                tapeUnit = TapeUnit.fromDbValue(tapeUnit, sys)
            )
        }
    }
}

enum class OmronRating(val wireValue: String) {
    LOW("low"),
    NORMAL("normal"),
    HIGH("high"),
    VERY_HIGH("very_high");

    companion object {
        fun fromWire(raw: String?): OmronRating? = entries.firstOrNull { it.wireValue == raw }
    }
}

data class OmronRatings(
    val bmi: OmronRating? = null,
    val bodyFat: OmronRating? = null,
    val visceralFat: OmronRating? = null,
    val skeletalMuscle: OmronRating? = null,
    val skeletalMuscleArms: OmronRating? = null,
    val skeletalMuscleTrunk: OmronRating? = null,
    val skeletalMuscleLegs: OmronRating? = null,
    val subcutaneousFat: OmronRating? = null,
    val subcutaneousFatArms: OmronRating? = null,
    val subcutaneousFatTrunk: OmronRating? = null,
    val subcutaneousFatLegs: OmronRating? = null
) {
    companion object {
        fun fromJson(raw: String?): OmronRatings {
            if (raw.isNullOrBlank()) return OmronRatings()
            return runCatching {
                val obj = Json.parseToJsonElement(raw).jsonObject
                fun get(key: String) = OmronRating.fromWire(obj[key]?.jsonPrimitive?.content)
                OmronRatings(
                    bmi = get("bmi_rating"),
                    bodyFat = get("body_fat_rating"),
                    visceralFat = get("visceral_fat_rating"),
                    skeletalMuscle = get("skeletal_muscle_rating"),
                    skeletalMuscleArms = get("skeletal_muscle_arms_rating"),
                    skeletalMuscleTrunk = get("skeletal_muscle_trunk_rating"),
                    skeletalMuscleLegs = get("skeletal_muscle_legs_rating"),
                    subcutaneousFat = get("subcutaneous_fat_rating"),
                    subcutaneousFatArms = get("subcutaneous_fat_arms_rating"),
                    subcutaneousFatTrunk = get("subcutaneous_fat_trunk_rating"),
                    subcutaneousFatLegs = get("subcutaneous_fat_legs_rating")
                )
            }.getOrDefault(OmronRatings())
        }
    }
}

enum class BmiCategory {
    UNDERWEIGHT,
    NORMAL,
    OVERWEIGHT,
    OBESE
}

data class WeightTrendPoint(
    val localDate: String,
    val weightKg: Double,
    val rolling7dAvgKg: Double?,
    val bodyFatPct: Double?
)

data class FeetInches(val feet: Int, val inches: Double)

object UnitFormatter {
    const val KG_TO_LB = 2.20462262185
    const val CM_PER_INCH = 2.54
    const val INCHES_PER_FOOT = 12

    fun kgToLb(kg: Double): Double = kg * KG_TO_LB

    fun lbToKg(lb: Double): Double = lb / KG_TO_LB

    fun cmToFeetInches(cm: Double): FeetInches {
        val totalInchesRounded = round((cm / CM_PER_INCH) * 10.0) / 10.0
        val feet = (totalInchesRounded / INCHES_PER_FOOT).toInt()
        val rawInches = round((totalInchesRounded - feet * INCHES_PER_FOOT) * 10.0) / 10.0
        return if (rawInches >= INCHES_PER_FOOT) {
            FeetInches(feet + 1, 0.0)
        } else {
            FeetInches(feet, rawInches)
        }
    }

    fun feetInchesToCm(feet: Int, inches: Double): Double = (feet * INCHES_PER_FOOT + inches) * CM_PER_INCH

    fun formatWeight(weightKg: Double, unitSystem: UnitSystem): String =
        formatWeight(weightKg, if (unitSystem == UnitSystem.IMPERIAL) WeightUnit.LB else WeightUnit.KG)

    fun formatWeight(weightKg: Double, weightUnit: WeightUnit): String = when (weightUnit) {
        WeightUnit.KG -> String.format(Locale.US, "%.1f kg", weightKg)
        WeightUnit.LB -> String.format(Locale.US, "%.1f lb", kgToLb(weightKg))
    }

    fun formatWeightValue(weightKg: Double, unitSystem: UnitSystem): String =
        formatWeightValue(weightKg, if (unitSystem == UnitSystem.IMPERIAL) WeightUnit.LB else WeightUnit.KG)

    fun formatWeightValue(weightKg: Double, weightUnit: WeightUnit): String = when (weightUnit) {
        WeightUnit.KG -> String.format(Locale.US, "%.1f", weightKg)
        WeightUnit.LB -> String.format(Locale.US, "%.1f", kgToLb(weightKg))
    }

    fun formatWeightDelta(deltaKg: Double, unitSystem: UnitSystem): String =
        formatWeightDelta(deltaKg, if (unitSystem == UnitSystem.IMPERIAL) WeightUnit.LB else WeightUnit.KG)

    fun formatWeightDelta(deltaKg: Double, weightUnit: WeightUnit): String {
        val value = if (weightUnit == WeightUnit.LB) kgToLb(deltaKg) else deltaKg
        val unit = weightUnit.label
        val rounded = round(value * 10.0) / 10.0
        val sign = if (rounded > 0.0) "+" else ""
        return String.format(Locale.US, "%s%.1f %s", sign, rounded, unit)
    }

    fun formatHeight(heightCm: Double, unitSystem: UnitSystem): String =
        formatHeight(heightCm, if (unitSystem == UnitSystem.IMPERIAL) HeightUnit.FT_IN else HeightUnit.CM)

    fun formatHeight(heightCm: Double, heightUnit: HeightUnit): String = when (heightUnit) {
        HeightUnit.CM -> String.format(Locale.US, "%.1f cm", heightCm)
        HeightUnit.FT_IN -> {
            val fi = cmToFeetInches(heightCm)
            val inchesStr = if (fi.inches % 1.0 == 0.0) {
                fi.inches.toInt().toString()
            } else {
                String.format(Locale.US, "%.1f", fi.inches)
            }
            "${fi.feet}'$inchesStr\""
        }
    }

    fun formatTape(cm: Double, tapeUnit: TapeUnit): String = when (tapeUnit) {
        TapeUnit.CM -> String.format(Locale.US, "%.1f cm", cm)
        TapeUnit.IN -> String.format(Locale.US, "%.1f in", cm / CM_PER_INCH)
    }

    fun formatBodyFat(bodyFatPct: Double): String = String.format(Locale.US, "%.1f%%", bodyFatPct)
}

object BodyMetricsCalculator {
    const val MIN_WEIGHT_KG = 0.1
    const val MAX_WEIGHT_KG = 500.0
    const val MIN_HEIGHT_CM = 1.0
    const val MAX_HEIGHT_CM = 300.0
    private const val BMI_UNDERWEIGHT_MAX = 18.5
    private const val BMI_NORMAL_MAX = 25.0
    private const val BMI_OVERWEIGHT_MAX = 30.0
    private const val THIRTY_DAYS = 30L
    private const val ROLLING_WINDOW_DAYS = 6L

    fun computeBmi(weightKg: Double?, heightCm: Double?): Double? {
        if (weightKg == null || heightCm == null) return null
        if (weightKg <= 0.0 || heightCm <= 0.0) return null
        val heightM = heightCm / 100.0
        return round((weightKg / (heightM * heightM)) * 10.0) / 10.0
    }

    fun classifyBmi(bmi: Double?): BmiCategory? = when {
        bmi == null -> null
        bmi < BMI_UNDERWEIGHT_MAX -> BmiCategory.UNDERWEIGHT
        bmi < BMI_NORMAL_MAX -> BmiCategory.NORMAL
        bmi < BMI_OVERWEIGHT_MAX -> BmiCategory.OVERWEIGHT
        else -> BmiCategory.OBESE
    }

    fun buildWeightTrend(entriesDesc: List<BodyWeightEntity>): List<WeightTrendPoint> {
        if (entriesDesc.isEmpty()) return emptyList()
        val byDate = LinkedHashMap<String, BodyWeightEntity>()
        for (entry in entriesDesc) {
            if (!byDate.containsKey(entry.localDate)) {
                byDate[entry.localDate] = entry
            }
        }
        val ordered = byDate.keys.sorted().mapNotNull { byDate[it] }
        val parsedDates = ordered.map { LocalDate.parse(it.localDate) }
        return ordered.mapIndexed { idx, entry ->
            val curDate = parsedDates[idx]
            val cutoff = curDate.minusDays(ROLLING_WINDOW_DAYS)
            val windowValues = (0..idx)
                .filter { j -> !parsedDates[j].isBefore(cutoff) && !parsedDates[j].isAfter(curDate) }
                .map { j -> ordered[j].weightKg }
            val avg7d = if (windowValues.isNotEmpty()) {
                round((windowValues.sum() / windowValues.size) * 100.0) / 100.0
            } else {
                null
            }
            WeightTrendPoint(
                localDate = entry.localDate,
                weightKg = entry.weightKg,
                rolling7dAvgKg = avg7d,
                bodyFatPct = entry.bodyFatPct
            )
        }
    }

    fun recent30dTrend(entriesDesc: List<BodyWeightEntity>): List<WeightTrendPoint> {
        val allPoints = buildWeightTrend(entriesDesc)
        val latest = allPoints.lastOrNull() ?: return emptyList()
        val cutoff = LocalDate.parse(latest.localDate).minusDays(THIRTY_DAYS).toString()
        return allPoints.filter { it.localDate >= cutoff }
    }

    fun computeWeightDelta30dKg(entriesDesc: List<BodyWeightEntity>): Double? {
        if (entriesDesc.size < 2) return null
        val latest = entriesDesc.first()
        val cutoff = LocalDate.parse(latest.localDate).minusDays(THIRTY_DAYS).toString()
        val ref = entriesDesc.firstOrNull { it.localDate <= cutoff }
            ?: entriesDesc.lastOrNull { it.clientUuid != latest.clientUuid }
            ?: return null
        return round((latest.weightKg - ref.weightKg) * 100.0) / 100.0
    }
}
