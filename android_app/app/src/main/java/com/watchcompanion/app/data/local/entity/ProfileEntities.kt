package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "users",
    indices = [
        Index(value = ["slug"], unique = true),
        Index(value = ["profile_sync_state"])
    ]
)
data class UserProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "slug")
    val slug: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "timezone")
    val timezone: String = "UTC",
    @ColumnInfo(name = "unit_system")
    val unitSystem: String = "metric",
    @ColumnInfo(name = "weight_unit")
    val weightUnit: String? = null,
    @ColumnInfo(name = "height_unit")
    val heightUnit: String? = null,
    @ColumnInfo(name = "tape_unit")
    val tapeUnit: String? = null,
    @ColumnInfo(name = "merge_strategy")
    val mergeStrategy: String = "max",
    @ColumnInfo(name = "birth_year")
    val birthYear: Int? = null,
    @ColumnInfo(name = "birth_date")
    val birthDate: String? = null,
    @ColumnInfo(name = "sex")
    val sex: String? = null,
    @ColumnInfo(name = "height_cm")
    val heightCm: Double? = null,
    @ColumnInfo(name = "local_avatar_path")
    val localAvatarPath: String? = null,
    @ColumnInfo(name = "avatar_updated_utc")
    val avatarUpdatedUtc: Long? = null,
    @ColumnInfo(name = "avatar_sync_state")
    val avatarSyncState: String = AvatarSyncState.SYNCED,
    @ColumnInfo(name = "is_default")
    val isDefault: Boolean = false,
    @ColumnInfo(name = "created_utc")
    val createdUtc: Long,
    @ColumnInfo(name = "updated_utc")
    val updatedUtc: Long,
    @ColumnInfo(name = "profile_sync_state")
    val profileSyncState: String = SyncState.SYNCED
)

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey
    @ColumnInfo(name = "device_mac")
    val deviceMac: String,
    @ColumnInfo(name = "name")
    val name: String? = null,
    @ColumnInfo(name = "os_ble_address")
    val osBleAddress: String? = null,
    @ColumnInfo(name = "firmware_rev")
    val firmwareRev: String? = null,
    @ColumnInfo(name = "hardware_rev")
    val hardwareRev: String? = null,
    @ColumnInfo(name = "cap_primary_hex")
    val capPrimaryHex: String? = null,
    @ColumnInfo(name = "cap_extended_hex")
    val capExtendedHex: String? = null,
    @ColumnInfo(name = "capabilities_json")
    val capabilitiesJson: String? = null,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "first_seen_utc")
    val firstSeenUtc: Long,
    @ColumnInfo(name = "last_seen_utc")
    val lastSeenUtc: Long,
    @ColumnInfo(name = "last_server_watch_sync_utc")
    val lastServerWatchSyncUtc: Long? = null,
    @ColumnInfo(name = "driver_id")
    val driverId: String? = null,
    @ColumnInfo(name = "config_schema_json")
    val configSchemaJson: String? = null,
    @ColumnInfo(name = "sync_interval_minutes")
    val syncIntervalMinutes: Int? = null
)

@Entity(
    tableName = "device_assignments",
    primaryKeys = ["user_id", "device_mac"],
    indices = [
        Index(value = ["user_id", "is_active"]),
        Index(value = ["device_mac"]),
        Index(value = ["sync_state"])
    ]
)
data class DeviceAssignmentEntity(
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "device_mac")
    val deviceMac: String,
    @ColumnInfo(name = "label")
    val label: String? = null,
    @ColumnInfo(name = "priority")
    val priority: Int = 100,
    @ColumnInfo(name = "preferred_roles_json")
    val preferredRolesJson: String? = null,
    @ColumnInfo(name = "assigned_at_utc")
    val assignedAtUtc: Long,
    @ColumnInfo(name = "unassigned_at_utc")
    val unassignedAtUtc: Long? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "sync_state")
    val syncState: String = SyncState.SYNCED
)

@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey
    @ColumnInfo(name = "user_id")
    val userId: Long,
    @ColumnInfo(name = "since_utc")
    val sinceUtc: Long = 0L,
    @ColumnInfo(name = "last_server_sync_utc")
    val lastServerSyncUtc: Long? = null,
    @ColumnInfo(name = "last_sync_version")
    val lastSyncVersion: String? = null,
    @ColumnInfo(name = "last_pull_cursor")
    val lastPullCursor: String? = null
)
