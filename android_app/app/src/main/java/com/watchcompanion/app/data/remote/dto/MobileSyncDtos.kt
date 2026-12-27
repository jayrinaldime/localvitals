package com.watchcompanion.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val MOBILE_SYNC_SCHEMA_VERSION = 1

@Serializable
data class MobileDailyNoteDto(
    @SerialName("local_date")
    val localDate: String,
    @SerialName("actual_sleep_start")
    val actualSleepStart: String? = null,
    @SerialName("actual_sleep_end")
    val actualSleepEnd: String? = null,
    @SerialName("actual_sleep_quality")
    val actualSleepQuality: Int? = null,
    @SerialName("nap_windows_json")
    val napWindowsJson: String? = null,
    @SerialName("tags_json")
    val tagsJson: String? = null,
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
data class MobileBodyCompositionDto(
    @SerialName("skeletal_muscle_pct")
    val skeletalMusclePct: Double? = null,
    @SerialName("visceral_fat_level")
    val visceralFatLevel: Double? = null,
    @SerialName("bmr_kcal")
    val bmrKcal: Int? = null,
    @SerialName("body_age_years")
    val bodyAgeYears: Int? = null,
    @SerialName("subcutaneous_fat_pct")
    val subcutaneousFatPct: Double? = null,
    @SerialName("skeletal_muscle_arms_pct")
    val skeletalMuscleArmsPct: Double? = null,
    @SerialName("skeletal_muscle_trunk_pct")
    val skeletalMuscleTrunkPct: Double? = null,
    @SerialName("skeletal_muscle_legs_pct")
    val skeletalMuscleLegsPct: Double? = null,
    @SerialName("subcutaneous_fat_arms_pct")
    val subcutaneousFatArmsPct: Double? = null,
    @SerialName("subcutaneous_fat_trunk_pct")
    val subcutaneousFatTrunkPct: Double? = null,
    @SerialName("subcutaneous_fat_legs_pct")
    val subcutaneousFatLegsPct: Double? = null,
    @SerialName("bmi_rating")
    val bmiRating: String? = null,
    @SerialName("body_fat_rating")
    val bodyFatRating: String? = null,
    @SerialName("visceral_fat_rating")
    val visceralFatRating: String? = null,
    @SerialName("skeletal_muscle_rating")
    val skeletalMuscleRating: String? = null,
    @SerialName("skeletal_muscle_arms_rating")
    val skeletalMuscleArmsRating: String? = null,
    @SerialName("skeletal_muscle_trunk_rating")
    val skeletalMuscleTrunkRating: String? = null,
    @SerialName("skeletal_muscle_legs_rating")
    val skeletalMuscleLegsRating: String? = null,
    @SerialName("subcutaneous_fat_rating")
    val subcutaneousFatRating: String? = null,
    @SerialName("subcutaneous_fat_arms_rating")
    val subcutaneousFatArmsRating: String? = null,
    @SerialName("subcutaneous_fat_trunk_rating")
    val subcutaneousFatTrunkRating: String? = null,
    @SerialName("subcutaneous_fat_legs_rating")
    val subcutaneousFatLegsRating: String? = null
)

@Serializable
data class MobileBodyWeightDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("measured_ts_utc")
    val measuredTsUtc: Long,
    @SerialName("weight_kg")
    val weightKg: Double,
    @SerialName("bmi")
    val bmi: Double? = null,
    @SerialName("body_fat_pct")
    val bodyFatPct: Double? = null,
    @SerialName("source")
    val source: String = "manual",
    @SerialName("source_device_mac")
    val sourceDeviceMac: String? = null,
    @SerialName("scale_slot_index")
    val scaleSlotIndex: Int? = null,
    @SerialName("composition")
    val composition: MobileBodyCompositionDto? = null,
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
data class MobileBodyHeightDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("measured_ts_utc")
    val measuredTsUtc: Long,
    @SerialName("height_cm")
    val heightCm: Double,
    @SerialName("source")
    val source: String = "manual",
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
data class MobileDesiredConfigDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("config_key")
    val configKey: String,
    @SerialName("config_json")
    val configJson: String,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("applied_utc")
    val appliedUtc: Long? = null,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileDeviceConfigDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("config_key")
    val configKey: String,
    @SerialName("config_json")
    val configJson: String,
    @SerialName("raw_hex")
    val rawHex: String? = null,
    @SerialName("updated_utc")
    val updatedUtc: Long
)

