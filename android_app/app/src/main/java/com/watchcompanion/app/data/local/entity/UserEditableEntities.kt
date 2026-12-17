package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "daily_notes",
    primaryKeys = ["user_id", "local_date"],
    indices = [
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class DailyNoteEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "actual_sleep_start")
    val actualSleepStart: String? = null,
    @ColumnInfo(name = "actual_sleep_end")
    val actualSleepEnd: String? = null,
    @ColumnInfo(name = "actual_sleep_quality")
    val actualSleepQuality: Int? = null,
    @ColumnInfo(name = "nap_windows_json")
    val napWindowsJson: String? = null,
    @ColumnInfo(name = "tags_json")
    val tagsJson: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "body_weight_logs",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "local_date", "measured_ts_utc"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class BodyWeightEntity(
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "measured_ts_utc")
    val measuredTsUtc: Long,
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double,
    @ColumnInfo(name = "bmi")
    val bmi: Double? = null,
    @ColumnInfo(name = "body_fat_pct")
    val bodyFatPct: Double? = null,
    @ColumnInfo(name = "source")
    val source: String = "manual",
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String? = null,
    @ColumnInfo(name = "scale_slot_index")
    val scaleSlotIndex: Int? = null,
    @ColumnInfo(name = "skeletal_muscle_pct")
    val skeletalMusclePct: Double? = null,
    @ColumnInfo(name = "visceral_fat_level")
    val visceralFatLevel: Double? = null,
    @ColumnInfo(name = "bmr_kcal")
    val bmrKcal: Int? = null,
    @ColumnInfo(name = "body_age_years")
    val bodyAgeYears: Int? = null,
    @ColumnInfo(name = "subcutaneous_fat_pct")
    val subcutaneousFatPct: Double? = null,
    @ColumnInfo(name = "skeletal_muscle_arms_pct")
    val skeletalMuscleArmsPct: Double? = null,
    @ColumnInfo(name = "skeletal_muscle_trunk_pct")
    val skeletalMuscleTrunkPct: Double? = null,
    @ColumnInfo(name = "skeletal_muscle_legs_pct")
    val skeletalMuscleLegsPct: Double? = null,
    @ColumnInfo(name = "subcutaneous_fat_arms_pct")
    val subcutaneousFatArmsPct: Double? = null,
    @ColumnInfo(name = "subcutaneous_fat_trunk_pct")
    val subcutaneousFatTrunkPct: Double? = null,
    @ColumnInfo(name = "subcutaneous_fat_legs_pct")
    val subcutaneousFatLegsPct: Double? = null,
    @ColumnInfo(name = "ratings_json")
    val ratingsJson: String? = null,
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "body_height_logs",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "local_date", "measured_ts_utc"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class BodyHeightEntity(
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "measured_ts_utc")
    val measuredTsUtc: Long,
    @ColumnInfo(name = "height_cm")
    val heightCm: Double,
    @ColumnInfo(name = "source")
    val source: String = "manual",
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "desired_device_configs",
    primaryKeys = ["device_mac", "config_key"],
    indices = [
        Index(value = ["device_mac", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class DesiredDeviceConfigEntity(
    @ColumnInfo(name = "device_mac")
    val deviceMac: String,
    @ColumnInfo(name = "config_key")
    val configKey: String,
    @ColumnInfo(name = "config_json")
    val configJson: String,
    @ColumnInfo(name = "applied_utc")
    val appliedUtc: Long? = null,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc")
    val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)
