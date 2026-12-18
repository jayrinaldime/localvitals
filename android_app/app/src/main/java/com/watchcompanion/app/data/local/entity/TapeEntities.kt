package com.watchcompanion.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "body_measurement_sessions",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "local_date", "measured_ts_utc"]),
        Index(value = ["sync_state"])
    ]
)
data class BodyMeasurementSessionEntity(
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "client_uuid") val clientUuid: String,
    @ColumnInfo(name = "local_date") val localDate: String,
    @ColumnInfo(name = "measured_ts_utc") val measuredTsUtc: Long,
    @ColumnInfo(name = "source") val source: String = "manual",
    @ColumnInfo(name = "source_device_mac") val sourceDeviceMac: String? = null,
    @ColumnInfo(name = "notes") val notes: String = "",
    @ColumnInfo(name = "created_utc") val createdUtc: Long,
    @ColumnInfo(name = "updated_utc") val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc") val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "body_measurements",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [
        Index(value = ["user_id", "session_client_uuid", "part_key"]),
        Index(value = ["sync_state"])
    ]
)
data class BodyMeasurementEntity(
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "client_uuid") val clientUuid: String,
    @ColumnInfo(name = "session_client_uuid") val sessionClientUuid: String,
    @ColumnInfo(name = "part_key") val partKey: String,
    @ColumnInfo(name = "value_cm") val valueCm: Double,
    @ColumnInfo(name = "source") val source: String = "manual",
    @ColumnInfo(name = "created_utc") val createdUtc: Long,
    @ColumnInfo(name = "updated_utc") val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc") val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "body_tape_custom_parts",
    primaryKeys = ["user_id", "slot_key"],
    indices = [Index(value = ["sync_state"])]
)
data class BodyTapeCustomPartEntity(
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "client_uuid") val clientUuid: String,
    @ColumnInfo(name = "slot_key") val slotKey: String,
    @ColumnInfo(name = "label") val label: String,
    @ColumnInfo(name = "created_utc") val createdUtc: Long,
    @ColumnInfo(name = "updated_utc") val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc") val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncState.PENDING_PUSH
)

@Entity(
    tableName = "body_tape_presets",
    primaryKeys = ["user_id", "client_uuid"],
    indices = [Index(value = ["sync_state"])]
)
data class BodyTapePresetEntity(
    @ColumnInfo(name = "user_id") val userId: Long,
    @ColumnInfo(name = "client_uuid") val clientUuid: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "part_keys_json") val partKeysJson: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    @ColumnInfo(name = "created_utc") val createdUtc: Long,
    @ColumnInfo(name = "updated_utc") val updatedUtc: Long,
    @ColumnInfo(name = "deleted_utc") val deletedUtc: Long? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = SyncState.PENDING_PUSH
)