@Serializable
data class HeartRate5mPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("bpm")
    val bpm: Int
)

@Serializable
data class Activity15mPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("steps")
    val steps: Int,
    @SerialName("calories")
    val calories: Int,
    @SerialName("distance_m")
    val distanceM: Int
)

@Serializable
data class DailyActivitySummaryPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("total_steps")
    val totalSteps: Int,
    @SerialName("running_steps")
    val runningSteps: Int,
    @SerialName("calories")
    val calories: Int,
    @SerialName("distance_m")
    val distanceM: Int,
    @SerialName("active_seconds")
    val activeSeconds: Int,
    @SerialName("updated_utc")
    val updatedUtc: Long
)

@Serializable
data class Spo2HourlyPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("hour_index")
    val hourIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("min_spo2")
    val minSpo2: Int,
    @SerialName("max_spo2")
    val maxSpo2: Int
)

@Serializable
data class Stress30mPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("stress_value")
    val stressValue: Int
)

@Serializable
data class Hrv30mPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("hrv_ms")
    val hrvMs: Int
)

@Serializable
data class SleepSegmentPushDto(
    @SerialName("seq_index")
    val seqIndex: Int,
    @SerialName("stage")
    val stage: String,
    @SerialName("raw_stage_code")
    val rawStageCode: Int,
    @SerialName("start_ts_utc")
    val startTsUtc: Long,
    @SerialName("duration_min")
    val durationMin: Int
)

@Serializable
data class SleepSessionPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("is_nap")
    val isNap: Boolean,
    @SerialName("start_ts_utc")
    val startTsUtc: Long,
    @SerialName("end_ts_utc")
    val endTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("total_min")
    val totalMin: Int,
    @SerialName("deep_min")
    val deepMin: Int,
    @SerialName("light_min")
    val lightMin: Int,
    @SerialName("rem_min")
    val remMin: Int,
    @SerialName("awake_min")
    val awakeMin: Int,
    @SerialName("protocol_version")
    val protocolVersion: String,
    @SerialName("segments_sha256")
    val segmentsSha256: String,
    @SerialName("segments")
    val segments: List<SleepSegmentPushDto> = emptyList()
)

@Serializable
data class PointMeasurementPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("metric_type")
    val metricType: String,
    @SerialName("measured_ts_utc")
    val measuredTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("value")
    val value: Double,
    @SerialName("source")
    val source: String
)

@Serializable
data class BatteryReadingPushDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("recorded_ts_utc")
    val recordedTsUtc: Long,
    @SerialName("level_pct")
    val levelPct: Int,
    @SerialName("is_charging")
    val isCharging: Boolean,
    @SerialName("source")
    val source: String = "poll"
)

@Serializable
data class MobileTelemetryPushDto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int = 0,
    @SerialName("heart_rate_5m")
    val heartRate5m: List<HeartRate5mPushDto> = emptyList(),
    @SerialName("activity_15m")
    val activity15m: List<Activity15mPushDto> = emptyList(),
    @SerialName("daily_activity_summary")
    val dailyActivitySummary: List<DailyActivitySummaryPushDto> = emptyList(),
    @SerialName("spo2_hourly")
    val spo2Hourly: List<Spo2HourlyPushDto> = emptyList(),
    @SerialName("stress_30m")
    val stress30m: List<Stress30mPushDto> = emptyList(),
    @SerialName("hrv_30m")
    val hrv30m: List<Hrv30mPushDto> = emptyList(),
    @SerialName("sleep_sessions")
    val sleepSessions: List<SleepSessionPushDto> = emptyList(),
    @SerialName("point_measurements")
    val pointMeasurements: List<PointMeasurementPushDto> = emptyList(),
    @SerialName("battery_readings")
    val batteryReadings: List<BatteryReadingPushDto> = emptyList(),
    @SerialName("device_configs")
    val deviceConfigs: List<MobileDeviceConfigDto> = emptyList(),
    @SerialName("heart_rate_1m")
    val heartRate1m: List<MobileHeartRate1mDto> = emptyList(),
    @SerialName("skin_temperature_1m")
    val skinTemperature1m: List<MobileSkinTemperature1mDto> = emptyList(),
    @SerialName("sleep_respiratory_rate")
    val sleepRespiratoryRate: List<MobileSleepRespiratoryRateDto> = emptyList(),
    @SerialName("daily_readiness_metrics")
    val dailyReadinessMetrics: List<MobileDailyReadinessMetricDto> = emptyList(),
    @SerialName("device_alarms")
    val deviceAlarms: List<MobileDeviceAlarmDto> = emptyList()
)

