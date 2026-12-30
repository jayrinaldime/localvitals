package com.watchcompanion.app.ui.detail

import com.watchcompanion.app.data.local.dao.SleepSessionWithSegments
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.domain.BodyMetricsCalculator
import com.watchcompanion.app.domain.DailyNoteCodec
import com.watchcompanion.app.domain.SleepSessionMerger
import com.watchcompanion.app.domain.StressZone
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.domain.UnitSystem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

enum class MetricType {
    ENERGY,
    SLEEP,
    HEART_RATE,
    STEPS,
    STRESS_HRV,
    SPO2,
    BODY_WEIGHT,
    BATTERY,
    SKIN_TEMP,
    RESPIRATORY_RATE;

    val ranges: List<DetailRange>
        get() = if (this == BODY_WEIGHT) {
            listOf(DetailRange.D30, DetailRange.D90, DetailRange.Y1)
        } else {
            listOf(DetailRange.D1, DetailRange.D7, DetailRange.D30)
        }

    companion object {
        fun fromRoute(raw: String): MetricType = entries.firstOrNull { it.name == raw } ?: ENERGY
    }
}

enum class DetailRange(val days: Int, val label: String) {
    D1(1, "1D"),
    D7(7, "7D"),
    D30(30, "30D"),
    D90(90, "90D"),
    Y1(365, "1Y")
}

enum class ChartStyle { LINE, AREA, BARS, RANGE, STACKED }

enum class ChartAccent {
    ENERGY,
    HR,
    HRV,
    STEPS,
    SPO2,
    SPO2_DIP,
    STRESS_RELAXED,
    STRESS_NORMAL,
    STRESS_MEDIUM,
    STRESS_HIGH,
    WEIGHT,
    BMI,
    BATTERY,
    BATTERY_CHARGING,
    SLEEP_DEEP,
    SLEEP_REM,
    SLEEP_LIGHT,
    SLEEP_AWAKE,
    SLEEP_NAP
}

enum class ValueUnit { BPM, PERCENT, MS, STEPS, POINTS, KG, LB, BMI, MINUTES, CELSIUS, BREATHS_PER_MIN, NONE }

enum class PanelTitle {
    ENERGY,
    SLEEP,
    HEART_RATE,
    STEPS,
    STRESS,
    HRV,
    SPO2,
    WEIGHT,
    BMI,
    BATTERY,
    SKIN_TEMP,
    RESPIRATORY_RATE
}

enum class SummaryKind { AVERAGE, TOTAL, LATEST, PEAK }

enum class StatKey {
    CURRENT,
    PEAK,
    AVERAGE,
    LOWEST,
    RESTING_HR,
    HR_MIN,
    HR_MAX,
    STEPS_TOTAL,
    GOAL_PCT,
    DAILY_AVG,
    BEST_DAY,
    GOAL_DAYS,
    STRESS_AVG,
    RELAXED_PCT,
    HRV_AVG,
    SPO2_MIN,
    SPO2_MAX,
    SLEEP_TOTAL,
    SLEEP_DEEP,
    SLEEP_REM,
    SLEEP_LIGHT,
    SLEEP_AWAKE,
    WEIGHT_LATEST,
    BMI,
    DELTA_30D,
    LAST_CHARGED
}

data class StatItem(val key: StatKey, val value: String?, val unit: ValueUnit = ValueUnit.NONE)

data class ChartPoint(
    val label: String,
    val value: Double?,
    val low: Double? = null,
    val high: Double? = null,
    val secondary: Double? = null,
    val stack: List<Double>? = null,
    val accent: ChartAccent? = null,
    val readout: String? = null
) {
    val hasData: Boolean get() = value != null || stack != null || (low != null && high != null)
}

data class ChartSpec(
    val title: PanelTitle,
    val style: ChartStyle,
    val accent: ChartAccent,
    val points: List<ChartPoint>,
    val unit: ValueUnit,
    val reference: Double? = null,
    val xTicks: List<Pair<Int, String>> = emptyList(),
    val stackAccents: List<ChartAccent> = emptyList(),
    val connectGaps: Boolean = false,
    val showMarkers: Boolean = false,
    val yMin: Double? = null,
    val yMax: Double? = null,
    val summaryKind: SummaryKind = SummaryKind.AVERAGE,
    val summaryReadout: String? = null
) {
    val hasData: Boolean get() = points.any { it.hasData }
}

enum class HypStage { DEEP, REM, LIGHT, AWAKE, NAP }

data class HypBlock(val stage: HypStage, val startMin: Int, val durationMin: Int)

data class HypnogramSpec(
    val blocks: List<HypBlock>,
    val totalSpanMin: Int,
    val startLabel: String,
    val endLabel: String
)

data class MetricDetailContent(
    val panels: List<ChartSpec> = emptyList(),
    val hypnogram: HypnogramSpec? = null,
    val stats: List<StatItem> = emptyList()
) {
    val hasData: Boolean get() = panels.any { it.hasData } || hypnogram != null
}

