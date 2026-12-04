package com.watchcompanion.app.data.local.entity

object SyncState {
    const val SYNCED = "SYNCED"
    const val PENDING_PUSH = "PENDING_PUSH"
}

object AvatarSyncState {
    const val SYNCED = "SYNCED"
    const val PENDING_UPLOAD = "PENDING_UPLOAD"
    const val PENDING_DELETE = "PENDING_DELETE"
}

/**
 * Sentinel user ID for profiles created while completely offline (never yet linked to a server).
 * Atomically remapped to the server-assigned positive ID via [ProfileDao.remapLocalUserId] on connect.
 */
const val OFFLINE_USER_ID = -1L
