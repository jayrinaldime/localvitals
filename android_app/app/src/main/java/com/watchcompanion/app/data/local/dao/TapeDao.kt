package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.BodyMeasurementEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.BodyTapeCustomPartEntity
import com.watchcompanion.app.data.local.entity.BodyTapePresetEntity
import com.watchcompanion.app.data.local.entity.SyncState
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface TapeDao {
    @Query(
        "SELECT * FROM body_measurement_sessions " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY local_date DESC, measured_ts_utc DESC"
    )
    fun observeSessions(userId: Long): Flow<List<BodyMeasurementSessionEntity>>

    @Query(
        "SELECT * FROM body_measurements " +
            "WHERE user_id = :userId AND deleted_utc IS NULL"
    )
    fun observeMeasurements(userId: Long): Flow<List<BodyMeasurementEntity>>

    @Query(
        "SELECT * FROM body_tape_custom_parts " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY slot_key ASC"
    )
    fun observeCustomParts(userId: Long): Flow<List<BodyTapeCustomPartEntity>>

    @Query(
        "SELECT * FROM body_tape_presets " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY sort_order ASC, name ASC"
    )
    fun observePresets(userId: Long): Flow<List<BodyTapePresetEntity>>

    @Query(
        "SELECT * FROM body_measurement_sessions " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun getSession(userId: Long, clientUuid: String): BodyMeasurementSessionEntity?

    @Query(
        "SELECT * FROM body_measurements " +
            "WHERE user_id = :userId AND session_client_uuid = :sessionClientUuid AND deleted_utc IS NULL"
    )
    suspend fun getSessionMeasurements(userId: Long, sessionClientUuid: String): List<BodyMeasurementEntity>

    @Query(
        "SELECT * FROM body_measurement_sessions " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun findSessionByUuid(userId: Long, clientUuid: String): BodyMeasurementSessionEntity?

    @Query(
        "SELECT * FROM body_measurements " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun findMeasurementByUuid(userId: Long, clientUuid: String): BodyMeasurementEntity?

    @Query(
        "SELECT * FROM body_tape_custom_parts " +
            "WHERE user_id = :userId AND slot_key = :slotKey LIMIT 1"
    )
    suspend fun findCustomPartBySlot(userId: Long, slotKey: String): BodyTapeCustomPartEntity?

    @Query(
        "SELECT * FROM body_tape_presets " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun findPresetByUuid(userId: Long, clientUuid: String): BodyTapePresetEntity?

    @Upsert
    suspend fun upsertSession(entity: BodyMeasurementSessionEntity)

    @Upsert
    suspend fun upsertMeasurements(entities: List<BodyMeasurementEntity>)

    @Upsert
    suspend fun upsertCustomPart(entity: BodyTapeCustomPartEntity)

    @Upsert
    suspend fun upsertPreset(entity: BodyTapePresetEntity)

    @Transaction
    suspend fun upsertSessionWithMeasurements(
        session: BodyMeasurementSessionEntity,
        measurements: List<BodyMeasurementEntity>
    ) {
        upsertSession(session)
        if (measurements.isNotEmpty()) {
            upsertMeasurements(measurements)
        }
    }

    @Query(
        "UPDATE body_measurement_sessions SET deleted_utc = :ts, updated_utc = :ts, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND client_uuid = :sessionClientUuid"
    )
    suspend fun softDeleteSession(userId: Long, sessionClientUuid: String, ts: Long)

    @Query(
        "UPDATE body_measurements SET deleted_utc = :ts, updated_utc = :ts, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND session_client_uuid = :sessionClientUuid AND deleted_utc IS NULL"
    )
    suspend fun softDeleteSessionMeasurements(userId: Long, sessionClientUuid: String, ts: Long)

    @Transaction
    suspend fun softDeleteSessionCascade(userId: Long, sessionClientUuid: String, ts: Long) {
        softDeleteSession(userId, sessionClientUuid, ts)
        softDeleteSessionMeasurements(userId, sessionClientUuid, ts)
    }

    @Query(
        "UPDATE body_tape_custom_parts SET deleted_utc = :ts, updated_utc = :ts, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND slot_key = :slotKey"
    )
    suspend fun softDeleteCustomPart(userId: Long, slotKey: String, ts: Long)

    @Query(
        "UPDATE body_tape_presets SET deleted_utc = :ts, updated_utc = :ts, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid"
    )
    suspend fun softDeletePreset(userId: Long, clientUuid: String, ts: Long)

    // Sync helpers
    @Query(
        "SELECT * FROM body_measurement_sessions WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingSessions(userId: Long): List<BodyMeasurementSessionEntity>

    @Query("SELECT * FROM body_measurements WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingMeasurements(userId: Long): List<BodyMeasurementEntity>

    @Query("SELECT * FROM body_tape_custom_parts WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingCustomParts(userId: Long): List<BodyTapeCustomPartEntity>

    @Query("SELECT * FROM body_tape_presets WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getPendingPresets(userId: Long): List<BodyTapePresetEntity>

    @Query(
        "UPDATE body_measurement_sessions SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markSessionsSynced(userId: Long, uuids: List<String>)

    @Query(
        "UPDATE body_measurements SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markMeasurementsSynced(userId: Long, uuids: List<String>)

    @Query(
        "UPDATE body_tape_custom_parts SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND slot_key IN (:slotKeys)"
    )
    suspend fun markCustomPartsSynced(userId: Long, slotKeys: List<String>)

    @Query(
        "UPDATE body_tape_presets SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:uuids)"
    )
    suspend fun markPresetsSynced(userId: Long, uuids: List<String>)
}
