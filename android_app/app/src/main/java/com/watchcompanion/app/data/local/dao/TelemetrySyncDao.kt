package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.SyncState

/**
 * Companion DAO for marking away-from-home BLE telemetry rows as [SyncState.SYNCED] after
 * a successful server push.
 */
@Dao
interface TelemetrySyncDao {
    @Query("SELECT * FROM sleep_sessions WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingSleepSessions(userId: Long): List<SleepSessionEntity>

    @Query("SELECT * FROM sleep_segments WHERE session_key = :sessionKey ORDER BY seq_index ASC")
    suspend fun getSegmentsForSession(sessionKey: String): List<SleepSegmentEntity>

    @Query("SELECT * FROM point_measurements WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingPointMeasurements(userId: Long): List<PointMeasurementEntity>

    @Query("SELECT * FROM battery_readings WHERE sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingBatteryReadings(): List<BatteryReadingEntity>

    @Query(
        "UPDATE heart_rate_5m SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markHeartRateSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE activity_15m SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markActivity15mSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE daily_activity_summary SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markDailyActivitySummariesSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE spo2_hourly SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markSpo2HourlySynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE stress_30m SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markStress30mSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE hrv_30m SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markHrv30mSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE sleep_sessions SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markSleepSessionsSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE point_measurements SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND source_device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markPointMeasurementsSynced(userId: Long, deviceMac: String)

    @Query(
        "UPDATE battery_readings SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun markBatteryReadingsSynced(deviceMac: String)

    @Transaction
    suspend fun markAllTelemetrySynced(userId: Long, deviceMac: String) {
        markHeartRateSynced(userId, deviceMac)
        markActivity15mSynced(userId, deviceMac)
        markDailyActivitySummariesSynced(userId, deviceMac)
        markSpo2HourlySynced(userId, deviceMac)
        markStress30mSynced(userId, deviceMac)
        markHrv30mSynced(userId, deviceMac)
        markSleepSessionsSynced(userId, deviceMac)
        markPointMeasurementsSynced(userId, deviceMac)
        markBatteryReadingsSynced(deviceMac)
    }
}
