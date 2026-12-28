package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.DailyReadinessMetricEntity
import com.watchcompanion.app.data.local.entity.DeviceAlarmEntity
import com.watchcompanion.app.data.local.entity.HeartRate1mEntity
import com.watchcompanion.app.data.local.entity.SkinTemperature1mEntity
import com.watchcompanion.app.data.local.entity.SleepRespiratoryRateEntity
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface HelioTelemetryDao {
    @Upsert
    suspend fun upsertHeartRate1m(rows: List<HeartRate1mEntity>)

    @Upsert
    suspend fun upsertSkinTemperature1m(rows: List<SkinTemperature1mEntity>)

    @Upsert
    suspend fun upsertSleepRespiratoryRate(rows: List<SleepRespiratoryRateEntity>)

    @Upsert
    suspend fun upsertDailyReadiness(rows: List<DailyReadinessMetricEntity>)

    @Upsert
    suspend fun upsertDeviceAlarms(rows: List<DeviceAlarmEntity>)

    @Query(
        "SELECT * FROM heart_rate_1m " +
            "WHERE user_id = :userId AND local_date = :localDate " +
            "ORDER BY minute_index ASC"
    )
    fun observeHeartRate1m(userId: Long, localDate: String): Flow<List<HeartRate1mEntity>>

    @Query(
        "SELECT * FROM heart_rate_1m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, minute_index ASC"
    )
    fun observeHeartRate1mRange(userId: Long, startDate: String, endDate: String): Flow<List<HeartRate1mEntity>>

    @Query(
        "SELECT * FROM skin_temperature_1m " +
            "WHERE user_id = :userId AND local_date = :localDate " +
            "ORDER BY minute_index ASC"
    )
    fun observeSkinTemp1m(userId: Long, localDate: String): Flow<List<SkinTemperature1mEntity>>

    @Query(
        "SELECT * FROM skin_temperature_1m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, minute_index ASC"
    )
    fun observeSkinTemp1mRange(userId: Long, startDate: String, endDate: String): Flow<List<SkinTemperature1mEntity>>

    @Query(
        "SELECT * FROM sleep_respiratory_rate " +
            "WHERE user_id = :userId AND local_date = :localDate AND is_event = 0 " +
            "ORDER BY measured_ts_utc ASC"
    )
    fun observeRespRate(userId: Long, localDate: String): Flow<List<SleepRespiratoryRateEntity>>

    @Query(
        "SELECT * FROM sleep_respiratory_rate " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate AND is_event = 0 " +
            "ORDER BY local_date ASC, measured_ts_utc ASC"
    )
    fun observeRespRateRange(userId: Long, startDate: String, endDate: String): Flow<List<SleepRespiratoryRateEntity>>

    @Query(
        "SELECT * FROM daily_readiness_metrics " +
            "WHERE user_id = :userId AND local_date = :localDate"
    )
    fun observeDailyReadiness(userId: Long, localDate: String): Flow<List<DailyReadinessMetricEntity>>

    @Query(
        "SELECT * FROM device_alarms " +
            "WHERE device_mac = :deviceMac AND deleted_utc IS NULL " +
            "ORDER BY alarm_slot ASC"
    )
    fun observeDeviceAlarms(deviceMac: String): Flow<List<DeviceAlarmEntity>>

    @Query(
        "SELECT * FROM heart_rate_1m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = 'PENDING_PUSH'"
    )
    suspend fun getPendingHeartRate1m(userId: Long, deviceMac: String): List<HeartRate1mEntity>

    @Query(
        "SELECT * FROM skin_temperature_1m " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = 'PENDING_PUSH'"
    )
    suspend fun getPendingSkinTemp1m(userId: Long, deviceMac: String): List<SkinTemperature1mEntity>

    @Query(
        "SELECT * FROM sleep_respiratory_rate " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = 'PENDING_PUSH'"
    )
    suspend fun getPendingRespRate(userId: Long, deviceMac: String): List<SleepRespiratoryRateEntity>

    @Query(
        "SELECT * FROM daily_readiness_metrics " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = 'PENDING_PUSH'"
    )
    suspend fun getPendingDailyReadiness(userId: Long, deviceMac: String): List<DailyReadinessMetricEntity>

    @Query("SELECT * FROM device_alarms WHERE device_mac = :deviceMac AND sync_state = 'PENDING_PUSH'")
    suspend fun getPendingDeviceAlarms(deviceMac: String): List<DeviceAlarmEntity>

    @Query(
        "DELETE FROM heart_rate_1m WHERE user_id = :userId AND local_date < :cutoffDate AND sync_state = 'SYNCED'"
    )
    suspend fun pruneHeartRate1m(userId: Long, cutoffDate: String): Int

    @Query(
        "DELETE FROM skin_temperature_1m WHERE user_id = :userId AND local_date < :cutoffDate AND sync_state = 'SYNCED'"
    )
    suspend fun pruneSkinTemp1m(userId: Long, cutoffDate: String): Int

    @Query(
        "DELETE FROM sleep_respiratory_rate " +
            "WHERE user_id = :userId AND local_date < :cutoffDate AND sync_state = 'SYNCED'"
    )
    suspend fun pruneRespRate(userId: Long, cutoffDate: String): Int

    @Query(
        "DELETE FROM daily_readiness_metrics " +
            "WHERE user_id = :userId AND local_date < :cutoffDate AND sync_state = 'SYNCED'"
    )
    suspend fun pruneDailyReadiness(userId: Long, cutoffDate: String): Int
}