@Serializable
data class MobileFoodItemDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("name")
    val name: String,
    @SerialName("brand")
    val brand: String = "",
    @SerialName("barcode")
    val barcode: String? = null,
    @SerialName("serving_size_label")
    val servingSizeLabel: String = "1 serving",
    @SerialName("serving_grams")
    val servingGrams: Double? = null,
    @SerialName("kcal")
    val kcal: Double,
    @SerialName("protein_g")
    val proteinG: Double? = null,
    @SerialName("carbs_g")
    val carbsG: Double? = null,
    @SerialName("fat_g")
    val fatG: Double? = null,
    @SerialName("fiber_g")
    val fiberG: Double? = null,
    @SerialName("sugar_g")
    val sugarG: Double? = null,
    @SerialName("sodium_mg")
    val sodiumMg: Double? = null,
    @SerialName("alcohol_kcal")
    val alcoholKcal: Double? = null,
    @SerialName("is_favorite")
    val isFavorite: Boolean = false,
    @SerialName("source")
    val source: String = "manual",
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileMealComboDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("name")
    val name: String,
    @SerialName("default_meal_type")
    val defaultMealType: String? = null,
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
data class MobileMealComboItemDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("combo_client_uuid")
    val comboClientUuid: String,
    @SerialName("food_client_uuid")
    val foodClientUuid: String,
    @SerialName("quantity_mult")
    val quantityMult: Double = 1.0,
    @SerialName("sort_order")
    val sortOrder: Int = 0,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileNutritionGoalDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("goal_type")
    val goalType: String = "maintenance",
    @SerialName("target_rate_kg_per_week")
    val targetRateKgPerWeek: Double = 0.0,
    @SerialName("target_body_fat_pct")
    val targetBodyFatPct: Double? = null,
    @SerialName("target_kcal")
    val targetKcal: Double,
    @SerialName("target_protein_g")
    val targetProteinG: Double,
    @SerialName("target_carbs_g")
    val targetCarbsG: Double? = null,
    @SerialName("target_fat_g")
    val targetFatG: Double? = null,
    @SerialName("workout_eatback_pct")
    val workoutEatbackPct: Int = 0,
    @SerialName("water_goal_ml")
    val waterGoalMl: Int = 2000,
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileMealEntryDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("logged_ts_utc")
    val loggedTsUtc: Long,
    @SerialName("meal_type")
    val mealType: String = "snack",
    @SerialName("food_client_uuid")
    val foodClientUuid: String? = null,
    @SerialName("name")
    val name: String,
    @SerialName("quantity_mult")
    val quantityMult: Double = 1.0,
    @SerialName("serving_label")
    val servingLabel: String = "1 serving",
    @SerialName("kcal")
    val kcal: Double,
    @SerialName("protein_g")
    val proteinG: Double? = null,
    @SerialName("carbs_g")
    val carbsG: Double? = null,
    @SerialName("fat_g")
    val fatG: Double? = null,
    @SerialName("fiber_g")
    val fiberG: Double? = null,
    @SerialName("sugar_g")
    val sugarG: Double? = null,
    @SerialName("sodium_mg")
    val sodiumMg: Double? = null,
    @SerialName("alcohol_kcal")
    val alcoholKcal: Double? = null,
    @SerialName("source")
    val source: String = "manual",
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
data class MobileWaterLogDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("logged_ts_utc")
    val loggedTsUtc: Long,
    @SerialName("amount_ml")
    val amountMl: Int,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobilePendingMealPhotoDto(
    @SerialName("client_uuid")
    val clientUuid: String,
    @SerialName("meal_group_uuid")
    val mealGroupUuid: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("captured_ts_utc")
    val capturedTsUtc: Long,
    @SerialName("meal_type")
    val mealType: String = "snack",
    @SerialName("notes")
    val notes: String = "",
    @SerialName("location_label")
    val locationLabel: String? = null,
    @SerialName("latitude")
    val latitude: Double? = null,
    @SerialName("longitude")
    val longitude: Double? = null,
    @SerialName("status")
    val status: String = "pending",
    @SerialName("meal_entry_client_uuid")
    val mealEntryClientUuid: String? = null,
    @SerialName("has_image")
    val hasImage: Boolean = false,
    @SerialName("created_utc")
    val createdUtc: Long,
    @SerialName("updated_utc")
    val updatedUtc: Long,
    @SerialName("deleted_utc")
    val deletedUtc: Long? = null
)

