package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.dao.SleepSessionWithSegments
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

/** Stress zones mirroring `core.analytics.metrics.stress_zone_for_value`. */
enum class StressZone {
    RELAXED,
    NORMAL,
    MEDIUM,
    HIGH;

    companion object {
        fun forValue(value: Int): StressZone = when {
            value < 30 -> RELAXED
            value < 60 -> NORMAL
            value < 80 -> MEDIUM
            else -> HIGH
        }
    }
}

enum class RecoveryLabel {
    CHARGED,
    STEADY,
    LOW,
    DEPLETED;

    companion object {
        fun forScore(score: Int): RecoveryLabel = when {
            score >= 75 -> CHARGED
            score >= 50 -> STEADY
            score >= 25 -> LOW
            else -> DEPLETED
        }
    }
}

data class EnergyPoint(val slotIndex: Int, val score: Int)

data class SleepSummary(
    val totalMin: Int,
    val deepMin: Int?,
    val remMin: Int?,
    val lightMin: Int?,
    val awakeMin: Int?,
    val bedtime: String?,
    val wakeTime: String?,
    val isGroundTruth: Boolean,
    val quality: Int?
) {
    val hasStages: Boolean
        get() = (deepMin ?: 0) + (remMin ?: 0) + (lightMin ?: 0) + (awakeMin ?: 0) > 0
}

/** All dashboard KPIs for one day. `null` means "no data" and must render as `—`, never zero. */
data class DaySummary(
    val energyCurrent: Int? = null,
    val energyPeak: Int? = null,
    val recovery: RecoveryLabel? = null,
    val energySeries: List<EnergyPoint> = emptyList(),
    val sleep: SleepSummary? = null,
    val restingHr: Int? = null,
    val hrMin: Int? = null,
    val hrMax: Int? = null,
    val steps: Int? = null,
    val stepsGoalPct: Int? = null,
    val spo2Avg: Int? = null,
    val spo2Min: Int? = null,
    val hrv: Int? = null,
    val stress: Int? = null,
    val stressZone: StressZone? = null
) {
    val hasTelemetry: Boolean
        get() = energyCurrent != null ||
            energyPeak != null ||
            sleep != null ||
            restingHr != null ||
            steps != null ||
            spo2Avg != null ||
            hrv != null ||
            stress != null
}

data class DayInputs(
    val localDate: String,
    val rollup: DailyRollupEntity? = null,
    val energy: List<EnergyScore5mEntity> = emptyList(),
    val heartRate: List<HeartRate5mEntity> = emptyList(),
    val activity15m: List<Activity15mEntity> = emptyList(),
    val activitySummaries: List<DailyActivitySummaryEntity> = emptyList(),
    val spo2: List<Spo2HourlyEntity> = emptyList(),
    val stress: List<Stress30mEntity> = emptyList(),
    val hrv: List<Hrv30mEntity> = emptyList(),
    val sleep: List<SleepSessionWithSegments> = emptyList(),
    val note: DailyNoteEntity? = null,
    val stepsGoal: Int = 10_000
)

object DaySummaryBuilder {
    private const val LOWEST_HR_SAMPLES = 3
    private const val MINUTES_PER_DAY = 24 * 60

    fun build(inputs: DayInputs): DaySummary {
        val rollup = inputs.rollup
        val energy = buildEnergy(inputs.energy, rollup)
        val hr = inputs.heartRate.map { it.bpm }.filter { it > 0 }
        val restingHr = if (hr.isNotEmpty()) {
            hr.sorted().take(LOWEST_HR_SAMPLES).average().roundToInt()
        } else {
            rollup?.restingHr?.roundToInt()
        }
        val steps = resolveSteps(inputs)
        val spo2Mid = inputs.spo2.filter { it.minSpo2 > 0 && it.maxSpo2 > 0 }
        val spo2Avg = if (spo2Mid.isNotEmpty()) {
            spo2Mid.map { (it.minSpo2 + it.maxSpo2) / 2.0 }.average().roundToInt()
        } else if (rollup?.spo2Min != null && rollup.spo2Max != null) {
            ((rollup.spo2Min + rollup.spo2Max) / 2.0).roundToInt()
        } else {
            null
        }
        val spo2Min = if (spo2Mid.isNotEmpty()) spo2Mid.minOf { it.minSpo2 } else rollup?.spo2Min
        val hrv = inputs.hrv.lastOrNull { it.hrvMs > 0 }?.hrvMs ?: rollup?.hrvAvg?.roundToInt()
        val stress = inputs.stress.lastOrNull { it.stressValue > 0 }?.stressValue
            ?: rollup?.stressAvg?.roundToInt()
        return DaySummary(
            energyCurrent = energy.current,
            energyPeak = energy.peak,
            recovery = energy.current?.let(RecoveryLabel::forScore),
            energySeries = energy.series,
            sleep = resolveSleep(inputs),
            restingHr = restingHr,
            hrMin = if (hr.isNotEmpty()) hr.min() else rollup?.hrMin,
            hrMax = if (hr.isNotEmpty()) hr.max() else rollup?.hrMax,
            steps = steps,
            stepsGoalPct = steps?.let { if (inputs.stepsGoal > 0) (it * 100 / inputs.stepsGoal) else null },
            spo2Avg = spo2Avg,
            spo2Min = spo2Min,
            hrv = hrv,
            stress = stress,
            stressZone = stress?.let(StressZone::forValue)
        )
    }

