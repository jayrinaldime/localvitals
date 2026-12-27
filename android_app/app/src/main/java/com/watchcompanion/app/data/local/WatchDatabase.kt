package com.watchcompanion.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.watchcompanion.app.data.local.dao.BleSyncQueryDao
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.DeviceConfigDao
import com.watchcompanion.app.data.local.dao.DietDao
import com.watchcompanion.app.data.local.dao.HelioTelemetryDao
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.RetentionDao
import com.watchcompanion.app.data.local.dao.TapeDao
import com.watchcompanion.app.data.local.dao.TelemetryDao
import com.watchcompanion.app.data.local.dao.TelemetrySyncDao
import com.watchcompanion.app.data.local.dao.UserMigrationDao
import com.watchcompanion.app.data.local.dao.WorkoutDao
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.BodyTapeCustomPartEntity
import com.watchcompanion.app.data.local.entity.BodyTapePresetEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceAlarmEntity
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncCursorEntity
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity

@Database(
    entities = [
        UserProfileEntity::class,
        DeviceEntity::class,
        DeviceAssignmentEntity::class,
        SyncCursorEntity::class,
        DailyNoteEntity::class,
        BodyWeightEntity::class,
        BodyHeightEntity::class,
        DesiredDeviceConfigEntity::class,
        HeartRate5mEntity::class,
        Activity15mEntity::class,
        DailyActivitySummaryEntity::class,
        Spo2HourlyEntity::class,
        Stress30mEntity::class,
        Hrv30mEntity::class,
        SleepSessionEntity::class,
        SleepSegmentEntity::class,
        PointMeasurementEntity::class,
        BatteryReadingEntity::class,
        DeviceConfigEntity::class,
        EnergyScore5mEntity::class,
        DailyRollupEntity::class,
        FoodItemEntity::class,
        MealComboEntity::class,
        MealComboItemEntity::class,
        NutritionGoalEntity::class,
        MealEntryEntity::class,
        PendingMealPhotoEntity::class,
        WaterLogEntity::class,
        WorkoutExerciseEntity::class,
        WorkoutPlanEntity::class,
        WorkoutPlanItemEntity::class,
        WorkoutScheduleEntity::class,
        WorkoutSessionEntity::class,
        WorkoutSessionItemEntity::class,
        WorkoutSetEntity::class,
        WorkoutHrSampleEntity::class,
        BodyMeasurementSessionEntity::class,
        BodyMeasurementEntity::class,
        BodyTapeCustomPartEntity::class,
        BodyTapePresetEntity::class,
        HeartRate1mEntity::class,
        SkinTemperature1mEntity::class,
        SleepRespiratoryRateEntity::class,
        DailyReadinessMetricEntity::class,
        DeviceAlarmEntity::class
    ],
    version = 8,
    exportSchema = true
)
abstract class WatchDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun userMigrationDao(): UserMigrationDao
    abstract fun dailyNoteDao(): DailyNoteDao
    abstract fun bodyLogDao(): BodyLogDao
    abstract fun deviceConfigDao(): DeviceConfigDao
    abstract fun telemetryDao(): TelemetryDao
    abstract fun telemetrySyncDao(): TelemetrySyncDao
    abstract fun bleSyncQueryDao(): BleSyncQueryDao
    abstract fun dashboardDao(): DashboardDao
    abstract fun retentionDao(): RetentionDao
    abstract fun dietDao(): DietDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun tapeDao(): TapeDao
    abstract fun helioTelemetryDao(): HelioTelemetryDao

    companion object {
        const val DATABASE_NAME = "watch_companion.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                createFoodItemsTable(db)
                createMealCombosTables(db)
                createNutritionGoalsTable(db)
                createMealEntriesTable(db)
                createWaterLogsTable(db)
            }
        }

        private fun createFoodItemsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `food_items` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `brand` TEXT NOT NULL,
                    `barcode` TEXT,
                    `serving_size_label` TEXT NOT NULL,
                    `serving_grams` REAL,
                    `kcal` REAL NOT NULL,
                    `protein_g` REAL,
                    `carbs_g` REAL,
                    `fat_g` REAL,
                    `fiber_g` REAL,
                    `sugar_g` REAL,
                    `sodium_mg` REAL,
                    `alcohol_kcal` REAL,
                    `is_favorite` INTEGER NOT NULL,
                    `source` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_food_items_user_id_name` ON `food_items` (`user_id`, `name`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_food_items_user_id_barcode` " +
                    "ON `food_items` (`user_id`, `barcode`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_food_items_user_id_deleted_utc` " +
                    "ON `food_items` (`user_id`, `deleted_utc`)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_items_sync_state` ON `food_items` (`sync_state`)")
        }

        private fun createMealCombosTables(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `meal_combos` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `default_meal_type` TEXT,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_meal_combos_user_id_deleted_utc` " +
                    "ON `meal_combos` (`user_id`, `deleted_utc`)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_combos_sync_state` ON `meal_combos` (`sync_state`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `meal_combo_items` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `combo_client_uuid` TEXT NOT NULL,
                    `food_client_uuid` TEXT NOT NULL,
                    `quantity_mult` REAL NOT NULL,
                    `sort_order` INTEGER NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_meal_combo_items_user_id_combo_client_uuid` " +
                    "ON `meal_combo_items` (`user_id`, `combo_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_meal_combo_items_user_id_deleted_utc` " +
                    "ON `meal_combo_items` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_meal_combo_items_sync_state` " +
                    "ON `meal_combo_items` (`sync_state`)"
            )
        }

        private fun createNutritionGoalsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `nutrition_goals` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `goal_type` TEXT NOT NULL,
                    `target_rate_kg_per_week` REAL NOT NULL,
                    `target_body_fat_pct` REAL,
                    `target_kcal` REAL NOT NULL,
                    `target_protein_g` REAL NOT NULL,
                    `target_carbs_g` REAL,
                    `target_fat_g` REAL,
                    `workout_eatback_pct` INTEGER NOT NULL,
                    `water_goal_ml` INTEGER NOT NULL,
                    `is_active` INTEGER NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_nutrition_goals_user_id_is_active_deleted_utc` " +
                    "ON `nutrition_goals` (`user_id`, `is_active`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_nutrition_goals_sync_state` " +
                    "ON `nutrition_goals` (`sync_state`)"
            )
        }

        private fun createMealEntriesTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `meal_entries` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `local_date` TEXT NOT NULL,
                    `logged_ts_utc` INTEGER NOT NULL,
                    `meal_type` TEXT NOT NULL,
                    `food_client_uuid` TEXT,
                    `name` TEXT NOT NULL,
                    `quantity_mult` REAL NOT NULL,
                    `serving_label` TEXT NOT NULL,
                    `kcal` REAL NOT NULL,
                    `protein_g` REAL,
                    `carbs_g` REAL,
                    `fat_g` REAL,
                    `fiber_g` REAL,
                    `sugar_g` REAL,
                    `sodium_mg` REAL,
                    `alcohol_kcal` REAL,
                    `source` TEXT NOT NULL,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_meal_entries_user_id_local_date_logged_ts_utc` " +
                    "ON `meal_entries` (`user_id`, `local_date`, `logged_ts_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_meal_entries_user_id_deleted_utc` " +
                    "ON `meal_entries` (`user_id`, `deleted_utc`)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_entries_sync_state` ON `meal_entries` (`sync_state`)")
        }

        private fun createWaterLogsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `water_logs` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `local_date` TEXT NOT NULL,
                    `logged_ts_utc` INTEGER NOT NULL,
                    `amount_ml` INTEGER NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_water_logs_user_id_local_date_logged_ts_utc` " +
                    "ON `water_logs` (`user_id`, `local_date`, `logged_ts_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_water_logs_user_id_deleted_utc` " +
                    "ON `water_logs` (`user_id`, `deleted_utc`)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_logs_sync_state` ON `water_logs` (`sync_state`)")
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                createWorkoutTables(db)
            }
        }

        private fun createWorkoutTables(db: SupportSQLiteDatabase) {
            createWorkoutExercisesAndPlansTables(db)
            createWorkoutPlanItemsTable(db)
            createWorkoutScheduleAndSessionsTables(db)
            createWorkoutSessionItemsTable(db)
            createWorkoutSetsTable(db)
            createWorkoutHrSamplesTable(db)
        }

        private fun createWorkoutExercisesAndPlansTables(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_exercises` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `muscle_group` TEXT NOT NULL,
                    `target_muscle` TEXT,
                    `equipment_type` TEXT NOT NULL,
                    `weight_basis` TEXT NOT NULL,
                    `machine_notes` TEXT NOT NULL,
                    `form_cues` TEXT NOT NULL,
                    `demo_video_url` TEXT,
                    `is_archived` INTEGER NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_exercises_user_id_name` " +
                    "ON `workout_exercises` (`user_id`, `name`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_exercises_user_id_deleted_utc` " +
                    "ON `workout_exercises` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_exercises_sync_state` " +
                    "ON `workout_exercises` (`sync_state`)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_plans` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `workout_type` TEXT NOT NULL,
                    `goal` TEXT NOT NULL,
                    `goal_description` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `is_active` INTEGER NOT NULL,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_plans_user_id_deleted_utc` " +
                    "ON `workout_plans` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_plans_sync_state` ON `workout_plans` (`sync_state`)"
            )
        }

        private fun createWorkoutPlanItemsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_plan_items` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `plan_client_uuid` TEXT NOT NULL,
                    `exercise_client_uuid` TEXT NOT NULL,
                    `exercise_order` INTEGER NOT NULL,
                    `purpose` TEXT NOT NULL,
                    `target_sets` INTEGER,
                    `target_reps_min` INTEGER,
                    `target_reps_max` INTEGER,
                    `target_weight_kg` REAL,
                    `rest_sec` INTEGER,
                    `target_duration_sec` INTEGER,
                    `target_distance_m` INTEGER,
                    `target_hr_zone` INTEGER,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_plan_items_user_id_plan_client_uuid` " +
                    "ON `workout_plan_items` (`user_id`, `plan_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_plan_items_user_id_deleted_utc` " +
                    "ON `workout_plan_items` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_plan_items_sync_state` " +
                    "ON `workout_plan_items` (`sync_state`)"
            )
        }

        private fun createWorkoutScheduleAndSessionsTables(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_schedule` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `schedule_type` TEXT NOT NULL,
                    `day_of_week` INTEGER,
                    `local_date` TEXT,
                    `plan_client_uuid` TEXT,
                    `slot_order` INTEGER NOT NULL,
                    `is_active` INTEGER NOT NULL,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_schedule_user_id_deleted_utc` " +
                    "ON `workout_schedule` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_schedule_sync_state` ON `workout_schedule` (`sync_state`)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_sessions` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `plan_client_uuid` TEXT,
                    `source_device_mac` TEXT,
                    `local_date` TEXT NOT NULL,
                    `tz_offset_min` INTEGER NOT NULL,
                    `workout_type` TEXT NOT NULL,
                    `workout_subtype` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `start_ts_utc` INTEGER NOT NULL,
                    `end_ts_utc` INTEGER,
                    `active_duration_sec` INTEGER NOT NULL,
                    `calories_burned` REAL,
                    `calories_source` TEXT NOT NULL,
                    `distance_m` INTEGER,
                    `avg_speed_kmh` REAL,
                    `avg_incline_pct` REAL,
                    `avg_hr_bpm` INTEGER,
                    `max_hr_bpm` INTEGER,
                    `min_hr_bpm` INTEGER,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sessions_user_id_local_date_start_ts_utc` " +
                    "ON `workout_sessions` (`user_id`, `local_date`, `start_ts_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sessions_user_id_deleted_utc` " +
                    "ON `workout_sessions` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sessions_sync_state` ON `workout_sessions` (`sync_state`)"
            )
        }

        private fun createWorkoutSessionItemsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_session_items` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `session_client_uuid` TEXT NOT NULL,
                    `exercise_client_uuid` TEXT NOT NULL,
                    `plan_item_client_uuid` TEXT,
                    `item_type` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `planned_order` INTEGER NOT NULL,
                    `execution_order` INTEGER,
                    `started_ts_utc` INTEGER,
                    `completed_ts_utc` INTEGER,
                    `duration_sec` INTEGER,
                    `distance_m` INTEGER,
                    `calories_burned` REAL,
                    `avg_speed_kmh` REAL,
                    `avg_incline_pct` REAL,
                    `avg_hr_bpm` INTEGER,
                    `max_hr_bpm` INTEGER,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_session_items_user_id_session_client_uuid` " +
                    "ON `workout_session_items` (`user_id`, `session_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_session_items_user_id_deleted_utc` " +
                    "ON `workout_session_items` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_session_items_sync_state` " +
                    "ON `workout_session_items` (`sync_state`)"
            )
        }

        private fun createWorkoutSetsTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_sets` (
                    `user_id` INTEGER NOT NULL,
                    `client_uuid` TEXT NOT NULL,
                    `session_client_uuid` TEXT NOT NULL,
                    `session_item_client_uuid` TEXT NOT NULL,
                    `exercise_client_uuid` TEXT NOT NULL,
                    `set_number` INTEGER NOT NULL,
                    `set_type` TEXT NOT NULL,
                    `weight_kg` REAL NOT NULL,
                    `reps` INTEGER,
                    `duration_sec` INTEGER,
                    `rpe` REAL,
                    `rest_sec` INTEGER,
                    `completed_ts_utc` INTEGER,
                    `notes` TEXT NOT NULL,
                    `created_utc` INTEGER NOT NULL,
                    `updated_utc` INTEGER NOT NULL,
                    `deleted_utc` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `client_uuid`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sets_user_id_session_client_uuid` " +
                    "ON `workout_sets` (`user_id`, `session_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sets_user_id_session_item_client_uuid` " +
                    "ON `workout_sets` (`user_id`, `session_item_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sets_user_id_exercise_client_uuid` " +
                    "ON `workout_sets` (`user_id`, `exercise_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sets_user_id_deleted_utc` " +
                    "ON `workout_sets` (`user_id`, `deleted_utc`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_sets_sync_state` ON `workout_sets` (`sync_state`)"
            )
        }

        private fun createWorkoutHrSamplesTable(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workout_hr_samples` (
                    `user_id` INTEGER NOT NULL,
                    `session_client_uuid` TEXT NOT NULL,
                    `measured_ts_utc` INTEGER NOT NULL,
                    `bpm` INTEGER NOT NULL,
                    `hr_zone` INTEGER,
                    `sync_state` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`, `session_client_uuid`, `measured_ts_utc`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_hr_samples_user_id_session_client_uuid` " +
                    "ON `workout_hr_samples` (`user_id`, `session_client_uuid`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workout_hr_samples_sync_state` " +
                    "ON `workout_hr_samples` (`sync_state`)"
            )
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_meal_photos` (
                        `user_id` INTEGER NOT NULL,
                        `client_uuid` TEXT NOT NULL,
                        `meal_group_uuid` TEXT NOT NULL,
                        `local_date` TEXT NOT NULL,
                        `captured_ts_utc` INTEGER NOT NULL,
                        `meal_type` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `location_label` TEXT,
                        `latitude` REAL,
                        `longitude` REAL,
                        `status` TEXT NOT NULL,
                        `meal_entry_client_uuid` TEXT,
                        `has_image` INTEGER NOT NULL,
                        `image_synced` INTEGER NOT NULL,
                        `created_utc` INTEGER NOT NULL,
                        `updated_utc` INTEGER NOT NULL,
                        `deleted_utc` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `client_uuid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_meal_photos_user_id_status_captured_ts_utc` " +
                        "ON `pending_meal_photos` (`user_id`, `status`, `captured_ts_utc`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_meal_photos_user_id_local_date_captured_ts_utc` " +
                        "ON `pending_meal_photos` (`user_id`, `local_date`, `captured_ts_utc`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_meal_photos_user_id_meal_group_uuid` " +
                        "ON `pending_meal_photos` (`user_id`, `meal_group_uuid`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_meal_photos_user_id_meal_entry_client_uuid` " +
                        "ON `pending_meal_photos` (`user_id`, `meal_entry_client_uuid`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_meal_photos_sync_state` " +
                        "ON `pending_meal_photos` (`sync_state`)"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `users` ADD COLUMN `birth_date` TEXT")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `bmi` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `source_device_mac` TEXT")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `scale_slot_index` INTEGER")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `skeletal_muscle_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `visceral_fat_level` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `bmr_kcal` INTEGER")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `body_age_years` INTEGER")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `subcutaneous_fat_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `skeletal_muscle_arms_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `skeletal_muscle_trunk_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `skeletal_muscle_legs_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `subcutaneous_fat_arms_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `subcutaneous_fat_trunk_pct` REAL")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `subcutaneous_fat_legs_pct` REAL")
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `users` ADD COLUMN `weight_unit` TEXT")
                db.execSQL("ALTER TABLE `users` ADD COLUMN `height_unit` TEXT")
                db.execSQL("ALTER TABLE `users` ADD COLUMN `tape_unit` TEXT")
                db.execSQL("ALTER TABLE `body_weight_logs` ADD COLUMN `ratings_json` TEXT")
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            @Suppress("LongMethod")
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_measurement_sessions` (
                        `user_id` INTEGER NOT NULL,
                        `client_uuid` TEXT NOT NULL,
                        `local_date` TEXT NOT NULL,
                        `measured_ts_utc` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `source_device_mac` TEXT,
                        `notes` TEXT NOT NULL,
                        `created_utc` INTEGER NOT NULL,
                        `updated_utc` INTEGER NOT NULL,
                        `deleted_utc` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `client_uuid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_measurement_sessions_user_id_local_date_measured_ts_utc` " +
                        "ON `body_measurement_sessions` (`user_id`, `local_date`, `measured_ts_utc`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_measurement_sessions_sync_state` " +
                        "ON `body_measurement_sessions` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_measurements` (
                        `user_id` INTEGER NOT NULL,
                        `client_uuid` TEXT NOT NULL,
                        `session_client_uuid` TEXT NOT NULL,
                        `part_key` TEXT NOT NULL,
                        `value_cm` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `created_utc` INTEGER NOT NULL,
                        `updated_utc` INTEGER NOT NULL,
                        `deleted_utc` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `client_uuid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_measurements_user_id_session_client_uuid_part_key` " +
                        "ON `body_measurements` (`user_id`, `session_client_uuid`, `part_key`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_measurements_sync_state` " +
                        "ON `body_measurements` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_tape_custom_parts` (
                        `user_id` INTEGER NOT NULL,
                        `client_uuid` TEXT NOT NULL,
                        `slot_key` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `created_utc` INTEGER NOT NULL,
                        `updated_utc` INTEGER NOT NULL,
                        `deleted_utc` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `slot_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_tape_custom_parts_sync_state` " +
                        "ON `body_tape_custom_parts` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_tape_presets` (
                        `user_id` INTEGER NOT NULL,
                        `client_uuid` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `part_keys_json` TEXT NOT NULL,
                        `sort_order` INTEGER NOT NULL,
                        `created_utc` INTEGER NOT NULL,
                        `updated_utc` INTEGER NOT NULL,
                        `deleted_utc` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `client_uuid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_tape_presets_sync_state` " +
                        "ON `body_tape_presets` (`sync_state`)"
                )
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `devices` ADD COLUMN `driver_id` TEXT")
                db.execSQL("ALTER TABLE `devices` ADD COLUMN `config_schema_json` TEXT")
                db.execSQL("ALTER TABLE `devices` ADD COLUMN `sync_interval_minutes` INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `heart_rate_1m` (
                        `user_id` INTEGER NOT NULL,
                        `source_device_mac` TEXT NOT NULL,
                        `local_date` TEXT NOT NULL,
                        `minute_index` INTEGER NOT NULL,
                        `bucket_ts_utc` INTEGER NOT NULL,
                        `tz_offset_min` INTEGER NOT NULL,
                        `avg_bpm` INTEGER NOT NULL,
                        `min_bpm` INTEGER NOT NULL,
                        `max_bpm` INTEGER NOT NULL,
                        `sample_count` INTEGER NOT NULL,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `source_device_mac`, `local_date`, `minute_index`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_heart_rate_1m_user_id_local_date_minute_index` " +
                        "ON `heart_rate_1m` (`user_id`, `local_date`, `minute_index`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_heart_rate_1m_user_id_bucket_ts_utc` " +
                        "ON `heart_rate_1m` (`user_id`, `bucket_ts_utc`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_heart_rate_1m_sync_state` " +
                        "ON `heart_rate_1m` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skin_temperature_1m` (
                        `user_id` INTEGER NOT NULL,
                        `source_device_mac` TEXT NOT NULL,
                        `local_date` TEXT NOT NULL,
                        `minute_index` INTEGER NOT NULL,
                        `bucket_ts_utc` INTEGER NOT NULL,
                        `tz_offset_min` INTEGER NOT NULL,
                        `temp_c` REAL NOT NULL,
                        `flags` INTEGER NOT NULL,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `source_device_mac`, `local_date`, `minute_index`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_skin_temperature_1m_user_id_local_date_minute_index` " +
                        "ON `skin_temperature_1m` (`user_id`, `local_date`, `minute_index`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_skin_temperature_1m_user_id_bucket_ts_utc` " +
                        "ON `skin_temperature_1m` (`user_id`, `bucket_ts_utc`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_skin_temperature_1m_sync_state` " +
                        "ON `skin_temperature_1m` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sleep_respiratory_rate` (
                        `user_id` INTEGER NOT NULL,
                        `source_device_mac` TEXT NOT NULL,
                        `measured_ts_utc` INTEGER NOT NULL,
                        `local_date` TEXT NOT NULL,
                        `tz_offset_min` INTEGER NOT NULL,
                        `breaths_per_min` REAL NOT NULL,
                        `is_event` INTEGER NOT NULL,
                        `snr` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `source_device_mac`, `measured_ts_utc`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sleep_respiratory_rate_user_id_local_date_measured_ts_utc` " +
                        "ON `sleep_respiratory_rate` (`user_id`, `local_date`, `measured_ts_utc`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sleep_respiratory_rate_sync_state` " +
                        "ON `sleep_respiratory_rate` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_readiness_metrics` (
                        `user_id` INTEGER NOT NULL,
                        `source_device_mac` TEXT NOT NULL,
                        `local_date` TEXT NOT NULL,
                        `resting_hr_bpm` INTEGER,
                        `max_exercise_hr_bpm` INTEGER,
                        `pai_score` REAL,
                        `biocharge_score` INTEGER,
                        `overnight_hrv_rmssd` REAL,
                        `overnight_hrv_sdnn` REAL,
                        `osa_odi` REAL,
                        `osa_score` INTEGER,
                        `afib_event_count` INTEGER NOT NULL,
                        `avg_skin_temp_c` REAL,
                        `skin_temp_delta_c` REAL,
                        `updated_utc` INTEGER NOT NULL,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `source_device_mac`, `local_date`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_daily_readiness_metrics_user_id_local_date` " +
                        "ON `daily_readiness_metrics` (`user_id`, `local_date`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_daily_readiness_metrics_sync_state` " +
                        "ON `daily_readiness_metrics` (`sync_state`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `device_alarms` (
                        `device_mac` TEXT NOT NULL,
                        `alarm_slot` INTEGER NOT NULL,
                        `hour` INTEGER NOT NULL,
                        `minute` INTEGER NOT NULL,
                        `repeat_mask` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `snooze` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `desired_state_json` TEXT,
                        `applied_utc` INTEGER,
                        `updated_utc` INTEGER NOT NULL,
                        `deleted_utc` INTEGER,
                        `sync_state` TEXT NOT NULL,
                        PRIMARY KEY(`device_mac`, `alarm_slot`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_device_alarms_sync_state` " +
                        "ON `device_alarms` (`sync_state`)"
                )
            }
        }

        fun create(context: Context): WatchDatabase = Room.databaseBuilder(
            context.applicationContext,
            WatchDatabase::class.java,
            DATABASE_NAME
        )
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8
            )
            .build()
    }
}