@Serializable
data class MobileSyncPushRequestDto(
    @SerialName("schema_version")
    val schemaVersion: Int = MOBILE_SYNC_SCHEMA_VERSION,
    @SerialName("client_id")
    val clientId: String,
    @SerialName("device_label")
    val deviceLabel: String? = null,
    @SerialName("app_version")
    val appVersion: String? = null,
    @SerialName("daily_notes")
    val dailyNotes: List<MobileDailyNoteDto> = emptyList(),
    @SerialName("body_weight_logs")
    val bodyWeightLogs: List<MobileBodyWeightDto> = emptyList(),
    @SerialName("body_height_logs")
    val bodyHeightLogs: List<MobileBodyHeightDto> = emptyList(),
    @SerialName("body_measurement_sessions")
    val bodyMeasurementSessions: List<MobileBodyMeasurementSessionDto> = emptyList(),
    @SerialName("body_measurements")
    val bodyMeasurements: List<MobileBodyMeasurementDto> = emptyList(),
    @SerialName("body_tape_custom_parts")
    val bodyTapeCustomParts: List<MobileTapeCustomPartDto> = emptyList(),
    @SerialName("body_tape_presets")
    val bodyTapePresets: List<MobileTapePresetDto> = emptyList(),
    @SerialName("desired_device_configs")
    val desiredDeviceConfigs: List<MobileDesiredConfigDto> = emptyList(),
    @SerialName("food_items")
    val foodItems: List<MobileFoodItemDto> = emptyList(),
    @SerialName("meal_combos")
    val mealCombos: List<MobileMealComboDto> = emptyList(),
    @SerialName("meal_combo_items")
    val mealComboItems: List<MobileMealComboItemDto> = emptyList(),
    @SerialName("nutrition_goals")
    val nutritionGoals: List<MobileNutritionGoalDto> = emptyList(),
    @SerialName("meal_entries")
    val mealEntries: List<MobileMealEntryDto> = emptyList(),
    @SerialName("water_logs")
    val waterLogs: List<MobileWaterLogDto> = emptyList(),
    @SerialName("pending_meal_photos")
    val pendingMealPhotos: List<MobilePendingMealPhotoDto> = emptyList(),
    @SerialName("workout_exercises")
    val workoutExercises: List<MobileWorkoutExerciseDto> = emptyList(),
    @SerialName("workout_plans")
    val workoutPlans: List<MobileWorkoutPlanDto> = emptyList(),
    @SerialName("workout_plan_items")
    val workoutPlanItems: List<MobileWorkoutPlanItemDto> = emptyList(),
    @SerialName("workout_schedule")
    val workoutSchedule: List<MobileWorkoutScheduleDto> = emptyList(),
    @SerialName("workout_sessions")
    val workoutSessions: List<MobileWorkoutSessionDto> = emptyList(),
    @SerialName("workout_session_items")
    val workoutSessionItems: List<MobileWorkoutSessionItemDto> = emptyList(),
    @SerialName("workout_sets")
    val workoutSets: List<MobileWorkoutSetDto> = emptyList(),
    @SerialName("workout_hr_samples")
    val workoutHrSamples: List<MobileWorkoutHrSampleDto> = emptyList(),
    @SerialName("telemetry")
    val telemetry: MobileTelemetryPushDto? = null
)

