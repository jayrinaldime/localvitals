package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface WorkoutDao {
    // ── Exercises ───────────────────────────────────────────────────────────────

    @Query(
        "SELECT * FROM workout_exercises " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY muscle_group ASC, name ASC"
    )
    fun observeExercises(userId: Long): Flow<List<WorkoutExerciseEntity>>

    @Query(
        "SELECT * FROM workout_exercises " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY muscle_group ASC, name ASC"
    )
    suspend fun getExercises(userId: Long): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM workout_exercises WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getExerciseByUuid(userId: Long, clientUuid: String): WorkoutExerciseEntity?

    @Upsert
    suspend fun upsertExercise(entity: WorkoutExerciseEntity)

    @Upsert
    suspend fun upsertExercises(entities: List<WorkoutExerciseEntity>)

    @Query(
        "SELECT * FROM workout_exercises WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingExercises(userId: Long): List<WorkoutExerciseEntity>

    @Query(
        "UPDATE workout_exercises SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markExercisesSynced(userId: Long, uuids: List<String>)

    // ── Plans & Plan Items ──────────────────────────────────────────────────────

    @Query(
        "SELECT * FROM workout_plans " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY name ASC"
    )
    fun observePlans(userId: Long): Flow<List<WorkoutPlanEntity>>

    @Query(
        "SELECT * FROM workout_plans " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY name ASC"
    )
    suspend fun getPlans(userId: Long): List<WorkoutPlanEntity>

    @Query("SELECT * FROM workout_plans WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getPlanByUuid(userId: Long, clientUuid: String): WorkoutPlanEntity?

    @Upsert
    suspend fun upsertPlan(entity: WorkoutPlanEntity)

    @Upsert
    suspend fun upsertPlans(entities: List<WorkoutPlanEntity>)

    @Query("SELECT * FROM workout_plans WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingPlans(userId: Long): List<WorkoutPlanEntity>

    @Query(
        "UPDATE workout_plans SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markPlansSynced(userId: Long, uuids: List<String>)

    @Query(
        "SELECT * FROM workout_plan_items " +
            "WHERE user_id = :userId AND plan_client_uuid = :planClientUuid AND deleted_utc IS NULL " +
            "ORDER BY exercise_order ASC"
    )
    fun observePlanItems(userId: Long, planClientUuid: String): Flow<List<WorkoutPlanItemEntity>>

    @Query(
        "SELECT * FROM workout_plan_items " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY plan_client_uuid ASC, exercise_order ASC"
    )
    fun observeAllPlanItems(userId: Long): Flow<List<WorkoutPlanItemEntity>>

    @Query(
        "SELECT * FROM workout_plan_items " +
            "WHERE user_id = :userId AND plan_client_uuid = :planClientUuid AND deleted_utc IS NULL " +
            "ORDER BY exercise_order ASC"
    )
    suspend fun getPlanItems(userId: Long, planClientUuid: String): List<WorkoutPlanItemEntity>

    @Query(
        "SELECT * FROM workout_plan_items WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun getPlanItemByUuid(userId: Long, clientUuid: String): WorkoutPlanItemEntity?

    @Upsert
    suspend fun upsertPlanItems(entities: List<WorkoutPlanItemEntity>)

    @Query(
        "SELECT * FROM workout_plan_items WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingPlanItems(userId: Long): List<WorkoutPlanItemEntity>

    @Query(
        "UPDATE workout_plan_items SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markPlanItemsSynced(userId: Long, uuids: List<String>)

    // ── Schedule ────────────────────────────────────────────────────────────────

    @Query(
        "SELECT * FROM workout_schedule " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY day_of_week ASC, slot_order ASC"
    )
    fun observeSchedule(userId: Long): Flow<List<WorkoutScheduleEntity>>

    @Query(
        "SELECT * FROM workout_schedule " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY day_of_week ASC, slot_order ASC"
    )
    suspend fun getSchedules(userId: Long): List<WorkoutScheduleEntity>

    @Query("SELECT * FROM workout_schedule WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getScheduleByUuid(userId: Long, clientUuid: String): WorkoutScheduleEntity?

    @Upsert
    suspend fun upsertSchedules(entities: List<WorkoutScheduleEntity>)

    @Query(
        "SELECT * FROM workout_schedule WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingSchedules(userId: Long): List<WorkoutScheduleEntity>

    @Query(
        "UPDATE workout_schedule SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markSchedulesSynced(userId: Long, uuids: List<String>)

    // ── Sessions ────────────────────────────────────────────────────────────────

    @Query(
        "SELECT * FROM workout_sessions " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY start_ts_utc DESC"
    )
    fun observeSessions(userId: Long): Flow<List<WorkoutSessionEntity>>

    @Query(
        "SELECT * FROM workout_sessions " +
            "WHERE user_id = :userId AND local_date = :localDate AND deleted_utc IS NULL " +
            "ORDER BY start_ts_utc DESC"
    )
    fun observeSessionsForDate(userId: Long, localDate: String): Flow<List<WorkoutSessionEntity>>

    @Query(
        "SELECT * FROM workout_sessions " +
            "WHERE user_id = :userId AND end_ts_utc IS NULL AND deleted_utc IS NULL " +
            "ORDER BY start_ts_utc DESC LIMIT 1"
    )
    fun observeActiveSession(userId: Long): Flow<WorkoutSessionEntity?>

    @Query("SELECT * FROM workout_sessions WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getSessionByUuid(userId: Long, clientUuid: String): WorkoutSessionEntity?

    @Query(
        "SELECT * FROM workout_sessions " +
            "WHERE user_id = :userId AND end_ts_utc IS NOT NULL AND deleted_utc IS NULL " +
            "ORDER BY start_ts_utc DESC"
    )
    suspend fun getCompletedSessions(userId: Long): List<WorkoutSessionEntity>

    @Transaction
    suspend fun startSessionWithItems(session: WorkoutSessionEntity, items: List<WorkoutSessionItemEntity>) {
        upsertSession(session)
        if (items.isNotEmpty()) {
            upsertSessionItems(items)
        }
    }

    @Upsert
    suspend fun upsertSession(entity: WorkoutSessionEntity)

    @Upsert
    suspend fun upsertSessions(entities: List<WorkoutSessionEntity>)

    @Query(
        "SELECT * FROM workout_sessions WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingSessions(userId: Long): List<WorkoutSessionEntity>

    @Query(
        "UPDATE workout_sessions SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markSessionsSynced(userId: Long, uuids: List<String>)

    // ── Session Items ───────────────────────────────────────────────────────────

    @Query(
        "SELECT * FROM workout_session_items " +
            "WHERE user_id = :userId AND session_client_uuid = :sessionClientUuid AND deleted_utc IS NULL " +
            "ORDER BY planned_order ASC"
    )
    fun observeSessionItems(userId: Long, sessionClientUuid: String): Flow<List<WorkoutSessionItemEntity>>

    @Query(
        "SELECT * FROM workout_session_items " +
            "WHERE user_id = :userId AND session_client_uuid = :sessionClientUuid AND deleted_utc IS NULL " +
            "ORDER BY planned_order ASC"
    )
    suspend fun getSessionItems(userId: Long, sessionClientUuid: String): List<WorkoutSessionItemEntity>

    @Query(
        "SELECT * FROM workout_session_items WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun getSessionItemByUuid(userId: Long, clientUuid: String): WorkoutSessionItemEntity?

    @Upsert
    suspend fun upsertSessionItems(entities: List<WorkoutSessionItemEntity>)

    @Query(
        "SELECT * FROM workout_session_items WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingSessionItems(userId: Long): List<WorkoutSessionItemEntity>

    @Query(
        "UPDATE workout_session_items SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markSessionItemsSynced(userId: Long, uuids: List<String>)

    // ── Sets ────────────────────────────────────────────────────────────────────

    @Query(
        "SELECT * FROM workout_sets " +
            "WHERE user_id = :userId AND session_client_uuid = :sessionClientUuid AND deleted_utc IS NULL " +
            "ORDER BY set_number ASC"
    )
    fun observeSetsForSession(userId: Long, sessionClientUuid: String): Flow<List<WorkoutSetEntity>>

    @Query(
        "SELECT * FROM workout_sets " +
            "WHERE user_id = :userId AND session_item_client_uuid = :sessionItemClientUuid " +
            "AND deleted_utc IS NULL ORDER BY set_number ASC"
    )
    fun observeSetsForSessionItem(userId: Long, sessionItemClientUuid: String): Flow<List<WorkoutSetEntity>>

    @Query(
        "SELECT * FROM workout_sets " +
            "WHERE user_id = :userId AND session_item_client_uuid = :sessionItemClientUuid " +
            "AND deleted_utc IS NULL ORDER BY set_number ASC"
    )
    suspend fun getSetsForSessionItem(userId: Long, sessionItemClientUuid: String): List<WorkoutSetEntity>

    @Query(
        "SELECT * FROM workout_sets " +
            "WHERE user_id = :userId AND exercise_client_uuid = :exerciseClientUuid " +
            "AND deleted_utc IS NULL ORDER BY created_utc DESC, set_number ASC"
    )
    suspend fun getSetsForExercise(userId: Long, exerciseClientUuid: String): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1")
    suspend fun getSetByUuid(userId: Long, clientUuid: String): WorkoutSetEntity?

    @Upsert
    suspend fun upsertSets(entities: List<WorkoutSetEntity>)

    @Query("SELECT * FROM workout_sets WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingSets(userId: Long): List<WorkoutSetEntity>

    @Query(
        "UPDATE workout_sets SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markSetsSynced(userId: Long, uuids: List<String>)

    // ── HR Samples (5s cadence, deduped on PK) ──────────────────────────────────

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHrSamplesIgnore(samples: List<WorkoutHrSampleEntity>)

    @Query(
        "SELECT * FROM workout_hr_samples " +
            "WHERE user_id = :userId AND session_client_uuid = :sessionClientUuid " +
            "ORDER BY measured_ts_utc ASC"
    )
    suspend fun getHrSamplesForSession(userId: Long, sessionClientUuid: String): List<WorkoutHrSampleEntity>

    @Query(
        "SELECT * FROM workout_hr_samples WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingHrSamples(userId: Long): List<WorkoutHrSampleEntity>

    @Query(
        "UPDATE workout_hr_samples SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND session_client_uuid IN (:sessionUuids)"
    )
    suspend fun markHrSamplesSyncedForSessions(userId: Long, sessionUuids: List<String>)
}
