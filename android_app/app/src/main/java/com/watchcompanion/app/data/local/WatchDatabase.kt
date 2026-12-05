package com.watchcompanion.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.watchcompanion.app.data.local.dao.BleSyncQueryDao
import com.watchcompanion.app.data.local.dao.BodyLogDao
import com.watchcompanion.app.data.local.dao.DailyNoteDao
import com.watchcompanion.app.data.local.dao.DashboardDao
import com.watchcompanion.app.data.local.dao.DeviceConfigDao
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
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncCursorEntity
import com.watchcompanion.app.data.local.entity.UserProfileEntity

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
        DailyRollupEntity::class
    ],
    version = 1,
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

    companion object {
        const val DATABASE_NAME = "watch_companion.db"

        fun create(context: Context): WatchDatabase = Room.databaseBuilder(
            context.applicationContext,
            WatchDatabase::class.java,
            DATABASE_NAME
        ).build()
    }
}
