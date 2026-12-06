package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.UserProfileEntity

/**
 * Read queries used by `WatchBleManager` for incremental day-backwalk stopping and diff-aware
 * idempotent upserts (preserving `SyncState.SYNCED` on unchanged rows).
 */
@Dao
interface BleSyncQueryDao {
    @Query(
        "SELECT MAX(local_date) FROM heart_rate_5m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac"
    )
    suspend fun getLatestHeartRateDate(userId: Long, deviceMac: String): String?

    @Query(
        "SELECT * FROM heart_rate_5m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND local_date = :localDate"
    )
    suspend fun getHeartRateForDate(userId: Long, deviceMac: String, localDate: String): List<HeartRate5mEntity>

    @Query(
        "SELECT MAX(local_date) FROM activity_15m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac"
    )
    suspend fun getLatestActivityDate(userId: Long, deviceMac: String): String?

    @Query(
        "SELECT * FROM activity_15m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND local_date = :localDate"
    )
    suspend fun getActivity15mForDate(userId: Long, deviceMac: String, localDate: String): List<Activity15mEntity>

    @Query(
        "SELECT * FROM daily_activity_summary " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND local_date = :localDate LIMIT 1"
    )
    suspend fun getDailyActivitySummary(userId: Long, deviceMac: String, localDate: String): DailyActivitySummaryEntity?

    @Query(
        "SELECT * FROM spo2_hourly " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND local_date = :localDate"
    )
    suspend fun getSpo2HourlyForDate(userId: Long, deviceMac: String, localDate: String): List<Spo2HourlyEntity>

    @Query(
        "SELECT MAX(local_date) FROM stress_30m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac"
    )
    suspend fun getLatestStressDate(userId: Long, deviceMac: String): String?

    @Query(
        "SELECT * FROM stress_30m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND local_date = :localDate"
    )
    suspend fun getStress30mForDate(userId: Long, deviceMac: String, localDate: String): List<Stress30mEntity>

    @Query(
        "SELECT MAX(local_date) FROM hrv_30m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac"
    )
    suspend fun getLatestHrvDate(userId: Long, deviceMac: String): String?

    @Query(
        "SELECT * FROM hrv_30m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND local_date = :localDate"
    )
    suspend fun getHrv30mForDate(userId: Long, deviceMac: String, localDate: String): List<Hrv30mEntity>

    @Query("SELECT * FROM sleep_sessions WHERE session_key = :sessionKey LIMIT 1")
    suspend fun getSleepSessionByKey(sessionKey: String): SleepSessionEntity?

    @Query(
        "SELECT * FROM point_measurements " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND metric_type = :metricType " +
            "AND source = :source"
    )
    suspend fun getPointMeasurementsBySource(
        userId: Long,
        deviceMac: String,
        metricType: String,
        source: String
    ): List<PointMeasurementEntity>

    @Query("SELECT * FROM battery_readings WHERE device_mac = :deviceMac ORDER BY recorded_ts_utc DESC LIMIT 1")
    suspend fun getLatestBattery(deviceMac: String): BatteryReadingEntity?

    @Query("SELECT * FROM users ORDER BY is_default DESC, created_utc ASC LIMIT 1")
    suspend fun getDefaultProfile(): UserProfileEntity?

    @Query(
        "SELECT * FROM device_assignments WHERE user_id = :userId AND is_active = 1 " +
            "ORDER BY priority ASC, assigned_at_utc DESC"
    )
    suspend fun getActiveAssignments(userId: Long): List<DeviceAssignmentEntity>

    @Query(
        "UPDATE device_assignments SET is_active = 0, unassigned_at_utc = :unassignedAtUtc " +
            "WHERE user_id = :userId AND is_active = 1 AND sync_state = 'SYNCED' " +
            "AND device_mac NOT IN (:activeMacs)"
    )
    suspend fun deactivateStaleSyncedAssignments(userId: Long, activeMacs: List<String>, unassignedAtUtc: Long)
}
