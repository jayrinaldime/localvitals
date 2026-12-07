package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "workout_exercises",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "name"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutExerciseEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "muscle_group")
    val muscleGroup: String,
    @ColumnInfo(name = "target_muscle")
    val targetMuscle: String? = null,
    @ColumnInfo(name = "equipment_type")
    val equipmentType: String = "machine",
    @ColumnInfo(name = "weight_basis")
    val weightBasis: String = "total",
    @ColumnInfo(name = "machine_notes")
    val machineNotes: String = "",
    @ColumnInfo(name = "form_cues")
    val formCues: String = "",
    @ColumnInfo(name = "demo_video_url")
    val demoVideoUrl: String? = null,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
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
    tableName = "workout_plans",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutPlanEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "workout_type")
    val workoutType: String = "strength",
    @ColumnInfo(name = "goal")
    val goal: String = "general_fitness",
    @ColumnInfo(name = "goal_description")
    val goalDescription: String = "",
    @ColumnInfo(name = "source")
    val source: String = "manual",
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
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
    tableName = "workout_plan_items",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "plan_client_uuid"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutPlanItemEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "plan_client_uuid")
    val planClientUuid: String,
    @ColumnInfo(name = "exercise_client_uuid")
    val exerciseClientUuid: String,
    @ColumnInfo(name = "exercise_order")
    val exerciseOrder: Int = 0,
    @ColumnInfo(name = "purpose")
    val purpose: String = "",
    @ColumnInfo(name = "target_sets")
    val targetSets: Int? = null,
    @ColumnInfo(name = "target_reps_min")
    val targetRepsMin: Int? = null,
    @ColumnInfo(name = "target_reps_max")
    val targetRepsMax: Int? = null,
    @ColumnInfo(name = "target_weight_kg")
    val targetWeightKg: Double? = null,
    @ColumnInfo(name = "rest_sec")
    val restSec: Int? = null,
    @ColumnInfo(name = "target_duration_sec")
    val targetDurationSec: Int? = null,
    @ColumnInfo(name = "target_distance_m")
    val targetDistanceM: Int? = null,
    @ColumnInfo(name = "target_hr_zone")
    val targetHrZone: Int? = null,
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
    tableName = "workout_schedule",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutScheduleEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "schedule_type")
    val scheduleType: String = "weekly",
    @ColumnInfo(name = "day_of_week")
    val dayOfWeek: Int? = null,
    @ColumnInfo(name = "local_date")
    val localDate: String? = null,
    @ColumnInfo(name = "plan_client_uuid")
    val planClientUuid: String? = null,
    @ColumnInfo(name = "slot_order")
    val slotOrder: Int = 0,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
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
    tableName = "workout_sessions",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "local_date", "start_ts_utc"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutSessionEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "plan_client_uuid")
    val planClientUuid: String? = null,
    @ColumnInfo(name = "source_device_mac")
    val sourceDeviceMac: String? = null,
    @ColumnInfo(name = "local_date")
    val localDate: String,
    @ColumnInfo(name = "tz_offset_min")
    val tzOffsetMin: Int = 0,
    @ColumnInfo(name = "workout_type")
    val workoutType: String = "strength",
    @ColumnInfo(name = "workout_subtype")
    val workoutSubtype: String = "gym",
    @ColumnInfo(name = "title")
    val title: String = "",
    @ColumnInfo(name = "start_ts_utc")
    val startTsUtc: Long,
    @ColumnInfo(name = "end_ts_utc")
    val endTsUtc: Long? = null,
    @ColumnInfo(name = "active_duration_sec")
    val activeDurationSec: Int = 0,
    @ColumnInfo(name = "calories_burned")
    val caloriesBurned: Double? = null,
    @ColumnInfo(name = "calories_source")
    val caloriesSource: String = "estimated",
    @ColumnInfo(name = "distance_m")
    val distanceM: Int? = null,
    @ColumnInfo(name = "avg_speed_kmh")
    val avgSpeedKmh: Double? = null,
    @ColumnInfo(name = "avg_incline_pct")
    val avgInclinePct: Double? = null,
    @ColumnInfo(name = "avg_hr_bpm")
    val avgHrBpm: Int? = null,
    @ColumnInfo(name = "max_hr_bpm")
    val maxHrBpm: Int? = null,
    @ColumnInfo(name = "min_hr_bpm")
    val minHrBpm: Int? = null,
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
    tableName = "workout_session_items",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "session_client_uuid"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutSessionItemEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "session_client_uuid")
    val sessionClientUuid: String,
    @ColumnInfo(name = "exercise_client_uuid")
    val exerciseClientUuid: String,
    @ColumnInfo(name = "plan_item_client_uuid")
    val planItemClientUuid: String? = null,
    @ColumnInfo(name = "item_type")
    val itemType: String = "strength",
    @ColumnInfo(name = "status")
    val status: String = "pending",
    @ColumnInfo(name = "planned_order")
    val plannedOrder: Int = 0,
    @ColumnInfo(name = "execution_order")
    val executionOrder: Int? = null,
    @ColumnInfo(name = "started_ts_utc")
    val startedTsUtc: Long? = null,
    @ColumnInfo(name = "completed_ts_utc")
    val completedTsUtc: Long? = null,
    @ColumnInfo(name = "duration_sec")
    val durationSec: Int? = null,
    @ColumnInfo(name = "distance_m")
    val distanceM: Int? = null,
    @ColumnInfo(name = "calories_burned")
    val caloriesBurned: Double? = null,
    @ColumnInfo(name = "avg_speed_kmh")
    val avgSpeedKmh: Double? = null,
    @ColumnInfo(name = "avg_incline_pct")
    val avgInclinePct: Double? = null,
    @ColumnInfo(name = "avg_hr_bpm")
    val avgHrBpm: Int? = null,
    @ColumnInfo(name = "max_hr_bpm")
    val maxHrBpm: Int? = null,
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
    tableName = "workout_sets",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "session_client_uuid"]),
        Index(value = ["user_id", "session_item_client_uuid"]),
        Index(value = ["user_id", "exercise_client_uuid"]),
        Index(value = ["user_id", "deleted_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutSetEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "client_uuid")
    val clientUuid: String,
    @ColumnInfo(name = "session_client_uuid")
    val sessionClientUuid: String,
    @ColumnInfo(name = "session_item_client_uuid")
    val sessionItemClientUuid: String,
    @ColumnInfo(name = "exercise_client_uuid")
    val exerciseClientUuid: String,
    @ColumnInfo(name = "set_number")
    val setNumber: Int,
    @ColumnInfo(name = "set_type")
    val setType: String = "working",
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double = 0.0,
    @ColumnInfo(name = "reps")
    val reps: Int? = null,
    @ColumnInfo(name = "duration_sec")
    val durationSec: Int? = null,
    @ColumnInfo(name = "rpe")
    val rpe: Double? = null,
    @ColumnInfo(name = "rest_sec")
    val restSec: Int? = null,
    @ColumnInfo(name = "completed_ts_utc")
    val completedTsUtc: Long? = null,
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
    tableName = "workout_hr_samples",
    primaryKeys = ["user_id", "session_client_uuid", "measured_ts_utc"],
    indices = [
        Index(value = ["user_id", "session_client_uuid"]),
        Index(value = ["sync_state"])
    ]
)
data class WorkoutHrSampleEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "session_client_uuid")
    val sessionClientUuid: String,
    @ColumnInfo(name = "measured_ts_utc")
    val measuredTsUtc: Long,
    @ColumnInfo(name = "bpm")
    val bpm: Int,
    @ColumnInfo(name = "hr_zone")
    val hrZone: Int? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.PENDING_PUSH
)
