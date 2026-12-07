package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import java.time.LocalDate
import kotlin.math.sqrt

data class ReadinessNudge(
    val shortSleepMinutes: Int? = null,
    val elevatedRhrBpm: Double? = null,
    val baselineRhrBpm: Double? = null,
    val rhrZScore: Double? = null
)

/**
 * Evaluates local recovery telemetry to surface a gentle, dismissible readiness nudge
 * when today's Resting HR is >= +2σ above the 30-day baseline or sleep is < 5h (300 min).
 */
object ReadinessNudgeEvaluator {
    private const val SHORT_SLEEP_THRESHOLD_MIN = 300
    private const val MIN_BASELINE_DAYS = 7
    private const val RHR_Z_THRESHOLD = 2.0

    fun evaluate(
        todayDate: LocalDate,
        rollups: List<DailyRollupEntity>,
        overrideSleepMinutes: Int? = null
    ): ReadinessNudge? {
        val todayStr = todayDate.toString()
        val todayRollup = rollups.firstOrNull { it.localDate == todayStr }

        val sleepMin = overrideSleepMinutes ?: todayRollup?.sleepTotalMin
        val shortSleep = sleepMin?.takeIf { it in 1 until SHORT_SLEEP_THRESHOLD_MIN }

        val todayRhr = todayRollup?.restingHr
        val baselineValues = rollups
            .filter { it.localDate < todayStr }
            .mapNotNull { it.restingHr }

        var elevatedRhr: Double? = null
        var baselineMean: Double? = null
        var rhrZ: Double? = null

        if (todayRhr != null && baselineValues.size >= MIN_BASELINE_DAYS) {
            val mean = baselineValues.average()
            val variance = baselineValues.map { (it - mean) * (it - mean) }.average()
            val stddev = sqrt(variance)
            if (stddev > 0.0) {
                val z = (todayRhr - mean) / stddev
                if (z >= RHR_Z_THRESHOLD) {
                    elevatedRhr = todayRhr
                    baselineMean = mean
                    rhrZ = z
                }
            }
        }

        if (shortSleep == null && elevatedRhr == null) {
            return null
        }

        return ReadinessNudge(
            shortSleepMinutes = shortSleep,
            elevatedRhrBpm = elevatedRhr,
            baselineRhrBpm = baselineMean,
            rhrZScore = rhrZ
        )
    }
}
