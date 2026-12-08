package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.WaterLogEntity
import com.watchcompanion.app.data.remote.dto.MobileBodyHeightDto
import com.watchcompanion.app.data.remote.dto.MobileBodyWeightDto
import com.watchcompanion.app.data.remote.dto.MobileDailyNoteDto
import com.watchcompanion.app.data.remote.dto.MobileDesiredConfigDto
import com.watchcompanion.app.data.remote.dto.MobileFoodItemDto
import com.watchcompanion.app.data.remote.dto.MobileMealComboDto
import com.watchcompanion.app.data.remote.dto.MobileMealComboItemDto
import com.watchcompanion.app.data.remote.dto.MobileMealEntryDto
import com.watchcompanion.app.data.remote.dto.MobileNutritionGoalDto
import com.watchcompanion.app.data.remote.dto.MobilePendingMealPhotoDto
import com.watchcompanion.app.data.remote.dto.MobileWaterLogDto

/**
 * Pure, deterministic conflict resolution for bidirectional phone <-> server sync.
 * Mirrors `core/src/core/sync/mobile.py` so phone and server always converge identically:
 * - `daily_notes`: non-destructive field-level merge + `updated_utc` LWW + `deleted_utc` tombstones.
 * - `body_weight_logs`, `body_height_logs`, `desired_device_configs`: `updated_utc` LWW + tombstones.
 */
object ConflictMerger {
    fun mergeDailyNote(local: DailyNoteEntity?, incoming: MobileDailyNoteDto, userId: Long): DailyNoteEntity {
        val fromServer = incoming.toSyncedEntity(userId)
        if (local == null || local.syncState == SyncState.SYNCED) {
            return fromServer
        }
        val tombstoneResolution = resolveDailyNoteTombstone(local, incoming, fromServer)
        return tombstoneResolution ?: mergeLiveDailyNoteFields(local, incoming, fromServer, userId)
    }

    private fun resolveDailyNoteTombstone(
        local: DailyNoteEntity,
        incoming: MobileDailyNoteDto,
        fromServer: DailyNoteEntity
    ): DailyNoteEntity? {
        val incomingEffectiveTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
        val localEffectiveTs = maxOf(local.updatedUtc, local.deletedUtc ?: 0L)
        return when {
            incoming.deletedUtc != null -> {
                if (incomingEffectiveTs >= localEffectiveTs) {
                    fromServer.copy(updatedUtc = maxOf(local.updatedUtc, incoming.updatedUtc))
                } else {
                    local
                }
            }
            local.deletedUtc != null -> {
                if (incoming.updatedUtc > local.deletedUtc) fromServer else local
            }
            else -> null
        }
    }

    private fun mergeLiveDailyNoteFields(
        local: DailyNoteEntity,
        incoming: MobileDailyNoteDto,
        fromServer: DailyNoteEntity,
        userId: Long
    ): DailyNoteEntity {
        val incomingIsNewer = incoming.updatedUtc >= local.updatedUtc
        val merged = DailyNoteEntity(
            userId = userId,
            localDate = incoming.localDate,
            actualSleepStart = mergeNullable(local.actualSleepStart, incoming.actualSleepStart, incomingIsNewer),
            actualSleepEnd = mergeNullable(local.actualSleepEnd, incoming.actualSleepEnd, incomingIsNewer),
            actualSleepQuality = mergeNullable(local.actualSleepQuality, incoming.actualSleepQuality, incomingIsNewer),
            napWindowsJson = mergeNullable(local.napWindowsJson, incoming.napWindowsJson, incomingIsNewer),
            tagsJson = mergeNullable(local.tagsJson, incoming.tagsJson, incomingIsNewer),
            notes = mergeNotesText(local.notes, incoming.notes, incomingIsNewer),
            createdUtc = minOf(local.createdUtc, incoming.createdUtc),
            updatedUtc = maxOf(local.updatedUtc, incoming.updatedUtc),
            deletedUtc = null,
            syncState = SyncState.SYNCED
        )
        return if (merged.matchesContentOf(fromServer)) merged else merged.copy(syncState = SyncState.PENDING_PUSH)
    }

    private fun DailyNoteEntity.matchesContentOf(other: DailyNoteEntity): Boolean =
        actualSleepStart == other.actualSleepStart &&
            actualSleepEnd == other.actualSleepEnd &&
            actualSleepQuality == other.actualSleepQuality &&
            napWindowsJson == other.napWindowsJson &&
            tagsJson == other.tagsJson &&
            notes == other.notes

    fun mergeBodyWeight(local: BodyWeightEntity?, incoming: MobileBodyWeightDto, userId: Long): BodyWeightEntity {
        val fromServer = incoming.toSyncedEntity(userId)
        if (local == null || local.syncState == SyncState.SYNCED) {
            return fromServer
        }
        val incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
        val localTs = maxOf(local.updatedUtc, local.deletedUtc ?: 0L)
        return if (incomingTs >= localTs) fromServer else local
    }

