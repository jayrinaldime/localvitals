package com.watchcompanion.app.ble.transport

import java.util.UUID
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class GattConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING
}

enum class GattWriteType {
    WITH_RESPONSE,
    WITHOUT_RESPONSE
}

data class GattNotification(val characteristicUuid: UUID, val payload: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GattNotification) return false
        return characteristicUuid == other.characteristicUuid && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = characteristicUuid.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

sealed class BleTransportException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class BlePermissionException(message: String, cause: Throwable? = null) : SecurityException(message, cause)

class GattConnectionException(message: String, cause: Throwable? = null) : BleTransportException(message, cause)

class GattOperationException(message: String, cause: Throwable? = null) : BleTransportException(message, cause)

class GattDisconnectedException(message: String = "GATT connection closed") : BleTransportException(message)

/**
 * Coroutine-friendly BLE GATT transport abstraction so higher-level watch sync and
 * protocol tests run deterministically on the JVM via [FakeGattTransport].
 */
interface GattTransport {
    val connectionState: StateFlow<GattConnectionState>
    val notifications: SharedFlow<GattNotification>
    val negotiatedMtu: Int
    val connectedAddress: String?
    val connectedName: String?

    suspend fun connect(address: String, deviceName: String? = null)

    suspend fun disconnect()

    suspend fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): ByteArray

    suspend fun writeCharacteristic(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        value: ByteArray,
        writeType: GattWriteType = GattWriteType.WITH_RESPONSE
    )

    suspend fun enableNotifications(serviceUuid: UUID, characteristicUuid: UUID, enable: Boolean = true)
}

fun interface GattTransportFactory {
    fun create(): GattTransport
}
