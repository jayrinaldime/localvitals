package com.watchcompanion.app.ble.tape

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.watchcompanion.app.ble.protocol.RenphoTapeCodecs
import com.watchcompanion.app.ble.protocol.TapeBodyPart
import com.watchcompanion.app.ble.protocol.TapeLiveDebouncer
import com.watchcompanion.app.ble.protocol.TapeOfflineSession
import com.watchcompanion.app.ble.protocol.TapeOfflineSessionAssembler
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.CoroutineDispatchers
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface TapeConnectionState {
    data object Idle : TapeConnectionState
    data object Scanning : TapeConnectionState
    data class Nearby(val deviceName: String, val macAddress: String?) : TapeConnectionState
    data class Connected(val deviceName: String, val macAddress: String?) : TapeConnectionState
    data object Sleeping : TapeConnectionState
}

sealed interface TapeBleEvent {
    data class LiveReading(val valueCm: Double, val part: TapeBodyPart?, val isSleeping: Boolean) : TapeBleEvent

    data class SavePart(val part: TapeBodyPart?, val valueCm: Double) : TapeBleEvent
    data object SaveAll : TapeBleEvent
    data class PartSwitched(val part: TapeBodyPart) : TapeBleEvent
    data class OfflinePrompt(val count: Int) : TapeBleEvent
    data class OfflineSessionPulled(val session: TapeOfflineSession) : TapeBleEvent
    data object Disconnected : TapeBleEvent
}

interface RenphoTapeClient {
    val connectionState: StateFlow<TapeConnectionState>
    val events: SharedFlow<TapeBleEvent>
    fun startPassiveScan(autoConnect: Boolean)
    fun stop()
    suspend fun jumpToPart(part: TapeBodyPart)
    suspend fun pullOfflineSessions(count: Int)
    suspend fun ackOffline()
}

/**
 * Zero-pairing BLE auto-detect client for the Renpho R-Y002 smart tape measure.
 * Uses passive manufacturer-data/name scanning (`0x1A10` / `R-Y002`) and connects
 * with `TRANSPORT_LE` (no SMP bonding) when awake during a capture session.
 */
