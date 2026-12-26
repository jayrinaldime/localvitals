package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.SyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyNoteDao {
    @Query(
        "SELECT * FROM daily_notes " +
            "WHERE user_id = :userId AND local_date = :localDate AND deleted_utc IS NULL LIMIT 1"
    )
    fun observeNote(userId: Long, localDate: String): Flow<DailyNoteEntity?>

    @Query(
        "SELECT * FROM daily_notes " +
            "WHERE user_id = :userId AND deleted_utc IS NULL ORDER BY local_date DESC"
    )
    fun observeNotes(userId: Long): Flow<List<DailyNoteEntity>>

    @Query(
        "SELECT * FROM daily_notes " +
            "WHERE user_id = :userId AND local_date BETWEEN :startDate AND :endDate " +
            "AND deleted_utc IS NULL ORDER BY local_date ASC"
    )
    fun observeNotesRange(userId: Long, startDate: String, endDate: String): Flow<List<DailyNoteEntity>>

    @Query(
        "SELECT * FROM daily_notes " +
            "WHERE user_id = :userId AND local_date = :localDate LIMIT 1"
    )
    suspend fun getNoteIncludingDeleted(userId: Long, localDate: String): DailyNoteEntity?

    @Upsert
    suspend fun upsert(note: DailyNoteEntity)

    @Upsert
    suspend fun upsertAll(notes: List<DailyNoteEntity>)

    @Query(
        "UPDATE daily_notes SET deleted_utc = :deletedUtc, updated_utc = :updatedUtc, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE user_id = :userId AND local_date = :localDate"
    )
    suspend fun softDelete(userId: Long, localDate: String, deletedUtc: Long, updatedUtc: Long)

    @Query(
        "SELECT * FROM daily_notes " +
            "WHERE user_id = :userId AND sync_state = '${SyncState.PENDING_PUSH}' " +
            "ORDER BY local_date ASC"
    )
    suspend fun getPendingPush(userId: Long): List<DailyNoteEntity>

    @Query(
        "UPDATE daily_notes SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND local_date IN (:localDates)"
    )
    suspend fun markSynced(userId: Long, localDates: List<String>)
}
