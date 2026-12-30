package com.watchcompanion.app.data.sync

import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.WatchApiService
import com.watchcompanion.app.data.remote.dto.DeviceAuthKeyUpdateRequestDto
import com.watchcompanion.app.domain.HelioConfigHelpers
import retrofit2.HttpException

internal object HelioAuthKeySyncHelper {
    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_METHOD_NOT_ALLOWED = 405

    suspend fun reconcile(service: WatchApiService, database: WatchDatabase, store: SecureTokenStore?, userId: Long) {
        if (store == null) return
        val profileDao = database.profileDao()
        val assignments = database.bleSyncQueryDao().getActiveAssignments(userId)
        for (assignment in assignments) {
            val device = profileDao.getDevice(assignment.deviceMac)
            if (device?.driverId == ZeppConstants.DRIVER_ID_ZEPP_HELIO_STRAP) {
                reconcileDevice(service, store, assignment.deviceMac)
            }
        }
    }

    private suspend fun reconcileDevice(service: WatchApiService, store: SecureTokenStore, deviceMac: String) {
        val localKey = store.getDeviceAuthKey(deviceMac)
        val remote = fetchRemoteKeyOrNull(service, deviceMac) ?: return
        val remoteKeyHex = remote.authKey
        when {
            localKey != null && !remote.hasAuthKey -> {
                val hex = localKey.joinToString("") { "%02x".format(it) }
                service.updateDeviceAuthKey(
                    deviceMac = deviceMac,
                    request = DeviceAuthKeyUpdateRequestDto(authKey = hex, verifyBle = false)
                )
            }
            localKey == null && remote.hasAuthKey && !remoteKeyHex.isNullOrBlank() -> {
                HelioConfigHelpers.parseAuthKeyHex(remoteKeyHex)?.let { decoded ->
                    store.saveDeviceAuthKey(deviceMac, decoded)
                }
            }
        }
    }

    private suspend fun fetchRemoteKeyOrNull(service: WatchApiService, deviceMac: String) = try {
        service.getDeviceAuthKey(deviceMac)
    } catch (exc: HttpException) {
        if (exc.code() == HTTP_NOT_FOUND || exc.code() == HTTP_METHOD_NOT_ALLOWED) {
            null
        } else {
            throw exc
        }
    }
}