@Serializable
data class MobileSyncPushResponseDto(
    @SerialName("schema_version")
    val schemaVersion: Int = MOBILE_SYNC_SCHEMA_VERSION,
    @SerialName("server_utc")
    val serverUtc: Long,
    @SerialName("sync_version")
    val syncVersion: String,
    @SerialName("accepted_counts")
    val acceptedCounts: Map<String, Int> = emptyMap(),
    @SerialName("conflicts_resolved")
    val conflictsResolved: Int = 0,
    @SerialName("energy_dates_recomputed")
    val energyDatesRecomputed: List<String> = emptyList()
)

@Serializable
data class MobileAssignedWatchDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("name")
    val name: String? = null,
    @SerialName("label")
    val label: String? = null,
    @SerialName("firmware_rev")
    val firmwareRev: String? = null,
    @SerialName("hardware_rev")
    val hardwareRev: String? = null,
    @SerialName("driver_id")
    val driverId: String? = null,
    @SerialName("config_schema_json")
    val configSchemaJson: String? = null,
    @SerialName("sync_interval_minutes")
    val syncIntervalMinutes: Int? = null,
    @SerialName("priority")
    val priority: Int = 100,
    @SerialName("last_sync_utc")
    val lastSyncUtc: Long? = null
)

@Serializable
data class MobileProfileSnapshotDto(
    @SerialName("user_id")
    val userId: Long,
    @SerialName("slug")
    val slug: String,
    @SerialName("display_name")
    val displayName: String,
    @SerialName("timezone")
    val timezone: String = "UTC",
    @SerialName("unit_system")
    val unitSystem: String = "metric",
    @SerialName("weight_unit")
    val weightUnit: String? = null,
    @SerialName("height_unit")
    val heightUnit: String? = null,
    @SerialName("tape_unit")
    val tapeUnit: String? = null,
    @SerialName("birth_year")
    val birthYear: Int? = null,
    @SerialName("birth_date")
    val birthDate: String? = null,
    @SerialName("sex")
    val sex: String? = null,
    @SerialName("height_cm")
    val heightCm: Double? = null,
    @SerialName("avatar_updated_utc")
    val avatarUpdatedUtc: Long? = null,
    @SerialName("assigned_watches")
    val assignedWatches: List<MobileAssignedWatchDto> = emptyList()
)

@Serializable
data class DailyMetricRowDto(
    @SerialName("date")
    val date: String,
    @SerialName("wear_coverage_pct")
    val wearCoveragePct: Double = 0.0,
    @SerialName("is_complete")
    val isComplete: Boolean = false,
    @SerialName("steps")
    val steps: Int? = null,
    @SerialName("running_steps")
    val runningSteps: Int? = null,
    @SerialName("calories")
    val calories: Int? = null,
    @SerialName("distance_m")
    val distanceM: Int? = null,
    @SerialName("active_seconds")
    val activeSeconds: Int? = null,
    @SerialName("hr_min")
    val hrMin: Int? = null,
    @SerialName("hr_avg")
    val hrAvg: Double? = null,
    @SerialName("hr_max")
    val hrMax: Int? = null,
    @SerialName("resting_hr")
    val restingHr: Double? = null,
    @SerialName("hrv_avg")
    val hrvAvg: Double? = null,
    @SerialName("overnight_hrv")
    val overnightHrv: Double? = null,
    @SerialName("stress_avg")
    val stressAvg: Double? = null,
    @SerialName("stress_relaxed_pct")
    val stressRelaxedPct: Double = 0.0,
    @SerialName("stress_normal_pct")
    val stressNormalPct: Double = 0.0,
    @SerialName("stress_medium_pct")
    val stressMediumPct: Double = 0.0,
    @SerialName("stress_high_pct")
    val stressHighPct: Double = 0.0,
    @SerialName("spo2_min")
    val spo2Min: Int? = null,
    @SerialName("spo2_max")
    val spo2Max: Int? = null,
    @SerialName("sleep_total_min")
    val sleepTotalMin: Int? = null,
    @SerialName("sleep_deep_min")
    val sleepDeepMin: Int? = null,
    @SerialName("sleep_light_min")
    val sleepLightMin: Int? = null,
    @SerialName("sleep_rem_min")
    val sleepRemMin: Int? = null,
    @SerialName("sleep_awake_min")
    val sleepAwakeMin: Int? = null,
    @SerialName("sleep_efficiency_pct")
    val sleepEfficiencyPct: Double? = null,
    @SerialName("sleep_source")
    val sleepSource: String? = null,
    @SerialName("watch_sleep_total_min")
    val watchSleepTotalMin: Int? = null,
    @SerialName("bedtime_hour")
    val bedtimeHour: Double? = null,
    @SerialName("waketime_hour")
    val waketimeHour: Double? = null,
    @SerialName("energy_peak")
    val energyPeak: Int? = null,
    @SerialName("energy_min")
    val energyMin: Int? = null,
    @SerialName("energy_end")
    val energyEnd: Int? = null
)

