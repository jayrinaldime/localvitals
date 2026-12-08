package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import kotlinx.coroutines.flow.Flow

data class SleepSessionWithSegments(
    @Embedded
    val session: SleepSessionEntity,
    @Relation(
        parentColumn = "session_key",
        entityColumn = "session_key"
    )
    val segments: List<SleepSegmentEntity>
)

// Range queries for Epic 6 metric details live beside the day queries to share entity imports.
@Suppress("TooManyFunctions")
@Dao
interface DashboardDao {
    @Upsert
    suspend fun upsertEnergyScores(rows: List<EnergyScore5mEntity>)

    @Upsert
    suspend fun upsertDailyRollups(rows: List<DailyRollupEntity>)

    @Query("SELECT * FROM daily_rollups WHERE user_id = :userId AND local_date = :localDate LIMIT 1")
    fun observeDailyRollup(userId: Long, localDate: String): Flow<DailyRollupEntity?>

    @Query(
        "SELECT * FROM daily_rollups " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC"
    )
    fun observeDailyRollupsRange(userId: Long, startDate: String, endDate: String): Flow<List<DailyRollupEntity>>

    @Query(
        "SELECT * FROM energy_scores_5m " +
            "WHERE user_id = :userId AND local_date = :localDate ORDER BY slot_index ASC"
    )
    fun observeEnergyScores(userId: Long, localDate: String): Flow<List<EnergyScore5mEntity>>

    @Query(
        "SELECT * FROM heart_rate_5m " +
            "WHERE user_id = :userId AND local_date = :localDate ORDER BY slot_index ASC"
    )
    fun observeHeartRate(userId: Long, localDate: String): Flow<List<HeartRate5mEntity>>

    @Query(
        "SELECT * FROM activity_15m " +
            "WHERE user_id = :userId AND local_date = :localDate ORDER BY slot_index ASC"
    )
    fun observeActivity15m(userId: Long, localDate: String): Flow<List<Activity15mEntity>>

    @Query(
        "SELECT * FROM spo2_hourly " +
            "WHERE user_id = :userId AND local_date = :localDate ORDER BY hour_index ASC"
    )
    fun observeSpo2Hourly(userId: Long, localDate: String): Flow<List<Spo2HourlyEntity>>

    @Query(
        "SELECT * FROM stress_30m " +
            "WHERE user_id = :userId AND local_date = :localDate ORDER BY slot_index ASC"
    )
    fun observeStress30m(userId: Long, localDate: String): Flow<List<Stress30mEntity>>

    @Query(
        "SELECT * FROM hrv_30m " +
            "WHERE user_id = :userId AND local_date = :localDate ORDER BY slot_index ASC"
    )
    fun observeHrv30m(userId: Long, localDate: String): Flow<List<Hrv30mEntity>>

    /**
     * Fetches sleep sessions across [date] and [nextDate] to support D-014 evening bedtime
     * spillover rendering on 24h intraday Sleep views.
     */
    @Transaction
    @Query(
        "SELECT * FROM sleep_sessions " +
            "WHERE user_id = :userId AND local_date IN (:date, :nextDate) " +
            "ORDER BY start_ts_utc ASC"
    )
    fun observeSleepSessionsForWindow(
        userId: Long,
        date: String,
        nextDate: String
    ): Flow<List<SleepSessionWithSegments>>

    @Query(
        "SELECT * FROM energy_scores_5m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, slot_index ASC"
    )
    fun observeEnergyScoresRange(userId: Long, startDate: String, endDate: String): Flow<List<EnergyScore5mEntity>>

    @Query(
        "SELECT * FROM heart_rate_5m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, slot_index ASC"
    )
    fun observeHeartRateRange(userId: Long, startDate: String, endDate: String): Flow<List<HeartRate5mEntity>>

    @Query(
        "SELECT * FROM activity_15m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, slot_index ASC"
    )
    fun observeActivity15mRange(userId: Long, startDate: String, endDate: String): Flow<List<Activity15mEntity>>

    @Query(
        "SELECT * FROM daily_activity_summary " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC"
    )
    fun observeActivitySummaryRange(
        userId: Long,
        startDate: String,
        endDate: String
    ): Flow<List<DailyActivitySummaryEntity>>

    @Query(
        "SELECT * FROM spo2_hourly " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, hour_index ASC"
    )
    fun observeSpo2HourlyRange(userId: Long, startDate: String, endDate: String): Flow<List<Spo2HourlyEntity>>

    @Query(
        "SELECT * FROM stress_30m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, slot_index ASC"
    )
    fun observeStress30mRange(userId: Long, startDate: String, endDate: String): Flow<List<Stress30mEntity>>

    @Query(
        "SELECT * FROM hrv_30m " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY local_date ASC, slot_index ASC"
    )
    fun observeHrv30mRange(userId: Long, startDate: String, endDate: String): Flow<List<Hrv30mEntity>>

    @Transaction
    @Query(
        "SELECT * FROM sleep_sessions " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "ORDER BY start_ts_utc ASC"
    )
    fun observeSleepSessionsRange(
        userId: Long,
        startDate: String,
        endDate: String
    ): Flow<List<SleepSessionWithSegments>>

    @Query(
        "SELECT * FROM battery_readings " +
            "WHERE device_mac = :deviceMac ORDER BY recorded_ts_utc DESC LIMIT 1"
    )
    fun observeLatestBattery(deviceMac: String): Flow<BatteryReadingEntity?>

    @Query(
        "SELECT * FROM battery_readings " +
            "WHERE device_mac = :deviceMac AND recorded_ts_utc BETWEEN :startTsUtc AND :endTsUtc " +
            "ORDER BY recorded_ts_utc ASC"
    )
    fun observeBatteryReadings(deviceMac: String, startTsUtc: Long, endTsUtc: Long): Flow<List<BatteryReadingEntity>>

    /**
     * Reactive count of pending offline mutations + unsynced away-from-home BLE telemetry batches
     * displayed in the persistent top StatusPill.
     */
    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM daily_notes WHERE sync_state = '${SyncState.PENDING_PUSH}') +
            (SELECT COUNT(*) FROM body_weight_logs WHERE sync_state = '${SyncState.PENDING_PUSH}') +
            (SELECT COUNT(*) FROM body_height_logs WHERE sync_state = '${SyncState.PENDING_PUSH}') +
            (SELECT COUNT(*) FROM desired_device_configs WHERE sync_state = '${SyncState.PENDING_PUSH}') +
            (SELECT COUNT(*) FROM device_assignments WHERE sync_state = '${SyncState.PENDING_PUSH}') +
            (SELECT COUNT(*) FROM users WHERE profile_sync_state = '${SyncState.PENDING_PUSH}'
                OR avatar_sync_state != '${AvatarSyncState.SYNCED}') +
            (SELECT CASE WHEN EXISTS(SELECT 1 FROM heart_rate_5m WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM activity_15m WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM daily_activity_summary WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM spo2_hourly WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM stress_30m WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM hrv_30m WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM sleep_sessions WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM point_measurements WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM battery_readings WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM device_configs WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM food_items WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM meal_combos WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM meal_combo_items WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM nutrition_goals WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM meal_entries WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM pending_meal_photos WHERE sync_state = '${SyncState.PENDING_PUSH}')
                OR EXISTS(SELECT 1 FROM water_logs WHERE sync_state = '${SyncState.PENDING_PUSH}')
                THEN 1 ELSE 0 END)
        """
    )
    fun getPendingCount(): Flow<Int>
}
