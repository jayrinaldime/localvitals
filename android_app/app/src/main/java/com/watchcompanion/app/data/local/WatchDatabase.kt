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
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.dao.RetentionDao
import com.watchcompanion.app.data.local.dao.TelemetryDao
import com.watchcompanion.app.data.local.dao.TelemetrySyncDao
import com.watchcompanion.app.data.local.dao.UserMigrationDao
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncCursorEntity
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WaterLogEntity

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
        WaterLogEntity::class
    ],
    version = 2,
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

        fun create(context: Context): WatchDatabase = Room.databaseBuilder(
            context.applicationContext,
            WatchDatabase::class.java,
            DATABASE_NAME
        )
            .addMigrations(MIGRATION_1_2)
            .build()
    }
}