    fun mergeBodyHeight(local: BodyHeightEntity?, incoming: MobileBodyHeightDto, userId: Long): BodyHeightEntity {
        val fromServer = incoming.toSyncedEntity(userId)
        if (local == null || local.syncState == SyncState.SYNCED) {
            return fromServer
        }
        val incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
        val localTs = maxOf(local.updatedUtc, local.deletedUtc ?: 0L)
        return if (incomingTs >= localTs) fromServer else local
    }

    fun mergeDesiredConfig(
        local: DesiredDeviceConfigEntity?,
        incoming: MobileDesiredConfigDto
    ): DesiredDeviceConfigEntity {
        val fromServer = incoming.toSyncedEntity()
        if (local == null || local.syncState == SyncState.SYNCED) {
            return fromServer
        }
        val incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
        val localTs = maxOf(local.updatedUtc, local.deletedUtc ?: 0L)
        return if (incomingTs >= localTs) fromServer else local
    }

    fun mergeFoodItem(local: FoodItemEntity?, incoming: MobileFoodItemDto, userId: Long): FoodItemEntity = lwwMerge(
        local = local,
        fromServer = incoming.toSyncedEntity(userId),
        localSyncState = local?.syncState,
        localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
        incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
    )

    fun mergeMealCombo(local: MealComboEntity?, incoming: MobileMealComboDto, userId: Long): MealComboEntity = lwwMerge(
        local = local,
        fromServer = incoming.toSyncedEntity(userId),
        localSyncState = local?.syncState,
        localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
        incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
    )

    fun mergeMealComboItem(
        local: MealComboItemEntity?,
        incoming: MobileMealComboItemDto,
        userId: Long
    ): MealComboItemEntity = lwwMerge(
        local = local,
        fromServer = incoming.toSyncedEntity(userId),
        localSyncState = local?.syncState,
        localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
        incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
    )

    fun mergeNutritionGoal(
        local: NutritionGoalEntity?,
        incoming: MobileNutritionGoalDto,
        userId: Long
    ): NutritionGoalEntity = lwwMerge(
        local = local,
        fromServer = incoming.toSyncedEntity(userId),
        localSyncState = local?.syncState,
        localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
        incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
    )

    fun mergeMealEntry(local: MealEntryEntity?, incoming: MobileMealEntryDto, userId: Long): MealEntryEntity = lwwMerge(
        local = local,
        fromServer = incoming.toSyncedEntity(userId),
        localSyncState = local?.syncState,
        localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
        incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
    )

    fun mergeWaterLog(local: WaterLogEntity?, incoming: MobileWaterLogDto, userId: Long): WaterLogEntity = lwwMerge(
        local = local,
        fromServer = incoming.toSyncedEntity(userId),
        localSyncState = local?.syncState,
        localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
        incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
    )

    fun mergePendingMealPhoto(
        local: PendingMealPhotoEntity?,
        incoming: MobilePendingMealPhotoDto,
        userId: Long
    ): PendingMealPhotoEntity {
        val localHasImage = local?.hasImage == true && incoming.deletedUtc == null
        val mergedHasImage = incoming.deletedUtc == null && (incoming.hasImage || localHasImage)
        val mergedImageSynced = when {
            incoming.deletedUtc != null -> false
            incoming.hasImage -> true
            else -> local?.imageSynced == true
        }
        val fromServer = incoming.toSyncedEntity(userId, localImageSynced = mergedImageSynced)
            .copy(hasImage = mergedHasImage)
        return lwwMerge(
            local = local,
            fromServer = fromServer,
            localSyncState = local?.syncState,
            localTs = if (local == null) 0L else maxOf(local.updatedUtc, local.deletedUtc ?: 0L),
            incomingTs = maxOf(incoming.updatedUtc, incoming.deletedUtc ?: 0L)
        )
    }

    private fun <T> lwwMerge(local: T?, fromServer: T, localSyncState: String?, localTs: Long, incomingTs: Long): T {
        if (local == null || localSyncState == SyncState.SYNCED) {
            return fromServer
        }
        return if (incomingTs >= localTs) fromServer else local
    }

    private fun <T> mergeNullable(localVal: T?, incomingVal: T?, incomingIsNewer: Boolean): T? = when {
        localVal == null -> incomingVal
        incomingVal == null -> localVal
        localVal == incomingVal -> localVal
        incomingIsNewer -> incomingVal
        else -> localVal
    }

    private fun mergeNotesText(localNotes: String, incomingNotes: String, incomingIsNewer: Boolean): String {
        val localTrim = localNotes.trim()
        val incomingTrim = incomingNotes.trim()
        return when {
            localTrim.isEmpty() -> incomingTrim
            incomingTrim.isEmpty() -> localTrim
            localTrim == incomingTrim -> localTrim
            incomingIsNewer -> incomingTrim
            else -> localTrim
        }
    }
}
