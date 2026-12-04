package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.SyncCursorEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM users ORDER BY is_default DESC, display_name ASC")
    fun observeProfiles(): Flow<List<UserProfileEntity>>

    @Query("SELECT * FROM users WHERE user_id = :userId LIMIT 1")
    fun observeProfile(userId: Long): Flow<UserProfileEntity?>

    @Query("SELECT * FROM users WHERE user_id = :userId LIMIT 1")
    suspend fun getProfile(userId: Long): UserProfileEntity?

    @Upsert
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Upsert
    suspend fun upsertProfiles(profiles: List<UserProfileEntity>)

    @Query(
        "SELECT * FROM users WHERE profile_sync_state = '${SyncState.PENDING_PUSH}' " +
            "OR avatar_sync_state != '${AvatarSyncState.SYNCED}'"
    )
    suspend fun getPendingProfileUpdates(): List<UserProfileEntity>

    @Query("UPDATE users SET profile_sync_state = '${SyncState.SYNCED}' WHERE user_id = :userId")
    suspend fun markProfileSynced(userId: Long)

    @Query(
        "UPDATE users SET avatar_sync_state = '${AvatarSyncState.SYNCED}', " +
            "avatar_updated_utc = :avatarUpdatedUtc WHERE user_id = :userId"
    )
    suspend fun markAvatarSynced(userId: Long, avatarUpdatedUtc: Long?)

    @Query("SELECT * FROM devices WHERE device_mac = :deviceMac LIMIT 1")
    suspend fun getDevice(deviceMac: String): DeviceEntity?

    @Upsert
    suspend fun upsertDevice(device: DeviceEntity)

    @Query("SELECT * FROM devices WHERE is_archived = 0 ORDER BY last_seen_utc DESC")
    fun observeActiveDevices(): Flow<List<DeviceEntity>>

    @Upsert
    suspend fun upsertDeviceAssignment(assignment: DeviceAssignmentEntity)

    @Query(
        "SELECT * FROM device_assignments WHERE user_id = :userId AND is_active = 1 " +
            "ORDER BY priority ASC, assigned_at_utc DESC"
    )
    fun observeActiveAssignments(userId: Long): Flow<List<DeviceAssignmentEntity>>

    @Query(
        "SELECT * FROM device_assignments WHERE user_id = :userId " +
            "AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingAssignments(userId: Long): List<DeviceAssignmentEntity>

    @Query(
        "UPDATE device_assignments SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE user_id = :userId AND device_mac = :deviceMac"
    )
    suspend fun markAssignmentSynced(userId: Long, deviceMac: String)

    @Query("SELECT * FROM sync_cursors WHERE user_id = :userId LIMIT 1")
    fun observeSyncCursor(userId: Long): Flow<SyncCursorEntity?>

    @Query("SELECT * FROM sync_cursors WHERE user_id = :userId LIMIT 1")
    suspend fun getSyncCursor(userId: Long): SyncCursorEntity?

    @Upsert
    suspend fun upsertSyncCursor(cursor: SyncCursorEntity)

    @Query("UPDATE sync_cursors SET since_utc = 0, last_pull_cursor = NULL WHERE user_id = :userId")
    suspend fun resetSyncCursor(userId: Long)
}
