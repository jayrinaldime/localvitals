package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.Hrv30mEntity
import com.watchcompanion.app.data.local.entity.PointMeasurementEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import com.watchcompanion.app.data.local.entity.SyncState

@Dao
interface TelemetryDao {
    @Upsert
    suspend fun upsertHeartRate(rows: List<HeartRate5mEntity>)

    @Upsert
    suspend fun upsertActivity15m(rows: List<Activity15mEntity>)

    @Upsert
    suspend fun upsertDailyActivitySummaries(rows: List<DailyActivitySummaryEntity>)

    @Upsert
    suspend fun upsertSpo2Hourly(rows: List<Spo2HourlyEntity>)

    @Upsert
    suspend fun upsertStress30m(rows: List<Stress30mEntity>)

    @Upsert
    suspend fun upsertHrv30m(rows: List<Hrv30mEntity>)

    @Upsert
    suspend fun upsertSleepSession(session: SleepSessionEntity)

    @Query("DELETE FROM sleep_segments WHERE session_key = :sessionKey")
    suspend fun deleteSleepSegmentsForSession(sessionKey: String)

    @Upsert
    suspend fun upsertSleepSegments(segments: List<SleepSegmentEntity>)

    /**
     * Upserts a sleep session in place (never triggering autoincrement DELETE+CASCADE) and
     * replaces its segments only when non-empty segments are supplied.
     */
    @Transaction
    suspend fun upsertSleepSessionWithSegments(session: SleepSessionEntity, segments: List<SleepSegmentEntity>) {
        upsertSleepSession(session)
        if (segments.isNotEmpty()) {
            deleteSleepSegmentsForSession(session.sessionKey)
            upsertSleepSegments(segments)
        }
    }

    @Upsert
    suspend fun upsertPointMeasurements(rows: List<PointMeasurementEntity>)

    @Upsert
    suspend fun upsertBatteryReadings(rows: List<BatteryReadingEntity>)

    @Query("SELECT * FROM heart_rate_5m WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingHeartRate(userId: Long): List<HeartRate5mEntity>

    @Query("SELECT * FROM activity_15m WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingActivity15m(userId: Long): List<Activity15mEntity>

    @Query("SELECT * FROM daily_activity_summary WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingDailyActivitySummaries(userId: Long): List<DailyActivitySummaryEntity>

    @Query("SELECT * FROM spo2_hourly WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingSpo2Hourly(userId: Long): List<Spo2HourlyEntity>

    @Query("SELECT * FROM stress_30m WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingStress30m(userId: Long): List<Stress30mEntity>

    @Query("SELECT * FROM hrv_30m WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingHrv30m(userId: Long): List<Hrv30mEntity>
}