@SuppressLint("MissingPermission")
class RenphoTapeBleClient(
    private val context: Context,
    private val clock: Clock,
    dispatchers: CoroutineDispatchers,
    private val onSeenTimestamp: ((Long) -> Unit)? = null
) : RenphoTapeClient {
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val writeMutex = Mutex()
    private val debouncer = TapeLiveDebouncer()
    private val offlineAssembler = TapeOfflineSessionAssembler()

    private val _connectionState = MutableStateFlow<TapeConnectionState>(TapeConnectionState.Idle)
    override val connectionState: StateFlow<TapeConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<TapeBleEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<TapeBleEvent> = _events.asSharedFlow()

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var scanCallback: ScanCallback? = null
    private var autoConnectOnDetect = false
    private var connecting = false

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    override fun startPassiveScan(autoConnect: Boolean) {
        autoConnectOnDetect = autoConnect
        val hasScan = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_SCAN
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasScan) {
            Log.w(TAG, "BLUETOOTH_SCAN not granted; skipping passive scan")
            return
        }
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: run {
            Log.w(TAG, "BluetoothLeScanner unavailable (adapter off?)")
            return
        }
        if (scanCallback != null) return
        if (_connectionState.value is TapeConnectionState.Connected) return

        Log.d(TAG, "Starting passive scan (autoConnect=$autoConnect)")
        _connectionState.value = TapeConnectionState.Scanning
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach(::handleScanResult)
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "Scan failed errorCode=$errorCode")
                scanCallback = null
                _connectionState.value = TapeConnectionState.Idle
            }
        }
        scanCallback = cb
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching { scanner.startScan(null, settings, cb) }
            .onFailure { err ->
                Log.w(TAG, "startScan threw ${err.message}")
                scanCallback = null
                _connectionState.value = TapeConnectionState.Idle
            }
    }

    private fun handleScanResult(result: ScanResult) {
        val record = result.scanRecord
        val mfgData = record?.getManufacturerSpecificData(RenphoTapeCodecs.COMPANY_ID)
        val serviceUuids = record?.serviceUuids?.map { it.uuid.toString() }.orEmpty()
        val devName = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
        val parsed = RenphoTapeCodecs.parseAdvertisement(
            localName = devName,
            manufacturerData = mfgData,
            serviceUuids = serviceUuids
        ) ?: return

        Log.d(TAG, "Detected tape: name=${parsed.deviceName} mac=${parsed.macAddress ?: result.device.address}")
        onSeenTimestamp?.invoke(clock.nowEpochSeconds())
        if (autoConnectOnDetect && !connecting && gatt == null) {
            connecting = true
            stopScanOnly()
            connectDevice(result.device, parsed.deviceName, parsed.macAddress)
        } else if (_connectionState.value !is TapeConnectionState.Connected) {
            _connectionState.value = TapeConnectionState.Nearby(
                deviceName = parsed.deviceName,
                macAddress = parsed.macAddress ?: result.device.address
            )
        }
    }

    override fun stop() {
        autoConnectOnDetect = false
        connecting = false
        stopScanOnly()
        debouncer.reset()
        offlineAssembler.clear()
        runCatching {
            gatt?.disconnect()
            gatt?.close()
        }
        gatt = null
        writeChar = null
        _connectionState.value = TapeConnectionState.Idle
    }

    override suspend fun jumpToPart(part: TapeBodyPart) {
        val frame = RenphoTapeCodecs.buildLedJumpCommand(part) ?: return
        writeBytes(frame)
    }

    override suspend fun pullOfflineSessions(count: Int) {
        for (idx in 1..count.coerceAtMost(32)) {
            writeBytes(RenphoTapeCodecs.buildPullOfflineSessionCommand(idx))
        }
    }

    override suspend fun ackOffline() {
        writeBytes(RenphoTapeCodecs.buildOfflineAckCommand())
    }

    private fun stopScanOnly() {
        val cb = scanCallback ?: return
        scanCallback = null
        runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    private fun connectDevice(device: BluetoothDevice, name: String, mac: String?) {
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connecting = false
                    debouncer.reset()
                    offlineAssembler.clear()
                    _connectionState.value = TapeConnectionState.Connected(name, mac ?: device.address)
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connecting = false
                    writeChar = null
                    runCatching { g.close() }
                    if (gatt === g) gatt = null
                    val wasSleeping = _connectionState.value is TapeConnectionState.Sleeping
                    _connectionState.value = if (wasSleeping) {
                        TapeConnectionState.Sleeping
                    } else {
                        TapeConnectionState.Idle
                    }
                    scope.launch { _events.emit(TapeBleEvent.Disconnected) }
                    if (autoConnectOnDetect) {
                        startPassiveScan(autoConnect = true)
                    }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) return
                val svc = g.getService(UUID.fromString(RenphoTapeCodecs.SERVICE_UUID)) ?: return
                writeChar = svc.getCharacteristic(UUID.fromString(RenphoTapeCodecs.CHAR_WRITE_UUID))
                val notifyChar = svc.getCharacteristic(
                    UUID.fromString(RenphoTapeCodecs.CHAR_NOTIFY_UUID)
                ) ?: return
                g.setCharacteristicNotification(notifyChar, true)
                val cccd = notifyChar.getDescriptor(UUID.fromString(CCCD_UUID)) ?: return
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    scope.launch { writeBytes(RenphoTapeCodecs.buildOnlineInitCommand()) }
                }
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleNotify(value)
            }
        }
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun handleNotify(bytes: ByteArray) {
        val frame = RenphoTapeCodecs.parseFrame(bytes) ?: return
        scope.launch {
            when (frame.cmd) {
                RenphoTapeCodecs.CMD_LIVE_MEASUREMENT -> handleLiveMeasurement(frame.payload)
                RenphoTapeCodecs.CMD_SWITCH_PART -> {
                    val part = RenphoTapeCodecs.decodeSwitchPart(frame.payload) ?: return@launch
                    _events.emit(TapeBleEvent.PartSwitched(part))
                }
                RenphoTapeCodecs.CMD_OFFLINE_STATUS -> {
                    val status = RenphoTapeCodecs.decodeOfflineStatus(frame.payload) ?: return@launch
                    if (status.hasPending && status.count > 0) {
                        _events.emit(TapeBleEvent.OfflinePrompt(status.count))
                    }
                }
                RenphoTapeCodecs.CMD_OFFLINE_RECORD -> {
                    val page = RenphoTapeCodecs.decodeOfflineRecordPage(frame.payload) ?: return@launch
                    val completed = offlineAssembler.addPage(page)
                    if (completed != null) {
                        _events.emit(TapeBleEvent.OfflineSessionPulled(completed))
                    }
                }
            }
        }
    }

    private suspend fun handleLiveMeasurement(payload: ByteArray) {
        val live = RenphoTapeCodecs.decodeLiveMeasurement(payload) ?: return
        if (live.isSleeping) {
            _connectionState.value = TapeConnectionState.Sleeping
        }
        _events.emit(
            TapeBleEvent.LiveReading(
                valueCm = live.valueCm,
                part = live.part,
                isSleeping = live.isSleeping
            )
        )
        when (val trigger = debouncer.onLiveFrame(live)) {
            is TapeLiveDebouncer.ActionTrigger.SavePart ->
                _events.emit(TapeBleEvent.SavePart(trigger.part, trigger.valueCm))
            TapeLiveDebouncer.ActionTrigger.SaveAllSession ->
                _events.emit(TapeBleEvent.SaveAll)
            null -> Unit
        }
    }

    private suspend fun writeBytes(bytes: ByteArray) {
        writeMutex.withLock {
            val g = gatt ?: return
            val chr = writeChar ?: return
            g.writeCharacteristic(chr, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        }
    }

    companion object {
        private const val TAG = "RenphoTapeBle"
        private const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"
    }
}
