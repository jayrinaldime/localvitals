package com.watchcompanion.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.DeviceConfigEntity
import com.watchcompanion.app.data.local.entity.SyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceConfigDao {
    @Query(
        "SELECT * FROM desired_device_configs " +
            "WHERE device_mac = :deviceMac AND deleted_utc IS NULL ORDER BY config_key ASC"
    )
    fun observeDesiredConfigs(deviceMac: String): Flow<List<DesiredDeviceConfigEntity>>

    @Query(
        "SELECT * FROM desired_device_configs " +
            "WHERE device_mac = :deviceMac AND deleted_utc IS NULL ORDER BY config_key ASC"
    )
    suspend fun getActiveDesiredConfigs(deviceMac: String): List<DesiredDeviceConfigEntity>

    @Query(
        "SELECT * FROM desired_device_configs " +
            "WHERE device_mac = :deviceMac AND config_key = :configKey LIMIT 1"
    )
    suspend fun getDesiredConfigIncludingDeleted(deviceMac: String, configKey: String): DesiredDeviceConfigEntity?

    @Upsert
    suspend fun upsertDesiredConfig(config: DesiredDeviceConfigEntity)

    @Upsert
    suspend fun upsertDesiredConfigs(configs: List<DesiredDeviceConfigEntity>)

    @Query(
        "UPDATE desired_device_configs SET deleted_utc = :deletedUtc, updated_utc = :updatedUtc, " +
            "sync_state = '${SyncState.PENDING_PUSH}' " +
            "WHERE device_mac = :deviceMac AND config_key = :configKey"
    )
    suspend fun softDeleteDesiredConfig(deviceMac: String, configKey: String, deletedUtc: Long, updatedUtc: Long)

    @Query(
        "UPDATE desired_device_configs SET applied_utc = :appliedUtc " +
            "WHERE device_mac = :deviceMac AND config_key = :configKey AND deleted_utc IS NULL"
    )
    suspend fun markDesiredConfigApplied(deviceMac: String, configKey: String, appliedUtc: Long)

    @Query(
        "SELECT * FROM desired_device_configs " +
            "WHERE sync_state = '${SyncState.PENDING_PUSH}' ORDER BY updated_utc ASC"
    )
    suspend fun getPendingDesiredPush(): List<DesiredDeviceConfigEntity>

    @Query(
        "UPDATE desired_device_configs SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE device_mac = :deviceMac AND config_key IN (:configKeys)"
    )
    suspend fun markDesiredSynced(deviceMac: String, configKeys: List<String>)

    @Query(
        "SELECT * FROM device_configs WHERE device_mac = :deviceMac ORDER BY config_key ASC"
    )
    fun observeActualConfigs(deviceMac: String): Flow<List<DeviceConfigEntity>>

    @Query(
        "SELECT * FROM device_configs WHERE device_mac = :deviceMac ORDER BY config_key ASC"
    )
    suspend fun getActualConfigs(deviceMac: String): List<DeviceConfigEntity>

    @Upsert
    suspend fun upsertActualConfig(config: DeviceConfigEntity)

    @Upsert
    suspend fun upsertActualConfigs(configs: List<DeviceConfigEntity>)

    @Query("SELECT * FROM device_configs WHERE sync_state = '${SyncState.PENDING_PUSH}'")
    suspend fun getAllPendingActualPush(): List<DeviceConfigEntity>

    @Query(
        "SELECT * FROM device_configs " +
            "WHERE device_mac = :deviceMac AND sync_state = '${SyncState.PENDING_PUSH}'"
    )
    suspend fun getPendingActualPush(deviceMac: String): List<DeviceConfigEntity>

    @Query(
        "UPDATE device_configs SET sync_state = '${SyncState.SYNCED}' " +
            "WHERE device_mac = :deviceMac AND config_key IN (:configKeys)"
    )
    suspend fun markActualSynced(deviceMac: String, configKeys: List<String>)
}