    private data class EnergyResult(val current: Int?, val peak: Int?, val series: List<EnergyPoint>)

    private fun buildEnergy(rows: List<EnergyScore5mEntity>, rollup: DailyRollupEntity?): EnergyResult {
        if (rows.isNotEmpty()) {
            val series = rows.sortedBy { it.slotIndex }.map { EnergyPoint(it.slotIndex, it.score) }
            return EnergyResult(series.last().score, series.maxOf { it.score }, series)
        }
        return EnergyResult(rollup?.energyEnd, rollup?.energyPeak, emptyList())
    }

    /** Priority: local summary (away BLE days) → server rollup → sum of 15m buckets. */
    private fun resolveSteps(inputs: DayInputs): Int? {
        if (inputs.activitySummaries.isNotEmpty()) return inputs.activitySummaries.sumOf { it.totalSteps }
        inputs.rollup?.steps?.let { return it }
        if (inputs.activity15m.isNotEmpty()) return inputs.activity15m.sumOf { it.steps }
        return null
    }

    /** `daily_notes` sleep timestamps override the watch total (D-014) while keeping watch stages. */
    private fun resolveSleep(inputs: DayInputs): SleepSummary? {
        val sessions = inputs.sleep.map { it.session }.filter { !it.isNap }.sortedBy { it.startTsUtc }
        val rollup = inputs.rollup
        val note = inputs.note
        val noteMinutes = noteDurationMin(note?.actualSleepStart, note?.actualSleepEnd)
        val groundTruth = noteMinutes != null || note?.actualSleepQuality != null

        var total: Int?
        var deep: Int?
        var rem: Int?
        var light: Int?
        var awake: Int?
        var bedtime: String?
        var wake: String?
        if (sessions.isNotEmpty()) {
            total = sessions.sumOf { it.totalMin }
            deep = sessions.sumOf { it.deepMin }
            rem = sessions.sumOf { it.remMin }
            light = sessions.sumOf { it.lightMin }
            awake = sessions.sumOf { it.awakeMin }
            bedtime = formatLocal(sessions.first().startTsUtc, sessions.first().tzOffsetMin)
            wake = formatLocal(sessions.last().endTsUtc, sessions.last().tzOffsetMin)
        } else if (rollup?.sleepTotalMin != null) {
            total = rollup.sleepTotalMin
            deep = rollup.sleepDeepMin
            rem = rollup.sleepRemMin
            light = rollup.sleepLightMin
            awake = rollup.sleepAwakeMin
            bedtime = rollup.bedtimeHour?.let(::formatHour)
            wake = rollup.waketimeHour?.let(::formatHour)
        } else {
            total = null
            deep = null
            rem = null
            light = null
            awake = null
            bedtime = null
            wake = null
        }
        if (noteMinutes != null) {
            total = noteMinutes
            bedtime = note?.actualSleepStart ?: bedtime
            wake = note?.actualSleepEnd ?: wake
        }
        val finalTotal = total ?: return null
        return SleepSummary(
            totalMin = finalTotal,
            deepMin = deep,
            remMin = rem,
            lightMin = light,
            awakeMin = awake,
            bedtime = bedtime,
            wakeTime = wake,
            isGroundTruth = groundTruth,
            quality = note?.actualSleepQuality
        )
    }

    fun noteDurationMin(start: String?, end: String?): Int? {
        val s = DailyNoteCodec.parseHhmm(start) ?: return null
        val e = DailyNoteCodec.parseHhmm(end) ?: return null
        val startMin = s.first * 60 + s.second
        val endMin = e.first * 60 + e.second
        val diff = endMin - startMin
        return if (diff > 0) diff else diff + MINUTES_PER_DAY
    }

    private fun formatLocal(tsUtc: Long, tzOffsetMin: Int): String {
        val time = Instant.ofEpochSecond(tsUtc).atOffset(ZoneOffset.ofTotalSeconds(tzOffsetMin * 60)).toLocalTime()
        return DailyNoteCodec.formatHhmm(time.hour, time.minute)
    }

    private fun formatHour(hour: Double): String {
        val totalMin = (hour * 60).roundToInt() % MINUTES_PER_DAY
        return DailyNoteCodec.formatHhmm(totalMin / 60, totalMin % 60)
    }
}