@Serializable
data class MobileEnergyScoreDto(
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("score")
    val score: Int,
    @SerialName("delta")
    val delta: Double,
    @SerialName("driver")
    val driver: String,
    @SerialName("computed_utc")
    val computedUtc: Long
)

@Serializable
data class MobileHeartRateDto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("bpm")
    val bpm: Int
)

@Serializable
data class MobileActivityDto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("steps")
    val steps: Int,
    @SerialName("calories")
    val calories: Int,
    @SerialName("distance_m")
    val distanceM: Int
)

@Serializable
data class MobileSpo2Dto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("hour_index")
    val hourIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("min_spo2")
    val minSpo2: Int,
    @SerialName("max_spo2")
    val maxSpo2: Int
)

@Serializable
data class MobileStressDto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("stress_value")
    val stressValue: Int
)

@Serializable
data class MobileHrvDto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("slot_index")
    val slotIndex: Int,
    @SerialName("bucket_ts_utc")
    val bucketTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("hrv_ms")
    val hrvMs: Int
)

@Serializable
data class MobileSleepSegmentDto(
    @SerialName("seq_index")
    val seqIndex: Int,
    @SerialName("stage")
    val stage: String,
    @SerialName("raw_stage_code")
    val rawStageCode: Int,
    @SerialName("start_ts_utc")
    val startTsUtc: Long,
    @SerialName("duration_min")
    val durationMin: Int
)

@Serializable
data class MobileSleepSessionDto(
    @SerialName("source_device_mac")
    val sourceDeviceMac: String,
    @SerialName("local_date")
    val localDate: String,
    @SerialName("is_nap")
    val isNap: Boolean,
    @SerialName("start_ts_utc")
    val startTsUtc: Long,
    @SerialName("end_ts_utc")
    val endTsUtc: Long,
    @SerialName("tz_offset_min")
    val tzOffsetMin: Int,
    @SerialName("total_min")
    val totalMin: Int,
    @SerialName("deep_min")
    val deepMin: Int,
    @SerialName("light_min")
    val lightMin: Int,
    @SerialName("rem_min")
    val remMin: Int,
    @SerialName("awake_min")
    val awakeMin: Int,
    @SerialName("segments")
    val segments: List<MobileSleepSegmentDto> = emptyList()
)

@Serializable
data class MobileBatteryDto(
    @SerialName("device_mac")
    val deviceMac: String,
    @SerialName("recorded_ts_utc")
    val recordedTsUtc: Long,
    @SerialName("level_pct")
    val levelPct: Int,
    @SerialName("is_charging")
    val isCharging: Boolean,
    @SerialName("source")
    val source: String = "poll"
)

