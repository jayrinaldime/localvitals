package com.watchcompanion.app.ble.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.watchcompanion.app.ble.protocol.BleConstants
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Thin platform abstraction over Android `BluetoothGatt` so [AndroidGattTransport]'s
 * serialized queue, retry policy, and disconnect cleanup can be tested on the JVM.
 */
interface GattClientSession {
    fun requestConnect()
    fun discoverServices(): Boolean
    fun requestMtu(mtu: Int): Boolean
    fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): Boolean
    fun writeCharacteristic(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        value: ByteArray,
        writeType: GattWriteType
    ): Boolean

    fun setCharacteristicNotification(serviceUuid: UUID, characteristicUuid: UUID, enable: Boolean): Boolean
    fun writeCccdDescriptor(serviceUuid: UUID, characteristicUuid: UUID, value: ByteArray): Boolean
    fun hasService(serviceUuid: UUID): Boolean
    fun disconnect()
    fun close()
}

interface GattSessionCallbacks {
    fun onConnectionStateChanged(status: Int, isConnected: Boolean)
    fun onServicesDiscovered(status: Int)
    fun onMtuChanged(mtu: Int, status: Int)
    fun onCharacteristicRead(characteristicUuid: UUID, value: ByteArray, status: Int)
    fun onCharacteristicWrite(characteristicUuid: UUID, status: Int)
    fun onDescriptorWrite(descriptorUuid: UUID, status: Int)
    fun onCharacteristicChanged(characteristicUuid: UUID, value: ByteArray)
}

fun interface GattClientSessionFactory {
    fun openSession(address: String, callbacks: GattSessionCallbacks): GattClientSession
}

/**
 * Serialized native `BluetoothGatt` coroutine transport (`Mutex` + `CompletableDeferred` queue).
 * Enforces `20s` connect timeout + 1 retry (`D-012`), `500ms` post-connect delay, `TRANSPORT_LE`,
 * MTU negotiation, CCCD enablement (`6e400003` & `de5bf729`), and clean disconnect -> close.
 */
