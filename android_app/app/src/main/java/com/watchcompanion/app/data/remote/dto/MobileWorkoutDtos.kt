package com.watchcompanion.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MobileWorkoutExerciseDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("name")
    val name: String,
    @SerialName("muscle_group")
    val muscleGroup: String,
    @SerialName("target_muscle")
    val targetMuscle: String? = null,
    @SerialName("equipment_type")
    val equipmentType: String = "machine",
    @SerialName("weight_basis")
    val weightBasis: String = "total",
    @SerialName("machine_notes")
    val machineNotes: String = "",
    @SerialName("form_cues")
    val formCues: String = "",
    @SerialName("demo_video_url")
    val demoVideoUrl: String? = null,
    @SerialName("is_archived")
    val isArchived: Boolean = false,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutPlanDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("name")
    val name: String,
    @SerialName("workout_type")
    val workoutType: String = "strength",
    @SerialName("goal")
    val goal: String = "general_fitness",
    @SerialName("goal_description")
    val goalDescription: String = "",
    @SerialName("source")
    val source: String = "manual",
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutPlanItemDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("plan_client_uuid")
    val planClientUuid: String,
    @SerialName("exercise_client_uuid")
    val exerciseClientUuid: String,
    @SerialName("exercise_order")
    val exerciseOrder: Int = 0,
    @SerialName("purpose")
    val purpose: String = "",
    @SerialName("target_sets")
    val targetSets: Int? = null,
    @SerialName("target_reps_min")
    val targetRepsMin: Int? = null,
    @SerialName("target_reps_max")
    val targetRepsMax: Int? = null,
    @SerialName("target_weight_kg")
    val targetWeightKg: Double? = null,
    @SerialName("rest_sec")
    val restSec: Int? = null,
    @SerialName("target_duration_sec")
    val targetDurationSec: Int? = null,
    @SerialName("target_distance_m")
    val targetDistanceM: Int? = null,
    @SerialName("target_hr_zone")
    val targetHrZone: Int? = null,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutScheduleDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("schedule_type")
    val scheduleType: String = "weekly",
    @SerialName("day_of_week")
    val dayOfWeek: Int? = null,
    @SerialName("local_date")
    val localDate: String? = null,
    @SerialName("plan_client_uuid")
    val planClientUuid: String? = null,
    @SerialName("slot_order")
    val slotOrder: Int = 0,
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutSessionDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("plan_client_uuid")
    val planClientUuid: String? = null,
    @SerialName("source_device_mac")
    val sourceDeviceMac: String? = null,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int = 0,
    @SerialName("workout_type")
    val workoutType: String = "strength",
    @SerialName("workout_subtype")
    val workoutSubtype: String = "gym",
    @SerialName("title")
    val title: String = "",
    @SerialName("start_ts_utc")
    val startTsUtc: Long,
    @SerialName("end_ts_utc")
    val endTsUtc: Long? = null,
    @SerialName("active_duration_sec")
    val activeDurationSec: Int = 0,
    @SerialName("calories_burned")
    val caloriesBurned: Double? = null,
    @SerialName("calories_source")
    val caloriesSource: String = "estimated",
    @SerialName("distance_m")
    val distanceM: Int? = null,
    @SerialName("avg_speed_kmh")
    val avgSpeedKmh: Double? = null,
    @SerialName("avg_incline_pct")
    val avgInclinePct: Double? = null,
    @SerialName("avg_hr_bpm")
    val avgHrBpm: Int? = null,
    @SerialName("max_hr_bpm")
    val maxHrBpm: Int? = null,
    @SerialName("min_hr_bpm")
    val minHrBpm: Int? = null,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutSessionItemDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("session_client_uuid")
    val sessionClientUuid: String,
    @SerialName("exercise_client_uuid")
    val exerciseClientUuid: String,
    @SerialName("plan_item_client_uuid")
    val planItemClientUuid: String? = null,
    @SerialName("item_type")
    val itemType: String = "strength",
    @SerialName("status")
    val status: String = "pending",
    @SerialName("planned_order")
    val plannedOrder: Int = 0,
    @SerialName("execution_order")
    val executionOrder: Int? = null,
    @SerialName("started_ts_utc")
    val startedTsUtc: Long? = null,
    @SerialName("completed_ts_utc")
    val completedTsUtc: Long? = null,
    @SerialName("duration_sec")
    val durationSec: Int? = null,
    @SerialName("distance_m")
    val distanceM: Int? = null,
    @SerialName("calories_burned")
    val caloriesBurned: Double? = null,
    @SerialName("avg_speed_kmh")
    val avgSpeedKmh: Double? = null,
    @SerialName("avg_incline_pct")
    val avgInclinePct: Double? = null,
    @SerialName("avg_hr_bpm")
    val avgHrBpm: Int? = null,
    @SerialName("max_hr_bpm")
    val maxHrBpm: Int? = null,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutSetDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("session_client_uuid")
    val sessionClientUuid: String,
    @SerialName("session_item_client_uuid")
    val sessionItemClientUuid: String,
    @SerialName("exercise_client_uuid")
    val exerciseClientUuid: String,
    @SerialName("set_number")
    val setNumber: Int,
    @SerialName("set_type")
    val setType: String = "working",
    @SerialName("weight_kg")
    val weightKg: Double = 0.0,
    @SerialName("reps")
    val reps: Int? = null,
    @SerialName("duration_sec")
    val durationSec: Int? = null,
    @SerialName("rpe")
    val rpe: Double? = null,
    @SerialName("rest_sec")
    val restSec: Int? = null,
    @SerialName("completed_ts_utc")
    val completedTsUtc: Long? = null,
    @SerialName("notes")
    val notes: String = "",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileWorkoutHrSampleDto(
    @SerialName("session_client_uuid")
    val sessionClientUuid: String,
    @SerialName("measured_ts_utc")
    val measuredTsUtc: Long,
    @SerialName("bpm")
    val bpm: Int,
    @SerialName("hr_zone")
    val hrZone: Int? = null
)
