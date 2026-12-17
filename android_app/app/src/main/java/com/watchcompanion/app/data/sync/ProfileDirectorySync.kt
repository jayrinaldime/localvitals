package com.watchcompanion.app.data.sync

import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.data.local.dao.ProfileDao
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.remote.WatchApiService
import com.watchcompanion.app.data.remote.dto.UserCreateRequestDto
import com.watchcompanion.app.data.remote.dto.UserProfileDto
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object ProfileDirectorySync {
    fun buildUserUpdatePayload(profile: UserProfileEntity): JsonObject = buildJsonObject {
        put("display_name", profile.displayName)
        put("timezone", profile.timezone)
        put("unit_system", profile.unitSystem)
        profile.weightUnit?.let { put("weight_unit", it) }
        profile.heightUnit?.let { put("height_unit", it) }
        profile.tapeUnit?.let { put("tape_unit", it) }
        put("merge_strategy", profile.mergeStrategy)
        put("birth_year", profile.birthYear?.let { JsonPrimitive(it) } ?: JsonNull)
        put("birth_date", profile.birthDate?.let { JsonPrimitive(it) } ?: JsonNull)
        put("sex", profile.sex?.let { JsonPrimitive(it) } ?: JsonNull)
        profile.heightCm?.let { put("height_cm", it) }
    }

    suspend fun refreshProfileDirectory(
        service: WatchApiService,
        profileDao: ProfileDao,
        clock: Clock
    ): List<UserProfileEntity> {
        val now = clock.nowEpochSeconds()
        val remote = service.getUsers()
        val merged = remote.map { dto ->
            val existing = profileDao.getProfile(dto.userId)
            if (existing != null && existing.profileSyncState == SyncState.PENDING_PUSH) {
                existing
            } else {
                mapProfileDto(dto, existing = existing, now = now)
            }
        }
        if (merged.isNotEmpty()) {
            profileDao.upsertProfiles(merged)
        }
        return merged
    }

    suspend fun createProfile(
        service: WatchApiService,
        profileDao: ProfileDao,
        clock: Clock,
        request: UserCreateRequestDto
    ): UserProfileEntity {
        val created = service.createUser(request)
        val entity = mapProfileDto(created, existing = null, now = clock.nowEpochSeconds())
        profileDao.upsertProfile(entity)
        return entity
    }

    fun mapProfileDto(dto: UserProfileDto, existing: UserProfileEntity?, now: Long): UserProfileEntity =
        UserProfileEntity(
            userId = dto.userId,
            slug = dto.slug,
            displayName = dto.displayName,
            timezone = dto.timezone,
            unitSystem = dto.unitSystem,
            weightUnit = dto.weightUnit ?: existing?.weightUnit,
            heightUnit = dto.heightUnit ?: existing?.heightUnit,
            tapeUnit = dto.tapeUnit ?: existing?.tapeUnit,
            mergeStrategy = dto.mergeStrategy,
            birthYear = dto.birthYear ?: parseBirthYearFromDate(dto.birthDate),
            birthDate = dto.birthDate,
            sex = dto.sex,
            heightCm = dto.heightCm,
            localAvatarPath = existing?.localAvatarPath,
            avatarUpdatedUtc = existing?.avatarUpdatedUtc,
            avatarSyncState = existing?.avatarSyncState ?: AvatarSyncState.SYNCED,
            isDefault = dto.isDefault,
            createdUtc = if (dto.createdUtc > 0L) dto.createdUtc else (existing?.createdUtc ?: now),
            updatedUtc = maxOf(dto.updatedUtc, existing?.updatedUtc ?: 0L, now),
            profileSyncState = SyncState.SYNCED
        )

    internal fun parseBirthYearFromDate(birthDate: String?): Int? {
        if (birthDate.isNullOrBlank() || birthDate.length < 4) return null
        return birthDate.take(4).toIntOrNull()
    }
}