data class DetailInputs(
    val rollups: List<DailyRollupEntity> = emptyList(),
    val energy: List<EnergyScore5mEntity> = emptyList(),
    val heartRate: List<HeartRate5mEntity> = emptyList(),
    val activity15m: List<Activity15mEntity> = emptyList(),
    val activitySummaries: List<DailyActivitySummaryEntity> = emptyList(),
    val spo2: List<Spo2HourlyEntity> = emptyList(),
    val stress: List<Stress30mEntity> = emptyList(),
    val hrv: List<Hrv30mEntity> = emptyList(),
    val sleep: List<SleepSessionWithSegments> = emptyList(),
    val notes: List<DailyNoteEntity> = emptyList(),
    val weightsDesc: List<BodyWeightEntity> = emptyList(),
    val heightCm: Double? = null,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val stepsGoal: Int = 10_000,
    val batteryReadings: List<BatteryReadingEntity> = emptyList(),
    val lowBatteryThresholdPct: Int? = null,
    val heartRate1m: List<HeartRate1mEntity> = emptyList(),
    val skinTemp1m: List<SkinTemperature1mEntity> = emptyList(),
    val respRate: List<SleepRespiratoryRateEntity> = emptyList(),
    val zoneId: ZoneId = ZoneId.systemDefault()
)

/** Pure range-aggregation / rollup mapping for the 7 Metric Detail screens. */
@Suppress("LargeClass")
object MetricChartBuilder {
    private const val SLOTS_5M = 288
    private const val SLOTS_30M = 48
    private const val SPO2_DIP = 90.0

    fun build(metric: MetricType, range: DetailRange, endDate: LocalDate, inputs: DetailInputs): MetricDetailContent {
        val dates = (range.days - 1 downTo 0).map { endDate.minusDays(it.toLong()).toString() }
        return when (metric) {
            MetricType.ENERGY -> energy(range, dates, inputs)
            MetricType.HEART_RATE -> heartRate(range, dates, inputs)
            MetricType.STEPS -> steps(range, dates, inputs)
            MetricType.STRESS_HRV -> stressHrv(range, dates, inputs)
            MetricType.SPO2 -> spo2(range, dates, inputs)
            MetricType.SLEEP -> sleep(range, dates, inputs)
            MetricType.BODY_WEIGHT -> body(dates, inputs)
            MetricType.BATTERY -> buildBatteryDetail(range, inputs)
            MetricType.SKIN_TEMP -> skinTemp(range, dates, inputs)
            MetricType.RESPIRATORY_RATE -> respRate(range, dates, inputs)
        }
    }

