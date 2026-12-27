package com.watchcompanion.app.ble.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class ScannedWatch(
    val deviceMac: String,
    val name: String?,
    val rssi: Int,
    val isLikelyWatch: Boolean,
    val driverId: String = ZeppConstants.DRIVER_ID_HK13
)

interface WatchScanner {
    fun scan(): Flow<ScannedWatch>
}

/**
 * Cold BLE advertisement scanner using Android 15+ [android.bluetooth.le.BluetoothLeScanner].
 * Checks `BLUETOOTH_SCAN` permission at scan start (never at app launch).
 */
class BleScanner(private val context: Context) : WatchScanner {
    private val appContext = context.applicationContext

    @SuppressLint("MissingPermission")
    override fun scan(): Flow<ScannedWatch> = callbackFlow {
        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.BLUETOOTH_SCAN
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            close(BlePermissionException("BLUETOOTH_SCAN permission is required"))
            return@callbackFlow
        }

        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        val leScanner = adapter?.bluetoothLeScanner
        if (leScanner == null || !adapter.isEnabled) {
            close(GattConnectionException("Bluetooth is turned off or BLE scanner unavailable"))
            return@callbackFlow
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                emitIfWatch(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach(::emitIfWatch)
            }

            override fun onScanFailed(errorCode: Int) {
                close(GattConnectionException("BLE scan failed with errorCode=$errorCode"))
            }

            private fun emitIfWatch(result: ScanResult) {
                val device = result.device ?: return
                val rawAddress = device.address ?: return
                val mac = BleConstants.normalizeMac(rawAddress)
                val name = (result.scanRecord?.deviceName ?: device.name)?.trim()?.takeIf { it.isNotEmpty() }
                val serviceUuids = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
                val isHelioUuid = serviceUuids.any { it == ZeppConstants.HUAMI_SERVICE_UUID }
                val isHelioName = name != null &&
                    ZeppConstants.ADVERTISED_NAME_PREFIXES.any {
                        name.startsWith(it, ignoreCase = true)
                    }
                val isHelio = isHelioUuid || isHelioName
                val matchesUuid = isHelioUuid || serviceUuids.any { it in BleConstants.WATCH_SERVICE_HINTS }
                val matchesName = isHelioName || BleConstants.isLikelyWatchName(name)
                if (!matchesUuid && !matchesName && name == null) return

                trySend(
                    ScannedWatch(
                        deviceMac = mac,
                        name = name,
                        rssi = result.rssi,
                        isLikelyWatch = matchesUuid || matchesName,
                        driverId = if (isHelio) {
                            ZeppConstants.DRIVER_ID_ZEPP_HELIO_STRAP
                        } else {
                            ZeppConstants.DRIVER_ID_HK13
                        }
                    )
                )
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        leScanner.startScan(null, settings, callback)

        awaitClose {
            runCatching { leScanner.stopScan(callback) }
        }
    }
}
