package com.watchcompanion.app.data.sync

import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.remote.WatchApiService
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody

internal object AvatarSyncHelper {
    private val WEBP_MEDIA_TYPE = "image/webp".toMediaType()

    suspend fun reconcileProfileAvatar(
        service: WatchApiService,
        database: WatchDatabase,
        avatarStorage: AvatarStorage,
        userId: Long,
        serverAvatarUpdatedUtc: Long?
    ) {
        val profileDao = database.profileDao()
        val profile = profileDao.getProfile(userId) ?: return
        when (profile.avatarSyncState) {
            AvatarSyncState.PENDING_UPLOAD -> {
                val localFile = avatarStorage.getAvatarFile(userId)
                if (localFile != null) {
                    val part = MultipartBody.Part.createFormData(
                        name = "file",
                        filename = localFile.name,
                        body = localFile.asRequestBody(WEBP_MEDIA_TYPE)
                    )
                    val updated = service.uploadUserAvatar(userId, part)
                    profileDao.markAvatarSynced(userId, updated.avatarUpdatedUtc)
                }
            }
            AvatarSyncState.PENDING_DELETE -> {
                service.deleteUserAvatar(userId)
                avatarStorage.deleteAvatar(userId)
                profileDao.upsertProfile(
                    profile.copy(
                        localAvatarPath = null,
                        avatarUpdatedUtc = null,
                        avatarSyncState = AvatarSyncState.SYNCED
                    )
                )
            }
            else -> reconcileServerAvatar(service, database, avatarStorage, profile, serverAvatarUpdatedUtc)
        }
    }

    private suspend fun reconcileServerAvatar(
        service: WatchApiService,
        database: WatchDatabase,
        avatarStorage: AvatarStorage,
        profile: UserProfileEntity,
        serverAvatarUpdatedUtc: Long?
    ) {
        val profileDao = database.profileDao()
        val userId = profile.userId
        val localFile = avatarStorage.getAvatarFile(userId)
        if (serverAvatarUpdatedUtc != null &&
            (profile.avatarUpdatedUtc != serverAvatarUpdatedUtc || localFile == null)
        ) {
            val response = service.getUserAvatar(userId)
            val bytes = response.body()?.bytes()
            if (response.isSuccessful && bytes != null && bytes.isNotEmpty()) {
                avatarStorage.saveAvatarBytes(userId, bytes)
                profileDao.upsertProfile(
                    profile.copy(
                        localAvatarPath = avatarStorage.relativePathFor(userId),
                        avatarUpdatedUtc = serverAvatarUpdatedUtc,
                        avatarSyncState = AvatarSyncState.SYNCED
                    )
                )
            }
        } else if (serverAvatarUpdatedUtc == null && (profile.localAvatarPath != null || localFile != null)) {
            avatarStorage.deleteAvatar(userId)
            profileDao.upsertProfile(
                profile.copy(
                    localAvatarPath = null,
                    avatarUpdatedUtc = null,
                    avatarSyncState = AvatarSyncState.SYNCED
                )
            )
        }
    }
}
