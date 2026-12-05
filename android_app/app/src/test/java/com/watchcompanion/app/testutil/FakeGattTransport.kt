package com.watchcompanion.app.testutil

import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.transport.GattConnectionException
import com.watchcompanion.app.ble.transport.GattConnectionState
import com.watchcompanion.app.ble.transport.GattDisconnectedException
import com.watchcompanion.app.ble.transport.GattNotification
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.ble.transport.GattWriteType
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory [GattTransport] backed by [FakeWatchSimulator] for deterministic JVM testing of
 * WatchBleManager, WatchViewModel, live measurements, and fault recovery.
 */
class FakeGattTransport(val simulator: FakeWatchSimulator = FakeWatchSimulator()) : GattTransport {
    private val opMutex = Mutex()
    private val _connectionState = MutableStateFlow(GattConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<GattConnectionState> = _connectionState.asStateFlow()

    private val _notifications = MutableSharedFlow<GattNotification>(extraBufferCapacity = 256)
    override val notifications: SharedFlow<GattNotification> = _notifications.asSharedFlow()

    override val negotiatedMtu: Int
        get() = simulator.mtuSize

    override var connectedAddress: String? = null
        private set

    override var connectedName: String? = null
        private set

    var connectCalls: Int = 0
        private set

    var disconnectCalls: Int = 0
        private set

    override suspend fun connect(address: String, deviceName: String?) {
        opMutex.withLock {
            connectCalls++
            if (simulator.connectFailuresRemaining > 0) {
                simulator.connectFailuresRemaining--
                _connectionState.value = GattConnectionState.DISCONNECTED
                throw GattConnectionException("Simulated connect failure")
            }
            _connectionState.value = GattConnectionState.CONNECTED
            connectedAddress = BleConstants.normalizeMac(address)
            connectedName = deviceName ?: simulator.deviceName
        }
    }

    override suspend fun disconnect() {
        opMutex.withLock {
            disconnectCalls++
            _connectionState.value = GattConnectionState.DISCONNECTED
        }
    }

    override suspend fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): ByteArray = opMutex.withLock {
        if (_connectionState.value != GattConnectionState.CONNECTED) {
            throw GattDisconnectedException()
        }
        return when (characteristicUuid) {
            BleConstants.DIS_FW_REV_UUID -> simulator.firmwareRev.toByteArray(Charsets.UTF_8)
            BleConstants.DIS_HW_REV_UUID -> simulator.hardwareRev.toByteArray(Charsets.UTF_8)
            BleConstants.DIS_SW_REV_UUID -> simulator.softwareRev.toByteArray(Charsets.UTF_8)
            else -> ByteArray(0)
        }
    }

    override suspend fun writeCharacteristic(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        value: ByteArray,
        writeType: GattWriteType
    ) {
        val emitted = opMutex.withLock {
            if (_connectionState.value != GattConnectionState.CONNECTED) {
                throw GattDisconnectedException()
            }
            when (characteristicUuid) {
                BleConstants.UART_WRITE_UUID -> {
                    val cmdId = value[0].toInt() and 0x7F
                    if (simulator.disconnectOnCmd == cmdId) {
                        simulator.disconnectOnCmd = null
                        _connectionState.value = GattConnectionState.DISCONNECTED
                        throw GattDisconnectedException("Simulated mid-sync disconnect on 0x%02X".format(cmdId))
                    }
                    BleConstants.UART_NOTIFY_UUID to simulator.handle16bWrite(value)
                }
                BleConstants.BIGDATA_WRITE_UUID -> {
                    BleConstants.BIGDATA_NOTIFY_UUID to simulator.handleBigDataWriteChunk(value)
                }
                else -> characteristicUuid to emptyList()
            }
        }
        val (notifyUuid, packets) = emitted
        for (pkt in packets) {
            delay(1)
            _notifications.emit(GattNotification(notifyUuid, pkt))
        }
    }

    override suspend fun enableNotifications(serviceUuid: UUID, characteristicUuid: UUID, enable: Boolean) {
        if (_connectionState.value != GattConnectionState.CONNECTED) {
            throw GattDisconnectedException()
        }
    }
}