    private fun skinTemp(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent {
        val all = i.skinTemp1m
        val points = if (range == DetailRange.D1) {
            val d = dates.first()
            val byMin = all.filter { it.localDate == d }.associateBy { it.minuteIndex }
            (0 until 1440 step 5).map { m ->
                val slice = (m until m + 5).mapNotNull { byMin[it]?.tempC }
                val avg = slice.takeIf { it.isNotEmpty() }?.average()
                ChartPoint(
                    label = String.format(Locale.US, "%02d:%02d", m / 60, m % 60),
                    value = avg,
                    readout = fmt(avg, 2)
                )
            }
        } else {
            dates.map { d ->
                val vals = all.filter { it.localDate == d }.map { it.tempC }
                val avg = vals.takeIf { it.isNotEmpty() }?.average()
                ChartPoint(d.substring(5), avg, readout = fmt(avg, 2))
            }
        }
        val valid = all.map { it.tempC }
        val avg = valid.takeIf { it.isNotEmpty() }?.average()
        val spec = ChartSpec(
            PanelTitle.SKIN_TEMP,
            ChartStyle.LINE,
            ChartAccent.STEPS,
            points,
            ValueUnit.CELSIUS,
            xTicks = if (range == DetailRange.D1) dayTicks(SLOTS_5M, 5) else dateTicks(dates),
            summaryReadout = fmt(avg, 2)
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.AVERAGE, fmt(avg, 2), ValueUnit.CELSIUS),
                StatItem(StatKey.LOWEST, fmt(valid.minOrNull(), 2), ValueUnit.CELSIUS),
                StatItem(StatKey.PEAK, fmt(valid.maxOrNull(), 2), ValueUnit.CELSIUS)
            )
        )
    }

    private fun respRate(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent {
        val all = i.respRate.filter { !it.isEvent }
        val points = if (range == DetailRange.D1) {
            val d = dates.first()
            all.filter { it.localDate == d }.sortedBy { it.measuredTsUtc }.map { r ->
                val dt = Instant.ofEpochSecond(r.measuredTsUtc).atZone(i.zoneId)
                ChartPoint(
                    label = String.format(Locale.US, "%02d:%02d", dt.hour, dt.minute),
                    value = r.breathsPerMin,
                    readout = fmt(r.breathsPerMin, 1)
                )
            }
        } else {
            dates.map { d ->
                val vals = all.filter { it.localDate == d }.map { it.breathsPerMin }
                val avg = vals.takeIf { it.isNotEmpty() }?.average()
                ChartPoint(d.substring(5), avg, readout = fmt(avg, 1))
            }
        }
        val valid = all.map { it.breathsPerMin }
        val avg = valid.takeIf { it.isNotEmpty() }?.average()
        val spec = ChartSpec(
            PanelTitle.RESPIRATORY_RATE,
            ChartStyle.BARS,
            ChartAccent.SPO2,
            points,
            ValueUnit.BREATHS_PER_MIN,
            xTicks = if (range == DetailRange.D1) emptyList() else dateTicks(dates),
            summaryReadout = fmt(avg, 1)
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.AVERAGE, fmt(avg, 1), ValueUnit.BREATHS_PER_MIN),
                StatItem(StatKey.LOWEST, fmt(valid.minOrNull(), 1), ValueUnit.BREATHS_PER_MIN),
                StatItem(StatKey.PEAK, fmt(valid.maxOrNull(), 1), ValueUnit.BREATHS_PER_MIN)
            )
        )
    }

    private fun fmt(v: Double?, decimals: Int = 0): String? = v?.let { String.format(Locale.US, "%.${decimals}f", it) }

    private fun fmt(v: Int?): String? = v?.toString()

    fun formatDuration(totalMin: Int): String = "${totalMin / 60}h ${String.format(Locale.US, "%02d", totalMin % 60)}m"

    private fun slotLabel(slot: Int, minutesPerSlot: Int): String {
        val m = slot * minutesPerSlot
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    }

    private fun dayTicks(slots: Int, minutesPerSlot: Int): List<Pair<Int, String>> = (0 until 24 step 6).map { h ->
        (h * 60 / minutesPerSlot).coerceAtMost(slots - 1) to
            slotLabel(h * 60 / minutesPerSlot, minutesPerSlot)
    }

    private fun dateTicks(dates: List<String>): List<Pair<Int, String>> {
        val step = if (dates.size <= 7) {
            1
        } else if (dates.size <= 31) {
            7
        } else {
            60
        }
        return dates.indices.filter { it % step == 0 || it == dates.lastIndex }.map { it to dates[it].substring(5) }
    }

    private fun slotSeries(
        slots: Int,
        minutes: Int,
        values: Map<Int, Double>,
        accentOf: (Double) -> ChartAccent? = {
            null
        }
    ) = (0 until slots).map { s ->
        val v = values[s]
        ChartPoint(slotLabel(s, minutes), v, accent = v?.let(accentOf), readout = fmt(v))
    }

    // ---- Energy ----------------------------------------------------------------------------
    private fun energy(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent {
        if (range == DetailRange.D1) {
            val rows = i.energy.filter { it.localDate == dates.first() }
            val values = rows.associate { it.slotIndex to it.score.toDouble() }
            val latest = rows.maxByOrNull { it.slotIndex }?.score
            val peak =
                rows.maxOfOrNull { it.score } ?: i.rollups.firstOrNull { it.localDate == dates.first() }?.energyPeak
            val avg = rows.takeIf { it.isNotEmpty() }?.map { it.score }?.average()
            val spec = ChartSpec(
                PanelTitle.ENERGY, ChartStyle.AREA, ChartAccent.ENERGY, slotSeries(SLOTS_5M, 5, values),
                ValueUnit.POINTS, xTicks = dayTicks(SLOTS_5M, 5), yMin = 0.0, yMax = 100.0,
                summaryKind = SummaryKind.LATEST, summaryReadout = fmt(latest)
            )
            return MetricDetailContent(
                listOf(spec),
                stats = listOf(
                    StatItem(StatKey.CURRENT, fmt(latest), ValueUnit.POINTS),
                    StatItem(StatKey.PEAK, fmt(peak), ValueUnit.POINTS),
                    StatItem(StatKey.AVERAGE, fmt(avg), ValueUnit.POINTS)
                )
            )
        }
        val points = dates.map { d ->
            val rows = i.energy.filter { it.localDate == d }
            val rollup = i.rollups.firstOrNull { it.localDate == d }
            val peak: Double?
            val avg: Double?
            if (rows.isNotEmpty()) {
                peak = rows.maxOf { it.score }.toDouble()
                avg = rows.map { it.score }.average()
            } else if (rollup?.energyPeak != null) {
                peak = rollup.energyPeak.toDouble()
                avg = rollup.energyEnd?.let { (rollup.energyPeak + it) / 2.0 }
            } else {
                peak = null
                avg = null
            }
            ChartPoint(d.substring(5), peak, secondary = avg, readout = peak?.let { "${fmt(it)} / ${fmt(avg) ?: "—"}" })
        }
        val avgs = points.mapNotNull { it.secondary }
        val peaks = points.mapNotNull { it.value }
        val spec = ChartSpec(
            PanelTitle.ENERGY, ChartStyle.BARS, ChartAccent.ENERGY, points, ValueUnit.POINTS,
            xTicks = dateTicks(dates), yMin = 0.0, yMax = 100.0,
            summaryReadout = fmt(avgs.takeIf { it.isNotEmpty() }?.average())
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.AVERAGE, fmt(avgs.takeIf { it.isNotEmpty() }?.average()), ValueUnit.POINTS),
                StatItem(StatKey.PEAK, fmt(peaks.maxOrNull()), ValueUnit.POINTS),
                StatItem(StatKey.LOWEST, fmt(avgs.minOrNull()), ValueUnit.POINTS)
            )
        )
    }

    // ---- Heart rate ------------------------------------------------------------------------
    private fun heartRate(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent =
        if (range == DetailRange.D1) heartRateDay(dates.first(), i) else heartRateRange(dates, i)

    private fun heartRateDay(d: String, i: DetailInputs): MetricDetailContent {
        val rows1m = i.heartRate1m.filter { it.localDate == d && it.avgBpm > 0 }
        if (rows1m.isNotEmpty()) {
            val rollup = i.rollups.firstOrNull { it.localDate == d }
            val resting = rows1m.map { it.avgBpm }.sorted().take(15).average()
            val byMin = rows1m.associateBy { it.minuteIndex }
            val points = (0 until 1440).map { m ->
                val row = byMin[m]
                ChartPoint(
                    label = String.format(Locale.US, "%02d:%02d", m / 60, m % 60),
                    value = row?.avgBpm?.toDouble(),
                    low = row?.minBpm?.toDouble(),
                    high = row?.maxBpm?.toDouble(),
                    readout = row?.let {
                        if (it.minBpm != it.maxBpm) "${it.avgBpm} (${it.minBpm}–${it.maxBpm})" else "${it.avgBpm}"
                    }
                )
            }
            val spec = ChartSpec(
                PanelTitle.HEART_RATE,
                ChartStyle.LINE,
                ChartAccent.HR,
                points,
                ValueUnit.BPM,
                reference = resting,
                xTicks = listOf(0 to "00:00", 360 to "06:00", 720 to "12:00", 1080 to "18:00", 1439 to "23:59"),
                summaryReadout = fmt(rows1m.map { it.avgBpm }.average())
            )
            return MetricDetailContent(
                listOf(spec),
                stats = listOf(
                    StatItem(StatKey.RESTING_HR, fmt(resting), ValueUnit.BPM),
                    StatItem(StatKey.AVERAGE, fmt(rows1m.map { it.avgBpm }.average()), ValueUnit.BPM),
                    StatItem(StatKey.HR_MIN, fmt(rows1m.minOfOrNull { it.minBpm } ?: rollup?.hrMin), ValueUnit.BPM),
                    StatItem(StatKey.HR_MAX, fmt(rows1m.maxOfOrNull { it.maxBpm } ?: rollup?.hrMax), ValueUnit.BPM)
                )
            )
        }
        val rows = i.heartRate.filter { it.localDate == d && it.bpm > 0 }
        val rollup = i.rollups.firstOrNull { it.localDate == d }
        val resting = if (rows.isNotEmpty()) {
            rows.map { it.bpm }.sorted().take(3).average()
        } else {
            rollup?.restingHr
        }
        val spec = ChartSpec(
            PanelTitle.HEART_RATE,
            ChartStyle.LINE,
            ChartAccent.HR,
            slotSeries(SLOTS_5M, 5, rows.associate { it.slotIndex to it.bpm.toDouble() }),
            ValueUnit.BPM,
            reference = resting,
            xTicks = dayTicks(SLOTS_5M, 5),
            summaryReadout = fmt(rows.takeIf { it.isNotEmpty() }?.map { it.bpm }?.average())
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.RESTING_HR, fmt(resting), ValueUnit.BPM),
                StatItem(
                    StatKey.AVERAGE,
                    fmt(
                        rows.takeIf { it.isNotEmpty() }?.map { it.bpm }?.average() ?: rollup?.hrAvg
                    ),
                    ValueUnit.BPM
                ),
                StatItem(StatKey.HR_MIN, fmt(rows.minOfOrNull { it.bpm } ?: rollup?.hrMin), ValueUnit.BPM),
                StatItem(StatKey.HR_MAX, fmt(rows.maxOfOrNull { it.bpm } ?: rollup?.hrMax), ValueUnit.BPM)
            )
        )
    }

    private fun heartRateRange(dates: List<String>, i: DetailInputs): MetricDetailContent {
        val points = dates.map { d ->
            val rows = i.heartRate.filter { it.localDate == d && it.bpm > 0 }
            val rollup = i.rollups.firstOrNull { it.localDate == d }
            val lo: Double?
            val hi: Double?
            val avg: Double?
            if (rows.isNotEmpty()) {
                lo = rows.minOf { it.bpm }.toDouble()
                hi = rows.maxOf { it.bpm }.toDouble()
                avg = rows.map { it.bpm }.average()
            } else {
                lo = rollup?.hrMin?.toDouble()
                hi = rollup?.hrMax?.toDouble()
                avg = rollup?.hrAvg
            }
            ChartPoint(
                d.substring(5),
                avg,
                low = lo,
                high = hi,
                readout = if (lo != null &&
                    hi != null
                ) {
                    "${fmt(avg)} (${fmt(lo)}–${fmt(hi)})"
                } else {
                    null
                }
            )
        }
        val restings = i.rollups.mapNotNull { it.restingHr }
        val spec = ChartSpec(
            PanelTitle.HEART_RATE,
            ChartStyle.RANGE,
            ChartAccent.HR,
            points,
            ValueUnit.BPM,
            xTicks = dateTicks(dates),
            summaryReadout = fmt(points.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average())
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.RESTING_HR, fmt(restings.takeIf { it.isNotEmpty() }?.average()), ValueUnit.BPM),
                StatItem(
                    StatKey.AVERAGE,
                    fmt(
                        points.mapNotNull {
                            it.value
                        }.takeIf { it.isNotEmpty() }?.average()
                    ),
                    ValueUnit.BPM
                ),
                StatItem(StatKey.HR_MIN, fmt(points.mapNotNull { it.low }.minOrNull()), ValueUnit.BPM),
                StatItem(StatKey.HR_MAX, fmt(points.mapNotNull { it.high }.maxOrNull()), ValueUnit.BPM)
            )
        )
    }

    // ---- Steps -----------------------------------------------------------------------------
    private fun dailySteps(d: String, i: DetailInputs): Int? {
        val summaries = i.activitySummaries.filter { it.localDate == d }
        if (summaries.isNotEmpty()) return summaries.sumOf { it.totalSteps }
        i.rollups.firstOrNull { it.localDate == d }?.steps?.let { return it }
        val a = i.activity15m.filter { it.localDate == d }
        return if (a.isNotEmpty()) a.sumOf { it.steps } else null
    }

    private fun steps(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent {
        val goal = i.stepsGoal.toDouble()
        if (range == DetailRange.D1) {
            val d = dates.first()
            val rows = i.activity15m.filter { it.localDate == d }
            val hourly = rows.groupBy { it.slotIndex / 4 }.mapValues { (_, v) -> v.sumOf { it.steps }.toDouble() }
            val total = dailySteps(d, i)
            val spec = ChartSpec(
                PanelTitle.STEPS,
                ChartStyle.BARS,
                ChartAccent.STEPS,
                slotSeries(24, 60, hourly),
                ValueUnit.STEPS,
                xTicks = dayTicks(24, 60),
                summaryKind = SummaryKind.TOTAL,
                summaryReadout = fmt(total)
            )
            return MetricDetailContent(
                listOf(spec),
                stats = listOf(
                    StatItem(StatKey.STEPS_TOTAL, fmt(total), ValueUnit.STEPS),
                    StatItem(StatKey.GOAL_PCT, total?.let { fmt(it * 100 / i.stepsGoal) }, ValueUnit.PERCENT)
                )
            )
        }
        val daily = dates.map { it to dailySteps(it, i) }
        val points = daily.map { (d, s) -> ChartPoint(d.substring(5), s?.toDouble(), readout = fmt(s)) }
        val present = daily.mapNotNull { it.second }
        val spec = ChartSpec(
            PanelTitle.STEPS, ChartStyle.BARS, ChartAccent.STEPS, points, ValueUnit.STEPS,
            reference = goal, xTicks = dateTicks(dates), summaryKind = SummaryKind.AVERAGE,
            summaryReadout = fmt(present.takeIf { it.isNotEmpty() }?.average())
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.STEPS_TOTAL, fmt(present.takeIf { it.isNotEmpty() }?.sum()), ValueUnit.STEPS),
                StatItem(StatKey.DAILY_AVG, fmt(present.takeIf { it.isNotEmpty() }?.average()), ValueUnit.STEPS),
                StatItem(StatKey.BEST_DAY, fmt(present.maxOrNull()), ValueUnit.STEPS),
                StatItem(StatKey.GOAL_DAYS, present.takeIf { it.isNotEmpty() }?.count { it >= i.stepsGoal }?.toString())
            )
        )
    }

    // ---- Stress & HRV ----------------------------------------------------------------------
    private fun zoneAccent(v: Double): ChartAccent = when (StressZone.forValue(v.roundToInt())) {
        StressZone.RELAXED -> ChartAccent.STRESS_RELAXED
        StressZone.NORMAL -> ChartAccent.STRESS_NORMAL
        StressZone.MEDIUM -> ChartAccent.STRESS_MEDIUM
        StressZone.HIGH -> ChartAccent.STRESS_HIGH
    }

    private fun stressHrv(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent =
        if (range == DetailRange.D1) stressHrvDay(dates.first(), i) else stressHrvRange(dates, i)

    private fun stressHrvDay(d: String, i: DetailInputs): MetricDetailContent {
        val st = i.stress.filter { it.localDate == d && it.stressValue > 0 }
        val hv = i.hrv.filter { it.localDate == d && it.hrvMs > 0 }
        val rollup = i.rollups.firstOrNull { it.localDate == d }
        val stressAvg = st.takeIf { it.isNotEmpty() }?.map { it.stressValue }?.average() ?: rollup?.stressAvg
        val hrvAvg = hv.takeIf { it.isNotEmpty() }?.map { it.hrvMs }?.average() ?: rollup?.hrvAvg
        val relaxed = st.takeIf { it.isNotEmpty() }
            ?.let { rows ->
                rows.count { StressZone.forValue(it.stressValue) == StressZone.RELAXED } * 100.0 /
                    rows.size
            }
            ?: rollup?.stressRelaxedPct?.takeIf { rollup.stressAvg != null }
        return MetricDetailContent(
            listOf(
                ChartSpec(
                    PanelTitle.STRESS, ChartStyle.BARS, ChartAccent.STRESS_NORMAL,
                    slotSeries(
                        SLOTS_30M,
                        30,
                        st.associate {
                            it.slotIndex to it.stressValue.toDouble()
                        },
                        ::zoneAccent
                    ),
                    ValueUnit.POINTS,
                    xTicks = dayTicks(
                        SLOTS_30M,
                        30
                    ),
                    yMin = 0.0, yMax = 100.0, summaryReadout = fmt(stressAvg)
                ),
                ChartSpec(
                    PanelTitle.HRV,
                    ChartStyle.LINE,
                    ChartAccent.HRV,
                    slotSeries(SLOTS_30M, 30, hv.associate { it.slotIndex to it.hrvMs.toDouble() }),
                    ValueUnit.MS,
                    xTicks = dayTicks(SLOTS_30M, 30),
                    summaryReadout = fmt(hrvAvg)
                )
            ),
            stats = listOf(
                StatItem(StatKey.STRESS_AVG, fmt(stressAvg), ValueUnit.POINTS),
                StatItem(StatKey.RELAXED_PCT, fmt(relaxed), ValueUnit.PERCENT),
                StatItem(StatKey.HRV_AVG, fmt(hrvAvg), ValueUnit.MS)
            )
        )
    }

    private fun stressHrvRange(dates: List<String>, i: DetailInputs): MetricDetailContent {
        val stressPts = mutableListOf<ChartPoint>()
        val hrvPts = mutableListOf<ChartPoint>()
        dates.forEach { d ->
            val rollup = i.rollups.firstOrNull { it.localDate == d }
            val st = i.stress.filter { it.localDate == d && it.stressValue > 0 }
            val hv = i.hrv.filter { it.localDate == d && it.hrvMs > 0 }
            val sAvg = rollup?.stressAvg ?: st.takeIf { it.isNotEmpty() }?.map { it.stressValue }?.average()
            val hAvg = rollup?.hrvAvg ?: hv.takeIf { it.isNotEmpty() }?.map { it.hrvMs }?.average()
            stressPts += ChartPoint(d.substring(5), sAvg, accent = sAvg?.let(::zoneAccent), readout = fmt(sAvg))
            hrvPts += ChartPoint(d.substring(5), hAvg, readout = fmt(hAvg))
        }
        val relaxedList = i.rollups.filter { it.stressAvg != null }.map { it.stressRelaxedPct }
        return MetricDetailContent(
            listOf(
                ChartSpec(
                    PanelTitle.STRESS, ChartStyle.BARS, ChartAccent.STRESS_NORMAL, stressPts, ValueUnit.POINTS,
                    xTicks = dateTicks(dates), yMin = 0.0, yMax = 100.0,
                    summaryReadout = fmt(stressPts.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average())
                ),
                ChartSpec(
                    PanelTitle.HRV,
                    ChartStyle.LINE,
                    ChartAccent.HRV,
                    hrvPts,
                    ValueUnit.MS,
                    xTicks = dateTicks(dates),
                    summaryReadout = fmt(hrvPts.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average())
                )
            ),
            stats = listOf(
                StatItem(
                    StatKey.STRESS_AVG,
                    fmt(
                        stressPts.mapNotNull {
                            it.value
                        }.takeIf { it.isNotEmpty() }?.average()
                    ),
                    ValueUnit.POINTS
                ),
                StatItem(
                    StatKey.RELAXED_PCT,
                    fmt(
                        relaxedList.takeIf {
                            it.isNotEmpty()
                        }?.average()
                    ),
                    ValueUnit.PERCENT
                ),
                StatItem(
                    StatKey.HRV_AVG,
                    fmt(
                        hrvPts.mapNotNull {
                            it.value
                        }.takeIf { it.isNotEmpty() }?.average()
                    ),
                    ValueUnit.MS
                )
            )
        )
    }

    // ---- SpO2 ------------------------------------------------------------------------------
    private fun spo2(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent {
        val points = if (range == DetailRange.D1) {
            val rows = i.spo2.filter {
                it.localDate == dates.first() && it.minSpo2 > 0 && it.maxSpo2 > 0
            }.associateBy { it.hourIndex }
            (0 until 24).map { h ->
                val r = rows[h]
                ChartPoint(
                    slotLabel(h, 60),
                    r?.let { (it.minSpo2 + it.maxSpo2) / 2.0 },
                    low = r?.minSpo2?.toDouble(),
                    high = r?.maxSpo2?.toDouble(),
                    readout = r?.let { "${it.minSpo2}–${it.maxSpo2}" }
                )
            }
        } else {
            dates.map { d ->
                val rows = i.spo2.filter { it.localDate == d && it.minSpo2 > 0 && it.maxSpo2 > 0 }
                val rollup = i.rollups.firstOrNull { it.localDate == d }
                val lo: Double?
                val hi: Double?
                val mid: Double?
                if (rows.isNotEmpty()) {
                    lo = rows.minOf { it.minSpo2 }.toDouble()
                    hi = rows.maxOf { it.maxSpo2 }.toDouble()
                    mid = rows.map { (it.minSpo2 + it.maxSpo2) / 2.0 }.average()
                } else if (rollup?.spo2Min != null && rollup.spo2Max != null) {
                    lo = rollup.spo2Min.toDouble()
                    hi = rollup.spo2Max.toDouble()
                    mid = (lo + hi) / 2.0
                } else {
                    lo = null
                    hi = null
                    mid = null
                }
                ChartPoint(
                    d.substring(5),
                    mid,
                    low = lo,
                    high = hi,
                    readout = if (lo !=
                        null
                    ) {
                        "${fmt(mid)} (${fmt(lo)}–${fmt(hi)})"
                    } else {
                        null
                    }
                )
            }
        }
        val ticks = if (range == DetailRange.D1) dayTicks(24, 60) else dateTicks(dates)
        val avg = points.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average()
        val spec = ChartSpec(
            PanelTitle.SPO2, ChartStyle.RANGE, ChartAccent.SPO2, points, ValueUnit.PERCENT,
            reference = SPO2_DIP, xTicks = ticks, yMin = 80.0, yMax = 100.0, summaryReadout = fmt(avg)
        )
        return MetricDetailContent(
            listOf(spec),
            stats = listOf(
                StatItem(StatKey.AVERAGE, fmt(avg), ValueUnit.PERCENT),
                StatItem(StatKey.SPO2_MIN, fmt(points.mapNotNull { it.low }.minOrNull()), ValueUnit.PERCENT),
                StatItem(StatKey.SPO2_MAX, fmt(points.mapNotNull { it.high }.maxOrNull()), ValueUnit.PERCENT)
            )
        )
    }

    // ---- Sleep -----------------------------------------------------------------------------
    private fun sleep(range: DetailRange, dates: List<String>, i: DetailInputs): MetricDetailContent {
        if (range == DetailRange.D1) return sleepDay(dates.first(), i)
        val perDay = dates.map { d ->
            val sessions = SleepSessionMerger.merge(i.sleep.filter { it.session.localDate == d })
                .map { it.session }
                .filter { !it.isNap }
                .sortedBy { it.startTsUtc }
            val rollup = i.rollups.firstOrNull { it.localDate == d }
            val noteMin = resolveEffectiveNoteSleepMin(sessions, rollup, i.notes.firstOrNull { it.localDate == d })
            when {
                rollup?.sleepTotalMin != null -> listOf(
                    rollup.sleepDeepMin,
                    rollup.sleepRemMin,
                    rollup.sleepLightMin,
                    rollup.sleepAwakeMin
                ).map { (it ?: 0).toDouble() } to (noteMin ?: rollup.sleepTotalMin)
                sessions.isNotEmpty() -> listOf(
                    sessions.sumOf { it.deepMin },
                    sessions.sumOf { it.remMin },
                    sessions.sumOf { it.lightMin },
                    sessions.sumOf { it.awakeMin }
                ).map { it.toDouble() } to (noteMin ?: sessions.sumOf { it.totalMin })
                noteMin != null -> listOf(0.0, 0.0, noteMin.toDouble(), 0.0) to noteMin
                else -> null
            }
        }
        val points = dates.mapIndexed { idx, d ->
            val entry = perDay[idx]
            ChartPoint(
                d.substring(5),
                entry?.second?.toDouble(),
                stack = entry?.first,
                readout = entry?.second?.let(::formatDuration)
            )
        }
        val present = perDay.filterNotNull()
        fun avgOf(idx: Int) = present.takeIf { it.isNotEmpty() }?.map { it.first[idx] }?.average()?.roundToInt()
        val avgTotal = present.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.roundToInt()
        val spec = ChartSpec(
            PanelTitle.SLEEP,
            ChartStyle.STACKED,
            ChartAccent.SLEEP_LIGHT,
            points,
            ValueUnit.MINUTES,
            xTicks = dateTicks(dates),
            stackAccents = listOf(
                ChartAccent.SLEEP_DEEP,
                ChartAccent.SLEEP_REM,
                ChartAccent.SLEEP_LIGHT,
                ChartAccent.SLEEP_AWAKE
            ),
            summaryReadout = avgTotal?.let(::formatDuration)
        )
        return MetricDetailContent(listOf(spec), stats = sleepStats(avgTotal, avgOf(0), avgOf(1), avgOf(2), avgOf(3)))
    }

    private fun sleepStats(total: Int?, deep: Int?, rem: Int?, light: Int?, awake: Int?) = listOf(
        StatItem(StatKey.SLEEP_TOTAL, total?.let(::formatDuration)),
        StatItem(StatKey.SLEEP_DEEP, deep?.let(::formatDuration)),
        StatItem(StatKey.SLEEP_REM, rem?.let(::formatDuration)),
        StatItem(StatKey.SLEEP_LIGHT, light?.let(::formatDuration)),
        StatItem(StatKey.SLEEP_AWAKE, awake?.let(::formatDuration))
    )

    private fun sleepDay(date: String, i: DetailInputs): MetricDetailContent {
        val sessions = SleepSessionMerger.merge(i.sleep.filter { it.session.localDate == date })
            .sortedBy { it.session.startTsUtc }
        val rollup = i.rollups.firstOrNull { it.localDate == date }
        val main = sessions.filter { !it.session.isNap }
        val noteMin = resolveEffectiveNoteSleepMin(
            sessions = main.map { it.session },
            rollup = rollup,
            note = i.notes.firstOrNull { it.localDate == date }
        )
        val stats = if (main.isNotEmpty()) {
            sleepStats(
                noteMin ?: main.sumOf { it.session.totalMin },
                main.sumOf { it.session.deepMin },
                main.sumOf { it.session.remMin },
                main.sumOf { it.session.lightMin },
                main.sumOf { it.session.awakeMin }
            )
        } else {
            sleepStats(
                noteMin ?: rollup?.sleepTotalMin,
                rollup?.sleepDeepMin,
                rollup?.sleepRemMin,
                rollup?.sleepLightMin,
                rollup?.sleepAwakeMin
            )
        }
        val segs = sessions.flatMap { it.segments }
        if (segs.isEmpty()) return MetricDetailContent(emptyList(), null, stats)
        val origin = segs.minOf { it.startTsUtc }
        val end = segs.maxOf { it.startTsUtc + it.durationMin * 60L }
        val tz = sessions.first().session.tzOffsetMin
        val blocks = segs.map { seg ->
            val stage = when (seg.stage.lowercase(Locale.US)) {
                "deep" -> HypStage.DEEP
                "rem" -> HypStage.REM
                "awake" -> HypStage.AWAKE
                "nap" -> HypStage.NAP
                else -> HypStage.LIGHT
            }
            HypBlock(stage, ((seg.startTsUtc - origin) / 60).toInt(), seg.durationMin)
        }
        fun clock(ts: Long): String {
            val t = java.time.Instant.ofEpochSecond(
                ts
            ).atOffset(java.time.ZoneOffset.ofTotalSeconds(tz * 60)).toLocalTime()
            return String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
        }
        return MetricDetailContent(
            hypnogram = HypnogramSpec(
                blocks,
                ((end - origin) / 60).toInt().coerceAtLeast(1),
                clock(origin),
                clock(end)
            ),
            stats = stats
        )
    }

    // ---- Body weight & BMI -----------------------------------------------------------------
    private fun body(dates: List<String>, i: DetailInputs): MetricDetailContent {
        val imperial = i.unitSystem == UnitSystem.IMPERIAL
        fun conv(kg: Double) = if (imperial) UnitFormatter.kgToLb(kg) else kg
        val latestPerDate = i.weightsDesc.groupBy { it.localDate }.mapValues { (_, v) -> v.first() }
        val weightPts = dates.map { d ->
            val w = latestPerDate[d]?.weightKg?.let(::conv)
            ChartPoint(d.substring(5), w, readout = fmt(w, 1))
        }
        val bmiPts = dates.map { d ->
            val bmi = BodyMetricsCalculator.computeBmi(latestPerDate[d]?.weightKg, i.heightCm)
            ChartPoint(d.substring(5), bmi, readout = fmt(bmi, 1))
        }
        val unit = if (imperial) ValueUnit.LB else ValueUnit.KG
        val ticks = dateTicks(dates)
        val latest = i.weightsDesc.firstOrNull()
        val latestBmi = BodyMetricsCalculator.computeBmi(latest?.weightKg, i.heightCm)
        val delta = BodyMetricsCalculator.computeWeightDelta30dKg(i.weightsDesc)?.let(::conv)
        val inRange = weightPts.mapNotNull { it.value }
        val panels = mutableListOf(
            ChartSpec(
                PanelTitle.WEIGHT, ChartStyle.LINE, ChartAccent.WEIGHT, weightPts, unit, xTicks = ticks,
                connectGaps = true, showMarkers = true, summaryKind = SummaryKind.LATEST,
                summaryReadout = fmt(
                    inRange.lastOrNull(),
                    1
                )
            )
        )
        if (bmiPts.any { it.value != null }) {
            panels += ChartSpec(
                PanelTitle.BMI, ChartStyle.LINE, ChartAccent.BMI, bmiPts, ValueUnit.BMI, xTicks = ticks,
                connectGaps = true, showMarkers = true, summaryKind = SummaryKind.LATEST,
                summaryReadout = fmt(bmiPts.mapNotNull { it.value }.lastOrNull(), 1)
            )
        }
        return MetricDetailContent(
            panels,
            stats = listOf(
                StatItem(StatKey.WEIGHT_LATEST, fmt(latest?.weightKg?.let(::conv), 1), unit),
                StatItem(StatKey.BMI, fmt(latestBmi, 1), ValueUnit.BMI),
                StatItem(StatKey.DELTA_30D, delta?.let { (if (it > 0) "+" else "") + fmt(it, 1) }, unit)
            )
        )
    }
}

private const val MINUTES_PER_DAY = 24 * 60

private fun formatLocalHhmm(tsUtc: Long, tzOffsetMin: Int): String {
    val time = Instant.ofEpochSecond(tsUtc).atOffset(ZoneOffset.ofTotalSeconds(tzOffsetMin * 60)).toLocalTime()
    return DailyNoteCodec.formatHhmm(time.hour, time.minute)
}

private fun formatDecimalHour(hour: Double): String {
    val totalMin = ((hour * 60).roundToInt() % MINUTES_PER_DAY + MINUTES_PER_DAY) % MINUTES_PER_DAY
    return DailyNoteCodec.formatHhmm(totalMin / 60, totalMin % 60)
}

private fun resolveEffectiveNoteSleepMin(
    sessions: List<com.watchcompanion.app.data.local.entity.SleepSessionEntity>,
    rollup: DailyRollupEntity?,
    note: DailyNoteEntity?
): Int? {
    val watchStart = sessions.firstOrNull()?.let { formatLocalHhmm(it.startTsUtc, it.tzOffsetMin) }
        ?: rollup?.bedtimeHour?.let(::formatDecimalHour)
    val watchEnd = sessions.lastOrNull()?.let { formatLocalHhmm(it.endTsUtc, it.tzOffsetMin) }
        ?: rollup?.waketimeHour?.let(::formatDecimalHour)
    return DailyNoteCodec.resolveEffectiveSleep(
        noteStart = note?.actualSleepStart,
        noteEnd = note?.actualSleepEnd,
        watchStart = watchStart,
        watchEnd = watchEnd
    )?.durationMin
}
