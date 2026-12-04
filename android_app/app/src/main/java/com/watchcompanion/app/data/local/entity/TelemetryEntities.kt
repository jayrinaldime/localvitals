package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "heart_rate_5m",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "slot_index"],
    indices = [
        Index(value = ["user_id", "local_date", "slot_index"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class HeartRate5mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "slot_index")
    val slotIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "bpm")
    val bpm: Int,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "activity_15m",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "slot_index"],
    indices = [
        Index(value = ["user_id", "local_date", "slot_index"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class Activity15mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "slot_index")
    val slotIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "steps")
    val steps: Int,
    @ColumnInfo(name = "calories")
    val calories: Int,
    @ColumnInfo(name = "distance_m")
    val distanceM: Int,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "daily_activity_summary",
    primaryKeys = ["user_id", "source_device_mac", "local_date"],
    indices = [
        Index(value = ["user_id", "local_date"]),
        Index(value = ["sync_state"])
    ]
)
data class DailyActivitySummaryEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "total_steps")
    val totalSteps: Int,
    @ColumnInfo(name = "running_steps")
    val runningSteps: Int,
    @ColumnInfo(name = "calories")
    val calories: Int,
    @ColumnInfo(name = "distance_m")
    val distanceM: Int,
    @ColumnInfo(name = "active_seconds")
    val activeSeconds: Int,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "spo2_hourly",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "hour_index"],
    indices = [
        Index(value = ["user_id", "local_date"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class Spo2HourlyEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "hour_index")
    val hourIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "min_spo2")
    val minSpo2: Int,
    @ColumnInfo(name = "max_spo2")
    val maxSpo2: Int,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "stress_30m",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "slot_index"],
    indices = [
        Index(value = ["user_id", "local_date"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class Stress30mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "slot_index")
    val slotIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "stress_value")
    val stressValue: Int,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "hrv_30m",
    primaryKeys = ["user_id", "source_device_mac", "local_date", "slot_index"],
    indices = [
        Index(value = ["user_id", "local_date"]),
        Index(value = ["user_id", "bucket_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class Hrv30mEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "slot_index")
    val slotIndex: Int,
    @ColumnInfo(name = "bucket_ts_utc")
    val bucketTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "hrv_ms")
    val hrvMs: Int,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "sleep_sessions",
    indices = [
        Index(
            value = ["user_id", "source_device_mac", "is_nap", "start_ts_utc"],
            unique = true
        ),
        Index(value = ["user_id", "local_date"]),
        Index(value = ["sync_state"])
    ]
)
data class SleepSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_key")
    val sessionKey: String,
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "is_nap")
    val isNap: Boolean,
    @ColumnInfo(name = "start_ts_utc")
    val startTsUtc: Long,
    @ColumnInfo(name = "end_ts_utc")
    val endTsUtc: Long,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "total_min")
    val totalMin: Int,
    @ColumnInfo(name = "deep_min")
    val deepMin: Int,
    @ColumnInfo(name = "light_min")
    val lightMin: Int,
    @ColumnInfo(name = "rem_min")
    val remMin: Int,
    @ColumnInfo(name = "awake_min")
    val awakeMin: Int,
    @ColumnInfo(name = "protocol_version")
    val protocolVersion: String? = null,
    @ColumnInfo(name = "segments_sha256")
    val segmentsSha256: String? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
) {
    companion object {
        fun buildSessionKey(userId: Long, sourceDeviceMac: String, isNap: Boolean, startTsUtc: Long): String =
            "$userId|$sourceDeviceMac|${if (isNap) 1 else 0}|$startTsUtc"
    }
}

@Entity(
    tableName = "sleep_segments",
    primaryKeys = ["session_key", "seq_index"],
    foreignKeys = [
        ForeignKey(
            entity = SleepSessionEntity::class,
            parentColumns = ["session_key"],
            childColumns = ["session_key"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["session_key"])]
)
data class SleepSegmentEntity(
    @ColumnInfo(name = "session_key")
    val sessionKey: String,
    @ColumnInfo(name = "seq_index")
    val seqIndex: Int,
    @ColumnInfo(name = "stage")
    val stage: String,
    @ColumnInfo(name = "raw_stage_code")
    val rawStageCode: Int,
    @ColumnInfo(name = "start_ts_utc")
    val startTsUtc: Long,
    @ColumnInfo(name = "duration_min")
    val durationMin: Int
)

@Entity(
    tableName = "point_measurements",
    primaryKeys = ["user_id", "source_device_mac", "metric_type", "measured_ts_utc", "source"],
    indices = [
        Index(value = ["user_id", "metric_type", "measured_ts_utc"]),
        Index(value = ["user_id", "local_date"]),
        Index(value = ["sync_state"])
    ]
)
data class PointMeasurementEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String,
    @ColumnInfo(name = "metric_type")
    val metricType: String,
    @ColumnInfo(name = "measured_ts_utc")
    val measuredTsUtc: Long,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int,
    @ColumnInfo(name = "value")
    val value: Double,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "battery_readings",
    primaryKeys = ["device_mac", "recorded_ts_utc"],
    indices = [
        Index(value = ["device_mac", "recorded_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class BatteryReadingEntity(
    @ColumnInfo(name = "device_mac")
    val deviceMac: String,
    @ColumnInfo(name = "recorded_ts_utc")
    val recordedTsUtc: Long,
    @ColumnInfo(name = "level_pct")
    val levelPct: Int,
    @ColumnInfo(name = "is_charging")
    val isCharging: Boolean,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(
    tableName = "device_configs",
    primaryKeys = ["device_mac", "config_key"],
    indices = [Index(value = ["sync_state"])]
)
data class DeviceConfigEntity(
    @ColumnInfo(name = "device_mac")
    val deviceMac: String,
    @ColumnInfo(name = "config_key")
    val configKey: String,
    @ColumnInfo(name = "config_json")
    val configJson: String,
    @ColumnInfo(name = "raw_hex")
    val rawHex: String? = null,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)