class AndroidGattTransport(
    private val sessionFactory: GattClientSessionFactory,
    private val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    private val operationTimeoutMs: Long = DEFAULT_OPERATION_TIMEOUT_MS,
    private val postConnectDelayMs: Long = DEFAULT_POST_CONNECT_DELAY_MS,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val disconnectTimeoutMs: Long = DEFAULT_DISCONNECT_TIMEOUT_MS
) : GattTransport {
    constructor(context: Context) : this(
        sessionFactory = AndroidGattClientSessionFactory(context.applicationContext)
    )

    private val opMutex = Mutex()
    private val _connectionState = MutableStateFlow(GattConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<GattConnectionState> = _connectionState.asStateFlow()

    private val _notifications = MutableSharedFlow<GattNotification>(extraBufferCapacity = 128)
    override val notifications: SharedFlow<GattNotification> = _notifications.asSharedFlow()

    @Volatile
    override var negotiatedMtu: Int = DEFAULT_MTU
        private set

    @Volatile
    override var connectedAddress: String? = null
        private set

    @Volatile
    override var connectedName: String? = null
        private set

    @Volatile
    private var activeSession: GattClientSession? = null

    private val waiterLock = Any()
    private var pendingConnect: CompletableDeferred<Unit>? = null
    private var pendingDisconnect: CompletableDeferred<Unit>? = null
    private var pendingDiscover: CompletableDeferred<Unit>? = null
    private var pendingMtu: CompletableDeferred<Int>? = null
    private var pendingRead: CompletableDeferred<ByteArray>? = null
    private var pendingWrite: CompletableDeferred<Unit>? = null
    private var pendingDescriptorWrite: CompletableDeferred<Unit>? = null

    private val callbacks = object : GattSessionCallbacks {
        override fun onConnectionStateChanged(status: Int, isConnected: Boolean) {
            if (isConnected && status == BluetoothGatt.GATT_SUCCESS) {
                _connectionState.value = GattConnectionState.CONNECTED
                synchronized(waiterLock) { pendingConnect }?.complete(Unit)
            } else {
                _connectionState.value = GattConnectionState.DISCONNECTED
                val disconnectWaiter = synchronized(waiterLock) { pendingDisconnect }
                if (disconnectWaiter != null) {
                    disconnectWaiter.complete(Unit)
                }
                failAllActiveOperations(
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        GattConnectionException("GATT connection error status=$status")
                    } else {
                        GattDisconnectedException()
                    }
                )
            }
        }

        override fun onServicesDiscovered(status: Int) {
            val waiter = synchronized(waiterLock) { pendingDiscover }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                waiter?.complete(Unit)
            } else {
                waiter?.completeExceptionally(GattOperationException("discoverServices failed status=$status"))
            }
        }

        override fun onMtuChanged(mtu: Int, status: Int) {
            val resolvedMtu = if (status == BluetoothGatt.GATT_SUCCESS && mtu >= DEFAULT_MTU) mtu else DEFAULT_MTU
            negotiatedMtu = resolvedMtu
            synchronized(waiterLock) { pendingMtu }?.complete(resolvedMtu)
        }

        override fun onCharacteristicRead(characteristicUuid: UUID, value: ByteArray, status: Int) {
            val waiter = synchronized(waiterLock) { pendingRead }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                waiter?.complete(value)
            } else {
                waiter?.completeExceptionally(
                    GattOperationException("readCharacteristic $characteristicUuid failed status=$status")
                )
            }
        }

        override fun onCharacteristicWrite(characteristicUuid: UUID, status: Int) {
            val waiter = synchronized(waiterLock) { pendingWrite }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                waiter?.complete(Unit)
            } else {
                waiter?.completeExceptionally(
                    GattOperationException("writeCharacteristic $characteristicUuid failed status=$status")
                )
            }
        }

        override fun onDescriptorWrite(descriptorUuid: UUID, status: Int) {
            val waiter = synchronized(waiterLock) { pendingDescriptorWrite }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                waiter?.complete(Unit)
            } else {
                waiter?.completeExceptionally(
                    GattOperationException("writeDescriptor $descriptorUuid failed status=$status")
                )
            }
        }

        override fun onCharacteristicChanged(characteristicUuid: UUID, value: ByteArray) {
            _notifications.tryEmit(GattNotification(characteristicUuid = characteristicUuid, payload = value))
        }
    }

    override suspend fun connect(address: String, deviceName: String?) {
        opMutex.withLock {
            disconnectLocked()
            val normalized = BleConstants.normalizeMac(address)
            connectedAddress = normalized
            connectedName = deviceName
            negotiatedMtu = DEFAULT_MTU

            var lastError: Throwable? = null
            for (attempt in 0..MAX_CONNECT_RETRIES) {
                try {
                    connectOnceLocked(normalized)
                    return
                } catch (tce: TimeoutCancellationException) {
                    lastError = tce
                } catch (ce: CancellationException) {
                    disconnectLocked()
                    throw ce
                } catch (perm: BlePermissionException) {
                    disconnectLocked()
                    throw perm
                } catch (sec: SecurityException) {
                    disconnectLocked()
                    throw BlePermissionException(sec.message ?: "Bluetooth permission denied.", sec)
                } catch (exc: BleTransportException) {
                    lastError = exc
                } catch (exc: IllegalStateException) {
                    lastError = exc
                }
                disconnectLocked()
                if (attempt < MAX_CONNECT_RETRIES) {
                    delay(retryDelayMs)
                }
            }
            throw GattConnectionException(
                "Failed to connect to $normalized after ${MAX_CONNECT_RETRIES + 1} attempts",
                lastError
            )
        }
    }

    private suspend fun connectOnceLocked(address: String) {
        _connectionState.value = GattConnectionState.CONNECTING
        val session = sessionFactory.openSession(address, callbacks)
        activeSession = session
        val deferred = CompletableDeferred<Unit>()
        synchronized(waiterLock) { pendingConnect = deferred }
        try {
            session.requestConnect()
            withTimeout(connectTimeoutMs) {
                deferred.await()
            }
        } finally {
            synchronized(waiterLock) {
                if (pendingConnect === deferred) pendingConnect = null
            }
        }

        delay(postConnectDelayMs)
        discoverServicesLocked(session)
        negotiateMtuLocked(session)
        if (session.hasService(BleConstants.UART_SERVICE_UUID)) {
            enableNotificationsLocked(session, BleConstants.UART_SERVICE_UUID, BleConstants.UART_NOTIFY_UUID, true)
        }
        if (session.hasService(BleConstants.BIGDATA_SERVICE_UUID)) {
            runCatching {
                enableNotificationsLocked(
                    session,
                    BleConstants.BIGDATA_SERVICE_UUID,
                    BleConstants.BIGDATA_NOTIFY_UUID,
                    true
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
            }
        }
    }

    private suspend fun discoverServicesLocked(session: GattClientSession) {
        val deferred = CompletableDeferred<Unit>()
        synchronized(waiterLock) { pendingDiscover = deferred }
        try {
            if (!session.discoverServices()) {
                throw GattOperationException("BluetoothGatt.discoverServices() returned false")
            }
            withTimeout(operationTimeoutMs) { deferred.await() }
        } finally {
            synchronized(waiterLock) {
                if (pendingDiscover === deferred) pendingDiscover = null
            }
        }
    }

    private suspend fun negotiateMtuLocked(session: GattClientSession) {
        val deferred = CompletableDeferred<Int>()
        synchronized(waiterLock) { pendingMtu = deferred }
        try {
            if (!session.requestMtu(TARGET_MTU)) {
                negotiatedMtu = DEFAULT_MTU
                return
            }
            val mtu = withTimeoutOrNull(MTU_TIMEOUT_MS) { deferred.await() }
            if (mtu != null) {
                negotiatedMtu = mtu
            }
        } finally {
            synchronized(waiterLock) {
                if (pendingMtu === deferred) pendingMtu = null
            }
        }
    }

    override suspend fun disconnect() {
        opMutex.withLock {
            disconnectLocked()
        }
    }

    private suspend fun disconnectLocked() {
        val session = activeSession ?: run {
            _connectionState.value = GattConnectionState.DISCONNECTED
            return
        }
        if (_connectionState.value == GattConnectionState.DISCONNECTED) {
            runCatching { session.close() }
            activeSession = null
            return
        }
        _connectionState.value = GattConnectionState.DISCONNECTING
        val disconnectDeferred = CompletableDeferred<Unit>()
        synchronized(waiterLock) { pendingDisconnect = disconnectDeferred }
        try {
            runCatching { session.disconnect() }
            withTimeoutOrNull(disconnectTimeoutMs) {
                disconnectDeferred.await()
            }
        } finally {
            synchronized(waiterLock) {
                if (pendingDisconnect === disconnectDeferred) pendingDisconnect = null
            }
            failAllActiveOperations(GattDisconnectedException())
            runCatching { session.close() }
            activeSession = null
            _connectionState.value = GattConnectionState.DISCONNECTED
        }
    }

    override suspend fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): ByteArray = opMutex.withLock {
        val session = requireConnectedSession()
        val deferred = CompletableDeferred<ByteArray>()
        synchronized(waiterLock) { pendingRead = deferred }
        try {
            if (!session.readCharacteristic(serviceUuid, characteristicUuid)) {
                throw GattOperationException("readCharacteristic($characteristicUuid) rejected by stack")
            }
            withTimeout(operationTimeoutMs) { deferred.await() }
        } finally {
            synchronized(waiterLock) {
                if (pendingRead === deferred) pendingRead = null
            }
        }
    }

    override suspend fun writeCharacteristic(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        value: ByteArray,
        writeType: GattWriteType
    ) = opMutex.withLock {
        val session = requireConnectedSession()
        val deferred = CompletableDeferred<Unit>()
        synchronized(waiterLock) { pendingWrite = deferred }
        try {
            if (!session.writeCharacteristic(serviceUuid, characteristicUuid, value, writeType)) {
                throw GattOperationException("writeCharacteristic($characteristicUuid) rejected by stack")
            }
            withTimeout(operationTimeoutMs) { deferred.await() }
        } finally {
            synchronized(waiterLock) {
                if (pendingWrite === deferred) pendingWrite = null
            }
        }
    }

    override suspend fun enableNotifications(serviceUuid: UUID, characteristicUuid: UUID, enable: Boolean) {
        opMutex.withLock {
            val session = requireConnectedSession()
            enableNotificationsLocked(session, serviceUuid, characteristicUuid, enable)
        }
    }

    private suspend fun enableNotificationsLocked(
        session: GattClientSession,
        serviceUuid: UUID,
        characteristicUuid: UUID,
        enable: Boolean
    ) {
        if (!session.setCharacteristicNotification(serviceUuid, characteristicUuid, enable)) {
            throw GattOperationException("setCharacteristicNotification($characteristicUuid) returned false")
        }
        val value = if (enable) BleConstants.ENABLE_NOTIFICATION_VALUE else BleConstants.DISABLE_NOTIFICATION_VALUE
        val deferred = CompletableDeferred<Unit>()
        synchronized(waiterLock) { pendingDescriptorWrite = deferred }
        try {
            if (!session.writeCccdDescriptor(serviceUuid, characteristicUuid, value)) {
                throw GattOperationException("writeCccdDescriptor($characteristicUuid) returned false")
            }
            withTimeout(operationTimeoutMs) { deferred.await() }
        } finally {
            synchronized(waiterLock) {
                if (pendingDescriptorWrite === deferred) pendingDescriptorWrite = null
            }
        }
    }

    private fun requireConnectedSession(): GattClientSession {
        val session = activeSession
        if (session == null || _connectionState.value != GattConnectionState.CONNECTED) {
            throw GattDisconnectedException("Not connected to a watch")
        }
        return session
    }

    private fun failAllActiveOperations(cause: Throwable) {
        synchronized(waiterLock) {
            pendingConnect?.takeIf { !it.isCompleted }?.completeExceptionally(cause)
            pendingDiscover?.takeIf { !it.isCompleted }?.completeExceptionally(cause)
            pendingMtu?.takeIf { !it.isCompleted }?.completeExceptionally(cause)
            pendingRead?.takeIf { !it.isCompleted }?.completeExceptionally(cause)
            pendingWrite?.takeIf { !it.isCompleted }?.completeExceptionally(cause)
            pendingDescriptorWrite?.takeIf { !it.isCompleted }?.completeExceptionally(cause)
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 20_000L
        const val MAX_CONNECT_RETRIES: Int = 1
        const val DEFAULT_POST_CONNECT_DELAY_MS: Long = 500L
        const val DEFAULT_RETRY_DELAY_MS: Long = 1_000L
        const val DEFAULT_OPERATION_TIMEOUT_MS: Long = 10_000L
        const val DEFAULT_DISCONNECT_TIMEOUT_MS: Long = 2_000L
        const val MTU_TIMEOUT_MS: Long = 3_000L
        const val DEFAULT_MTU: Int = 23
        const val TARGET_MTU: Int = 247
    }
}