@Serializable
data class MobileSyncPullResponseDto(
    @SerialName("schema_version")
    val schemaVersion: Int = MOBILE_SYNC_SCHEMA_VERSION,
    @SerialName("server_utc")
    val serverUtc: Long,
    @SerialName("sync_version")
    val syncVersion: String,
    @SerialName("retention_days")
    val retentionDays: Int,
    @SerialName("since_utc")
    val sinceUtc: Long,
    @SerialName("has_more")
    val hasMore: Boolean = false,
    @SerialName("next_cursor")
    val nextCursor: String? = null,
    @SerialName("profile")
    val profile: MobileProfileSnapshotDto,
    @SerialName("daily_notes")
    val dailyNotes: List<MobileDailyNoteDto> = emptyList(),
    @SerialName("body_weight_logs")
    val bodyWeightLogs: List<MobileBodyWeightDto> = emptyList(),
    @SerialName("body_height_logs")
    val bodyHeightLogs: List<MobileBodyHeightDto> = emptyList(),
    @SerialName("body_measurement_sessions")
    val bodyMeasurementSessions: List<MobileBodyMeasurementSessionDto> = emptyList(),
    @SerialName("body_measurements")
    val bodyMeasurements: List<MobileBodyMeasurementDto> = emptyList(),
    @SerialName("body_tape_custom_parts")
    val bodyTapeCustomParts: List<MobileTapeCustomPartDto> = emptyList(),
    @SerialName("body_tape_presets")
    val bodyTapePresets: List<MobileTapePresetDto> = emptyList(),
    @SerialName("desired_device_configs")
    val desiredDeviceConfigs: List<MobileDesiredConfigDto> = emptyList(),
    @SerialName("device_configs")
    val deviceConfigs: List<MobileDeviceConfigDto> = emptyList(),
    @SerialName("food_items")
    val foodItems: List<MobileFoodItemDto> = emptyList(),
    @SerialName("meal_combos")
    val mealCombos: List<MobileMealComboDto> = emptyList(),
    @SerialName("meal_combo_items")
    val mealComboItems: List<MobileMealComboItemDto> = emptyList(),
    @SerialName("nutrition_goals")
    val nutritionGoals: List<MobileNutritionGoalDto> = emptyList(),
    @SerialName("meal_entries")
    val mealEntries: List<MobileMealEntryDto> = emptyList(),
    @SerialName("water_logs")
    val waterLogs: List<MobileWaterLogDto> = emptyList(),
    @SerialName("pending_meal_photos")
    val pendingMealPhotos: List<MobilePendingMealPhotoDto> = emptyList(),
    @SerialName("workout_exercises")
    val workoutExercises: List<MobileWorkoutExerciseDto> = emptyList(),
    @SerialName("workout_plans")
    val workoutPlans: List<MobileWorkoutPlanDto> = emptyList(),
    @SerialName("workout_plan_items")
    val workoutPlanItems: List<MobileWorkoutPlanItemDto> = emptyList(),
    @SerialName("workout_schedule")
    val workoutSchedule: List<MobileWorkoutScheduleDto> = emptyList(),
    @SerialName("workout_sessions")
    val workoutSessions: List<MobileWorkoutSessionDto> = emptyList(),
    @SerialName("workout_session_items")
    val workoutSessionItems: List<MobileWorkoutSessionItemDto> = emptyList(),
    @SerialName("workout_sets")
    val workoutSets: List<MobileWorkoutSetDto> = emptyList(),
    @SerialName("workout_hr_samples")
    val workoutHrSamples: List<MobileWorkoutHrSampleDto> = emptyList(),
    @SerialName("daily_rollups")
    val dailyRollups: List<DailyMetricRowDto> = emptyList(),
    @SerialName("energy_scores_5m")
    val energyScores5m: List<MobileEnergyScoreDto> = emptyList(),
    @SerialName("heart_rate_5m")
    val heartRate5m: List<MobileHeartRateDto> = emptyList(),
    @SerialName("activity_15m")
    val activity15m: List<MobileActivityDto> = emptyList(),
    @SerialName("spo2_hourly")
    val spo2Hourly: List<MobileSpo2Dto> = emptyList(),
    @SerialName("stress_30m")
    val stress30m: List<MobileStressDto> = emptyList(),
    @SerialName("hrv_30m")
    val hrv30m: List<MobileHrvDto> = emptyList(),
    @SerialName("sleep_sessions")
    val sleepSessions: List<MobileSleepSessionDto> = emptyList(),
    @SerialName("battery_readings")
    val batteryReadings: List<MobileBatteryDto> = emptyList(),
    @SerialName("heart_rate_1m")
    val heartRate1m: List<MobileHeartRate1mDto> = emptyList(),
    @SerialName("skin_temperature_1m")
    val skinTemperature1m: List<MobileSkinTemperature1mDto> = emptyList(),
    @SerialName("sleep_respiratory_rate")
    val sleepRespiratoryRate: List<MobileSleepRespiratoryRateDto> = emptyList(),
    @SerialName("daily_readiness_metrics")
    val dailyReadinessMetrics: List<MobileDailyReadinessMetricDto> = emptyList(),
    @SerialName("device_alarms")
    val deviceAlarms: List<MobileDeviceAlarmDto> = emptyList()
)
