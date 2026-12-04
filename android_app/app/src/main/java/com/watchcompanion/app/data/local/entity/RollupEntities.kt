package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "energy_scores_5m",
    primaryKeys = ["user_id", "local_date", "slot_index"],
    indices = [Index(value = ["user_id", "local_date"])]
)
data class EnergyScore5mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "slot_index")
    val slotIndex: Int,
    @ColumnInfo(name = "score")
    val score: Int,
    @ColumnInfo(name = "delta")
    val delta: Double,
    @ColumnInfo(name = "driver")
    val driver: String,
    @ColumnInfo(name = "computed_utc")
    val computedUtc: Long
)

@Entity(
    tableName = "daily_rollups",
    primaryKeys = ["user_id", "local_date"],
    indices = [Index(value = ["user_id", "local_date"])]
)
data class DailyRollupEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "wear_coverage_pct")
    val wearCoveragePct: Double = 0.0,
    @ColumnInfo(name = "is_complete")
    val isComplete: Boolean = false,
    @ColumnInfo(name = "steps")
    val steps: Int? = null,
    @ColumnInfo(name = "running_steps")
    val runningSteps: Int? = null,
    @ColumnInfo(name = "calories")
    val calories: Int? = null,
    @ColumnInfo(name = "distance_m")
    val distanceM: Int? = null,
    @ColumnInfo(name = "active_seconds")
    val activeSeconds: Int? = null,
    @ColumnInfo(name = "hr_min")
    val hrMin: Int? = null,
    @ColumnInfo(name = "hr_avg")
    val hrAvg: Double? = null,
    @ColumnInfo(name = "hr_max")
    val hrMax: Int? = null,
    @ColumnInfo(name = "resting_hr")
    val restingHr: Double? = null,
    @ColumnInfo(name = "hrv_avg")
    val hrvAvg: Double? = null,
    @ColumnInfo(name = "overnight_hrv")
    val overnightHrv: Double? = null,
    @ColumnInfo(name = "stress_avg")
    val stressAvg: Double? = null,
    @ColumnInfo(name = "stress_relaxed_pct")
    val stressRelaxedPct: Double = 0.0,
    @ColumnInfo(name = "stress_normal_pct")
    val stressNormalPct: Double = 0.0,
    @ColumnInfo(name = "stress_medium_pct")
    val stressMediumPct: Double = 0.0,
    @ColumnInfo(name = "stress_high_pct")
    val stressHighPct: Double = 0.0,
    @ColumnInfo(name = "spo2_min")
    val spo2Min: Int? = null,
    @ColumnInfo(name = "spo2_max")
    val spo2Max: Int? = null,
    @ColumnInfo(name = "sleep_total_min")
    val sleepTotalMin: Int? = null,
    @ColumnInfo(name = "sleep_deep_min")
    val sleepDeepMin: Int? = null,
    @ColumnInfo(name = "sleep_light_min")
    val sleepLightMin: Int? = null,
    @ColumnInfo(name = "sleep_rem_min")
    val sleepRemMin: Int? = null,
    @ColumnInfo(name = "sleep_awake_min")
    val sleepAwakeMin: Int? = null,
    @ColumnInfo(name = "sleep_efficiency_pct")
    val sleepEfficiencyPct: Double? = null,
    @ColumnInfo(name = "sleep_source")
    val sleepSource: String? = null,
    @ColumnInfo(name = "watch_sleep_total_min")
    val watchSleepTotalMin: Int? = null,
    @ColumnInfo(name = "bedtime_hour")
    val bedtimeHour: Double? = null,
    @ColumnInfo(name = "waketime_hour")
    val waketimeHour: Double? = null,
    @ColumnInfo(name = "energy_peak")
    val energyPeak: Int? = null,
    @ColumnInfo(name = "energy_min")
    val energyMin: Int? = null,
    @ColumnInfo(name = "energy_end")
    val energyEnd: Int? = null
)
