package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.watchcompanion.app.data.local.entity.SyncState

/**
 * Deletes old [SyncState.SYNCED] intraday telemetry rows beyond the user's configured
 * retention window while strictly preserving all [SyncState.PENDING_PUSH] rows regardless of age.
 */
@Dao
interface RetentionDao {
    @Query("DELETE FROM heart_rate_5m WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneHeartRate5m(cutoffDate: String): Int

    @Query("DELETE FROM activity_15m WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneActivity15m(cutoffDate: String): Int

    @Query("DELETE FROM spo2_hourly WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneSpo2Hourly(cutoffDate: String): Int

    @Query("DELETE FROM stress_30m WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneStress30m(cutoffDate: String): Int

    @Query("DELETE FROM hrv_30m WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneHrv30m(cutoffDate: String): Int

    /**
     * Deleting synced [sleep_sessions] rows cascades to child [sleep_segments] via FK ON DELETE CASCADE.
     */
    @Query("DELETE FROM sleep_sessions WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneSleepSessions(cutoffDate: String): Int

    @Query("DELETE FROM point_measurements WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun prunePointMeasurements(cutoffDate: String): Int

    @Query(
        "DELETE FROM battery_readings " +
            "WHERE sync_state = '${SyncState.SYNCED}' AND recorded_ts_utc < :cutoffEpochSeconds"
    )
    suspend fun pruneBatteryReadings(cutoffEpochSeconds: Long): Int

    @Query("DELETE FROM energy_scores_5m WHERE local_date < :cutoffDate")
    suspend fun pruneEnergyScores5m(cutoffDate: String): Int

    @Query(
        "DELETE FROM workout_hr_samples " +
            "WHERE sync_state = '${SyncState.SYNCED}' AND measured_ts_utc < :cutoffEpochSeconds"
    )
    suspend fun pruneWorkoutHrSamples(cutoffEpochSeconds: Long): Int

    @Query(
        "DELETE FROM workout_sets " +
            "WHERE sync_state = '${SyncState.SYNCED}' AND session_client_uuid IN (" +
            "SELECT client_uuid FROM workout_sessions " +
            "WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate)"
    )
    suspend fun pruneWorkoutSets(cutoffDate: String): Int

    @Query(
        "DELETE FROM workout_session_items " +
            "WHERE sync_state = '${SyncState.SYNCED}' AND session_client_uuid IN (" +
            "SELECT client_uuid FROM workout_sessions " +
            "WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate)"
    )
    suspend fun pruneWorkoutSessionItems(cutoffDate: String): Int

    @Query(
        "DELETE FROM workout_sessions WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate"
    )
    suspend fun pruneWorkoutSessions(cutoffDate: String): Int

    @Query("DELETE FROM heart_rate_1m WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneHeartRate1m(cutoffDate: String): Int

    @Query("DELETE FROM skin_temperature_1m WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneSkinTemperature1m(cutoffDate: String): Int

    @Query("DELETE FROM sleep_respiratory_rate WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneSleepRespiratoryRate(cutoffDate: String): Int

    @Query("DELETE FROM daily_readiness_metrics WHERE sync_state = '${SyncState.SYNCED}' AND local_date < :cutoffDate")
    suspend fun pruneDailyReadinessMetrics(cutoffDate: String): Int

    @Transaction
    suspend fun pruneSyncedTelemetryBefore(cutoffDate: String, cutoffEpochSeconds: Long): Int =
        pruneHeartRate5m(cutoffDate) +
            pruneActivity15m(cutoffDate) +
            pruneSpo2Hourly(cutoffDate) +
            pruneStress30m(cutoffDate) +
            pruneHrv30m(cutoffDate) +
            pruneSleepSessions(cutoffDate) +
            prunePointMeasurements(cutoffDate) +
            pruneBatteryReadings(cutoffEpochSeconds) +
            pruneEnergyScores5m(cutoffDate) +
            pruneWorkoutHrSamples(cutoffEpochSeconds) +
            pruneWorkoutSets(cutoffDate) +
            pruneWorkoutSessionItems(cutoffDate) +
            pruneWorkoutSessions(cutoffDate) +
            pruneHeartRate1m(cutoffDate) +
            pruneSkinTemperature1m(cutoffDate) +
            pruneSleepRespiratoryRate(cutoffDate) +
            pruneDailyReadinessMetrics(cutoffDate)
}
