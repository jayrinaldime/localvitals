package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "heart_rate_1m",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "minute_index"],
    indices = [
        Index(value = ["user_id", "local_date", "minute_index"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class HeartRate1mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "minute_index")
    val minuteIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "avg_bpm")
    val avgBpm: Int,
    @ColumnInfo(name = "min_bpm")
    val minBpm: Int,
    @ColumnInfo(name = "max_bpm")
    val maxBpm: Int,
    @ColumnInfo(name = "sample_count")
    val sampleCount: Int = 1,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "skin_temperature_1m",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "minute_index"],
    indices = [
        Index(value = ["user_id", "local_date", "minute_index"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class SkinTemperature1mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "minute_index")
    val minuteIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "temp_c")
    val tempC: Double,
    @ColumnInfo(name = "flags")
    val flags: Int = 0,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "sleep_respiratory_rate",
    primaryKeys = ["user_id", "source_device_mac", "measured_ts_utc"],
    indices = [
        Index(value = ["user_id", "local_date", "measured_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class SleepRespiratoryRateEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "measured_ts_utc")
    val measuredTsUtc: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int = 0,
    @ColumnInfo(name = "breaths_per_min")
    val breathsPerMin: Double,
    @ColumnInfo(name = "is_event")
    val isEvent: Boolean = false,
    @ColumnInfo(name = "snr")
    val snr: Int? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "daily_readiness_metrics",
    primaryKeys = ["user_id", "source_device_mac", "local_date"],
    indices = [
        Index(value = ["user_id", "local_date"]),
        Index(value = ["sync_state"])
    ]
)
data class DailyReadinessMetricEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "resting_hr_bpm")
    val restingHrBpm: Int? = null,
    @ColumnInfo(name = "max_exercise_hr_bpm")
    val maxExerciseHrBpm: Int? = null,
    @ColumnInfo(name = "pai_score")
    val paiScore: Double? = null,
    @ColumnInfo(name = "biocharge_score")
    val biochargeScore: Int? = null,
    @ColumnInfo(name = "overnight_hrv_rmssd")
    val overnightHrvRmssd: Double? = null,
    @ColumnInfo(name = "overnight_hrv_sdnn")
    val overnightHrvSdnn: Double? = null,
    @ColumnInfo(name = "osa_odi")
    val osaOdi: Double? = null,
    @ColumnInfo(name = "osa_score")
    val osaScore: Int? = null,
    @ColumnInfo(name = "afib_event_count")
    val afibEventCount: Int = 0,
    @ColumnInfo(name = "avg_skin_temp_c")
    val avgSkinTempC: Double? = null,
    @ColumnInfo(name = "skin_temp_delta_c")
    val skinTempDeltaC: Double? = null,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "device_alarms",
    primaryKeys = ["device_mac", "alarm_slot"],
    indices = [
        Index(value = ["sync_state"])
    ]
)
data class DeviceAlarmEntity(
    @ColumnInfo(name = "device_mac")
    val deviceMac: String,
    @ColumnInfo(name = "alarm_slot")
    val alarmSlot: Int,
    @ColumnInfo(name = "hour")
    val hour: Int,
    @ColumnInfo(name = "minute")
    val minute: Int,
    @ColumnInfo(name = "repeat_mask")
    val repeatMask: Int = 0,
    @ColumnInfo(name = "enabled")
    val enabled: Boolean = true,
    @ColumnInfo(name = "snooze")
    val snooze: Boolean = false,
    @ColumnInfo(name = "title")
    val title: String = "",
    @ColumnInfo(name = "desired_state_json")
    val desiredStateJson: String? = null,
    @ColumnInfo(name = "applied_utc")
    val appliedUtc: Long? = null,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)