private class AndroidGattClientSessionFactory(private val context: Context) : GattClientSessionFactory {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    override fun openSession(address: String, callbacks: GattSessionCallbacks): GattClientSession {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            throw BlePermissionException("BLUETOOTH_CONNECT permission is required")
        }
        val adapter = bluetoothManager?.adapter
            ?: throw GattConnectionException("Bluetooth adapter is unavailable")
        val device = runCatching { adapter.getRemoteDevice(address) }
            .getOrElse { exc -> throw GattConnectionException("Invalid BLE address $address", exc) }
        return AndroidGattClientSession(context, device, callbacks)
    }
}

@SuppressLint("MissingPermission")
private class AndroidGattClientSession(
    private val context: Context,
    private val device: BluetoothDevice,
    private val callbacks: GattSessionCallbacks
) : GattClientSession {
    @Volatile
    private var gatt: BluetoothGatt? = null

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            callbacks.onConnectionStateChanged(
                status = status,
                isConnected = newState == BluetoothProfile.STATE_CONNECTED
            )
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            callbacks.onServicesDiscovered(status)
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            callbacks.onMtuChanged(mtu = mtu, status = status)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            callbacks.onCharacteristicRead(characteristic.uuid, value.copyOf(), status)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            callbacks.onCharacteristicWrite(characteristic.uuid, status)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            callbacks.onDescriptorWrite(descriptor.uuid, status)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            callbacks.onCharacteristicChanged(characteristic.uuid, value.copyOf())
        }
    }

    @Suppress("DEPRECATION")
    override fun requestConnect() {
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            throw GattConnectionException("connectGatt returned null")
        }
    }

    override fun discoverServices(): Boolean = gatt?.discoverServices() == true

    override fun requestMtu(mtu: Int): Boolean = gatt?.requestMtu(mtu) == true

    override fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): Boolean {
        val current = gatt ?: return false
        val ch = current.getService(serviceUuid)?.getCharacteristic(characteristicUuid) ?: return false
        return current.readCharacteristic(ch)
    }

    override fun writeCharacteristic(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        value: ByteArray,
        writeType: GattWriteType
    ): Boolean {
        val current = gatt ?: return false
        val ch = current.getService(serviceUuid)?.getCharacteristic(characteristicUuid) ?: return false
        val androidWriteType = when (writeType) {
            GattWriteType.WITH_RESPONSE -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            GattWriteType.WITHOUT_RESPONSE -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        return current.writeCharacteristic(ch, value, androidWriteType) == BluetoothStatusCodes.SUCCESS
    }

    override fun setCharacteristicNotification(serviceUuid: UUID, characteristicUuid: UUID, enable: Boolean): Boolean {
        val current = gatt ?: return false
        val ch = current.getService(serviceUuid)?.getCharacteristic(characteristicUuid) ?: return false
        return current.setCharacteristicNotification(ch, enable)
    }

    override fun writeCccdDescriptor(serviceUuid: UUID, characteristicUuid: UUID, value: ByteArray): Boolean {
        val current = gatt ?: return false
        val ch = current.getService(serviceUuid)?.getCharacteristic(characteristicUuid) ?: return false
        val cccd = ch.getDescriptor(BleConstants.CCCD_UUID) ?: return false
        return current.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
    }

    override fun hasService(serviceUuid: UUID): Boolean = gatt?.getService(serviceUuid) != null

    override fun disconnect() {
        gatt?.disconnect()
    }

    override fun close() {
        gatt?.close()
        gatt = null
    }
}
