package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.BodyMeasurementEntity
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.BodyTapeCustomPartEntity
import com.watchcompanion.app.data.local.entity.BodyTapePresetEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.remote.dto.MobileBodyMeasurementDto
import com.watchcompanion.app.data.remote.dto.MobileBodyMeasurementSessionDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPullResponseDto
import com.watchcompanion.app.data.remote.dto.MobileTapeCustomPartDto
import com.watchcompanion.app.data.remote.dto.MobileTapePresetDto
import kotlinx.serialization.json.Json

internal data class PendingTapeBatch(
    val sessions: List<BodyMeasurementSessionEntity> = emptyList(),
    val measurements: List<BodyMeasurementEntity> = emptyList(),
    val customParts: List<BodyTapeCustomPartEntity> = emptyList(),
    val presets: List<BodyTapePresetEntity> = emptyList()
) {
    val isNotEmpty: Boolean
        get() = sessions.isNotEmpty() ||
            measurements.isNotEmpty() ||
            customParts.isNotEmpty() ||
            presets.isNotEmpty()
}

internal object BodyMeasurementSyncHandler {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun collectPending(database: WatchDatabase, userId: Long): PendingTapeBatch {
        val dao = database.tapeDao()
        return PendingTapeBatch(
            sessions = dao.getPendingSessions(userId),
            measurements = dao.getPendingMeasurements(userId),
            customParts = dao.getPendingCustomParts(userId),
            presets = dao.getPendingPresets(userId)
        )
    }

    suspend fun markSynced(database: WatchDatabase, userId: Long, batch: PendingTapeBatch) {
        val dao = database.tapeDao()
        if (batch.sessions.isNotEmpty()) {
            dao.markSessionsSynced(userId, batch.sessions.map { it.clientUuid })
        }
        if (batch.measurements.isNotEmpty()) {
            dao.markMeasurementsSynced(userId, batch.measurements.map { it.clientUuid })
        }
        if (batch.customParts.isNotEmpty()) {
            dao.markCustomPartsSynced(userId, batch.customParts.map { it.slotKey })
        }
        if (batch.presets.isNotEmpty()) {
            dao.markPresetsSynced(userId, batch.presets.map { it.clientUuid })
        }
    }

    suspend fun mergePulledPage(database: WatchDatabase, userId: Long, page: MobileSyncPullResponseDto) {
        val dao = database.tapeDao()
        page.bodyMeasurementSessions.forEach { dto ->
            val existing = dao.findSessionByUuid(userId, dto.clientUuid)
            if (existing == null || dto.updatedUtc >= existing.updatedUtc) {
                dao.upsertSession(dto.toSyncedEntity(userId))
            }
        }
        val measToUpsert = page.bodyMeasurements.mapNotNull { dto ->
            val existing = dao.findMeasurementByUuid(userId, dto.clientUuid)
            if (existing == null || dto.updatedUtc >= existing.updatedUtc) {
                dto.toSyncedEntity(userId)
            } else {
                null
            }
        }
        if (measToUpsert.isNotEmpty()) {
            dao.upsertMeasurements(measToUpsert)
        }
        page.bodyTapeCustomParts.forEach { dto ->
            val existing = dao.findCustomPartBySlot(userId, dto.slotKey)
            if (existing == null || dto.updatedUtc >= existing.updatedUtc) {
                dao.upsertCustomPart(dto.toSyncedEntity(userId))
            }
        }
        page.bodyTapePresets.forEach { dto ->
            val existing = dao.findPresetByUuid(userId, dto.clientUuid)
            if (existing == null || dto.updatedUtc >= existing.updatedUtc) {
                dao.upsertPreset(dto.toSyncedEntity(userId))
            }
        }
    }

    fun BodyMeasurementSessionEntity.toPushDto(): MobileBodyMeasurementSessionDto = MobileBodyMeasurementSessionDto(
        clientUuid = clientUuid,
        localDate = localDate,
        measuredTsUtc = measuredTsUtc,
        source = source,
        sourceDeviceMac = sourceDeviceMac,
        notes = notes,
        createdUtc = createdUtc,
        updatedUtc = updatedUtc,
        deletedUtc = deletedUtc
    )

    fun BodyMeasurementEntity.toPushDto(): MobileBodyMeasurementDto = MobileBodyMeasurementDto(
        clientUuid = clientUuid,
        sessionClientUuid = sessionClientUuid,
        partKey = partKey,
        valueCm = valueCm,
        source = source,
        createdUtc = createdUtc,
        updatedUtc = updatedUtc,
        deletedUtc = deletedUtc
    )

    fun BodyTapeCustomPartEntity.toPushDto(): MobileTapeCustomPartDto = MobileTapeCustomPartDto(
        clientUuid = clientUuid,
        slotKey = slotKey,
        label = label,
        createdUtc = createdUtc,
        updatedUtc = updatedUtc,
        deletedUtc = deletedUtc
    )

    fun BodyTapePresetEntity.toPushDto(): MobileTapePresetDto {
        val keys = runCatching { json.decodeFromString<List<String>>(partKeysJson) }
            .getOrDefault(emptyList())
        return MobileTapePresetDto(
            clientUuid = clientUuid,
            name = name,
            partKeys = keys,
            sortOrder = sortOrder,
            createdUtc = createdUtc,
            updatedUtc = updatedUtc,
            deletedUtc = deletedUtc
        )
    }

    private fun MobileBodyMeasurementSessionDto.toSyncedEntity(userId: Long): BodyMeasurementSessionEntity =
        BodyMeasurementSessionEntity(
            userId = userId,
            clientUuid = clientUuid,
            localDate = localDate,
            measuredTsUtc = measuredTsUtc,
            source = source,
            sourceDeviceMac = sourceDeviceMac,
            notes = notes,
            createdUtc = createdUtc,
            updatedUtc = updatedUtc,
            deletedUtc = deletedUtc,
            syncState = SyncState.SYNCED
        )

    private fun MobileBodyMeasurementDto.toSyncedEntity(userId: Long): BodyMeasurementEntity = BodyMeasurementEntity(
        userId = userId,
        clientUuid = clientUuid,
        sessionClientUuid = sessionClientUuid,
        partKey = partKey,
        valueCm = valueCm,
        source = source,
        createdUtc = createdUtc,
        updatedUtc = updatedUtc,
        deletedUtc = deletedUtc,
        syncState = SyncState.SYNCED
    )

    private fun MobileTapeCustomPartDto.toSyncedEntity(userId: Long): BodyTapeCustomPartEntity =
        BodyTapeCustomPartEntity(
            userId = userId,
            clientUuid = clientUuid,
            slotKey = slotKey,
            label = label,
            createdUtc = createdUtc,
            updatedUtc = updatedUtc,
            deletedUtc = deletedUtc,
            syncState = SyncState.SYNCED
        )

    private fun MobileTapePresetDto.toSyncedEntity(userId: Long): BodyTapePresetEntity = BodyTapePresetEntity(
        userId = userId,
        clientUuid = clientUuid,
        name = name,
        partKeysJson = json.encodeToString(partKeys),
        sortOrder = sortOrder,
        createdUtc = createdUtc,
        updatedUtc = updatedUtc,
        deletedUtc = deletedUtc,
        syncState = SyncState.SYNCED
    )
}
