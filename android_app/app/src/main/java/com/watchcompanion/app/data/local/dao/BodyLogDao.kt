package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.SyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface BodyLogDao {
    @Query(
        "SELECT * FROM body_weight_logs " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY local_date DESC, measured_ts_utc DESC"
    )
    fun observeWeightLogs(userId: Long): Flow<List<BodyWeightEntity>>

    @Query(
        "SELECT * FROM body_weight_logs " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY local_date DESC, measured_ts_utc DESC LIMIT 1"
    )
    fun observeLatestWeight(userId: Long): Flow<BodyWeightEntity?>

    @Query(
        "SELECT * FROM body_weight_logs " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun getWeightIncludingDeleted(userId: Long, clientUuid: String): BodyWeightEntity?

    @Upsert
    suspend fun upsertWeight(entry: BodyWeightEntity)

    @Upsert
    suspend fun upsertWeights(entries: List<BodyWeightEntity>)

    @Query(
        "UPDATE body_weight_logs SET deleted_utc = :deletedUtc, updated_utc = :updatedUtc, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid"
    )
    suspend fun softDeleteWeight(userId: Long, clientUuid: String, deletedUtc: Long, updatedUtc: Long)

    @Query(
        "SELECT * FROM body_weight_logs " +
            "WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}' " +
            "ORDER BY measured_ts_utc ASC"
    )
    suspend fun getPendingWeightPush(userId: Long): List<BodyWeightEntity>

    @Query(
        "UPDATE body_weight_logs SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markWeightsSynced(userId: Long, clientUuids: List<String>)

    @Query(
        "SELECT * FROM body_height_logs " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY local_date DESC, measured_ts_utc DESC"
    )
    fun observeHeightLogs(userId: Long): Flow<List<BodyHeightEntity>>

    @Query(
        "SELECT * FROM body_height_logs " +
            "WHERE user_id = :userId AND deleted_utc IS NULL " +
            "ORDER BY local_date DESC, measured_ts_utc DESC LIMIT 1"
    )
    fun observeLatestHeight(userId: Long): Flow<BodyHeightEntity?>

    @Query(
        "SELECT * FROM body_height_logs " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid LIMIT 1"
    )
    suspend fun getHeightIncludingDeleted(userId: Long, clientUuid: String): BodyHeightEntity?

    @Upsert
    suspend fun upsertHeight(entry: BodyHeightEntity)

    @Upsert
    suspend fun upsertHeights(entries: List<BodyHeightEntity>)

    @Query(
        "UPDATE body_height_logs SET deleted_utc = :deletedUtc, updated_utc = :updatedUtc, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND client_uuid = :clientUuid"
    )
    suspend fun softDeleteHeight(userId: Long, clientUuid: String, deletedUtc: Long, updatedUtc: Long)

    @Query(
        "SELECT * FROM body_height_logs " +
            "WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}' " +
            "ORDER BY measured_ts_utc ASC"
    )
    suspend fun getPendingHeightPush(userId: Long): List<BodyHeightEntity>

    @Query(
        "UPDATE body_height_logs SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND client_uuid IN (:clientUuids)"
    )
    suspend fun markHeightsSynced(userId: Long, clientUuids: List<String>)
}
