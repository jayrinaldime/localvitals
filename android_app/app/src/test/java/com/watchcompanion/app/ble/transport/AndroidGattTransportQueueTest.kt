package com.watchcompanion.app.ble.transport

import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.Packet16
import com.watchcompanion.app.ble.protocol.toHexString
import com.watchcompanion.app.testutil.FakeGattTransport
import com.watchcompanion.app.testutil.FakeWatchSimulator
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidGattTransportQueueTest {
    private class ScriptedSession(
        private val callbacks: GattSessionCallbacks,
        private val onConnectAttempt: (Int, ScriptedSession) -> Unit,
        private val onReadOp: (UUID, ScriptedSession) -> Unit = { uuid, sess ->
            sess.callbacks.onCharacteristicRead(uuid, "OK".toByteArray(), 0)
        },
        private val onWriteOp: (UUID, ByteArray, ScriptedSession) -> Unit = { uuid, _, sess ->
            sess.callbacks.onCharacteristicWrite(uuid, 0)
        }
    ) : GattClientSession {
        var connectAttemptCount = 0
        var closeCalls = 0
        var disconnectCalls = 0
        val opLog = mutableListOf<String>()

        override fun requestConnect() {
            connectAttemptCount++
            onConnectAttempt(connectAttemptCount, this)
        }

        override fun discoverServices(): Boolean {
            callbacks.onServicesDiscovered(0)
            return true
        }

        override fun requestMtu(mtu: Int): Boolean {
            callbacks.onMtuChanged(mtu, 0)
            return true
        }

        override fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): Boolean {
            opLog += "read:$characteristicUuid"
            onReadOp(characteristicUuid, this)
            return true
        }

        override fun writeCharacteristic(
            serviceUuid: UUID,
            characteristicUuid: UUID,
            value: ByteArray,
            writeType: GattWriteType
        ): Boolean {
            opLog += "write:${value.toHexString()}"
            onWriteOp(characteristicUuid, value, this)
            return true
        }

        override fun setCharacteristicNotification(
            serviceUuid: UUID,
            characteristicUuid: UUID,
            enable: Boolean
        ): Boolean = true

        override fun writeCccdDescriptor(serviceUuid: UUID, characteristicUuid: UUID, value: ByteArray): Boolean {
            callbacks.onDescriptorWrite(BleConstants.CCCD_UUID, 0)
            return true
        }

        override fun hasService(serviceUuid: UUID): Boolean = true

        override fun disconnect() {
            disconnectCalls++
            callbacks.onConnectionStateChanged(status = 0, isConnected = false)
        }

        override fun close() {
            closeCalls++
        }

        fun emitConnected() {
            callbacks.onConnectionStateChanged(status = 0, isConnected = true)
        }

        fun emitDisconnected(status: Int = 0) {
            callbacks.onConnectionStateChanged(status = status, isConnected = false)
        }

        fun completeRead(uuid: UUID, bytes: ByteArray) {
            callbacks.onCharacteristicRead(uuid, bytes, 0)
        }

        fun completeWrite(uuid: UUID) {
            callbacks.onCharacteristicWrite(uuid, 0)
        }
    }

    @Test
    fun `concurrent GATT callers execute strictly sequentially without overlap`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val inFlight = AtomicInteger(0)
        var maxObservedInFlight = 0
        val pendingCompleters = mutableListOf<() -> Unit>()
        lateinit var activeSession: ScriptedSession

        val transport = AndroidGattTransport(
            sessionFactory = { _, callbacks ->
                ScriptedSession(
                    callbacks = callbacks,
                    onConnectAttempt = { _, s ->
                        activeSession = s
                        s.emitConnected()
                    },
                    onReadOp = { uuid, s ->
                        val cur = inFlight.incrementAndGet()
                        maxObservedInFlight = maxOf(maxObservedInFlight, cur)
                        pendingCompleters += {
                            inFlight.decrementAndGet()
                            s.completeRead(uuid, "FW1".toByteArray())
                        }
                    },
                    onWriteOp = { uuid, _, s ->
                        val cur = inFlight.incrementAndGet()
                        maxObservedInFlight = maxOf(maxObservedInFlight, cur)
                        pendingCompleters += {
                            inFlight.decrementAndGet()
                            s.completeWrite(uuid)
                        }
                    }
                )
            },
            postConnectDelayMs = 10L
        )

        val connectJob = async(dispatcher) { transport.connect("aa:bb:cc:dd:ee:ff", "HK13_XXXX") }
        advanceUntilIdle()
        connectJob.await()
        assertEquals(GattConnectionState.CONNECTED, transport.connectionState.value)

        val job1 = async(dispatcher) {
            transport.readCharacteristic(BleConstants.DIS_SERVICE_UUID, BleConstants.DIS_FW_REV_UUID)
        }
        val job2 = async(dispatcher) {
            transport.writeCharacteristic(
                BleConstants.UART_SERVICE_UUID,
                BleConstants.UART_WRITE_UUID,
                Packet16.buildFrame(BleConstants.CMD_BATTERY)
            )
        }
        val job3 = async(dispatcher) {
            transport.readCharacteristic(BleConstants.DIS_SERVICE_UUID, BleConstants.DIS_HW_REV_UUID)
        }

        runCurrent()
        assertEquals(1, pendingCompleters.size, "Only one GATT op may be in flight at a time")
        pendingCompleters.removeAt(0).invoke()
        runCurrent()

        assertEquals(1, pendingCompleters.size)
        pendingCompleters.removeAt(0).invoke()
        runCurrent()

        assertEquals(1, pendingCompleters.size)
        pendingCompleters.removeAt(0).invoke()
        runCurrent()

        awaitAll(job1, job2, job3)
        assertEquals(1, maxObservedInFlight)
        assertEquals(3, activeSession.opLog.size)
    }

    @Test
    fun `connect timeout 20s triggers 1 automatic retry and succeeds on second attempt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sessions = mutableListOf<ScriptedSession>()

        val transport = AndroidGattTransport(
            sessionFactory = { _, callbacks ->
                ScriptedSession(
                    callbacks = callbacks,
                    onConnectAttempt = { _, s ->
                        sessions += s
                        if (sessions.size == 2) {
                            s.emitConnected()
                        }
                    }
                )
            },
            connectTimeoutMs = 20_000L,
            postConnectDelayMs = 500L,
            retryDelayMs = 1_000L
        )

        val connectJob = async(dispatcher) { transport.connect("AA:BB:CC:DD:EE:FF") }
        runCurrent()
        assertEquals(1, sessions.size)

        // Advance past 20s connect timeout + 1s retry backoff
        advanceTimeBy(21_001L)
        runCurrent()
        advanceTimeBy(600L)
        runCurrent()

        connectJob.await()
        assertEquals(2, sessions.size)
        assertEquals(1, sessions[0].closeCalls)
        assertEquals(GattConnectionState.CONNECTED, transport.connectionState.value)
        assertEquals(247, transport.negotiatedMtu)
    }

    @Test
    fun `operation timeout fails pending deferred cleanly and disconnect cancels in-flight op`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        lateinit var session: ScriptedSession

        val transport = AndroidGattTransport(
            sessionFactory = { _, callbacks ->
                ScriptedSession(
                    callbacks = callbacks,
                    onConnectAttempt = { _, s ->
                        session = s
                        s.emitConnected()
                    },
                    onReadOp = { _, _ -> }
                )
            },
            operationTimeoutMs = 2_000L,
            postConnectDelayMs = 10L
        )

        val connectJob = async(dispatcher) { transport.connect("AA:BB:CC:DD:EE:FF") }
        advanceUntilIdle()
        connectJob.await()

        // 1. Timeout test
        val timedOutRead = async(dispatcher) {
            runCatching {
                transport.readCharacteristic(BleConstants.DIS_SERVICE_UUID, BleConstants.DIS_FW_REV_UUID)
            }
        }
        advanceTimeBy(2_001L)
        runCurrent()
        assertTrue(timedOutRead.await().isFailure)

        // 2. Unexpected disconnect cancels in-flight deferred immediately without hanging
        val midOpRead = async(dispatcher) {
            runCatching {
                transport.readCharacteristic(BleConstants.DIS_SERVICE_UUID, BleConstants.DIS_FW_REV_UUID)
            }
        }
        runCurrent()
        session.emitDisconnected(status = 8)
        runCurrent()
        val result = midOpRead.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GattConnectionException)
        assertEquals(GattConnectionState.DISCONNECTED, transport.connectionState.value)

        // Explicit disconnect ensures clean close even if already disconnected
        transport.disconnect()
        assertEquals(1, session.closeCalls)

        // WatchProtocolClient smoke test over FakeGattTransport
        val fakeTransport = FakeGattTransport()
        fakeTransport.connect("AA:BB:CC:DD:EE:FF")
        val client = WatchProtocolClient(fakeTransport)
        val info = client.readDeviceInfo()
        assertEquals("HK13_1.00.10_260902", info.firmwareRev)
        assertEquals("HK13_V1.0", info.hardwareRev)
        val bat = client.send16bSingle(BleConstants.CMD_BATTERY)
        assertEquals(84, bat.payload14[0].toInt() and 0xFF)
    }

    @Test
    fun `watch protocol client surfaces WatchCommandException on 0x80 error frame`() = runTest {
        val sim = FakeWatchSimulator().apply { errorResponseCmds += BleConstants.CMD_BATTERY }
        val transport = FakeGattTransport(sim)
        transport.connect("AA:BB:CC:DD:EE:FF")
        val client = WatchProtocolClient(transport)

        var thrown = false
        try {
            client.send16bSingle(BleConstants.CMD_BATTERY)
        } catch (_: Exception) {
            thrown = true
        }
        assertTrue(thrown)
        assertArrayEquals(intArrayOf(BleConstants.CMD_BATTERY), sim.sentRawCommands.toIntArray())

        // Also test BigData CRC retry recovery
        sim.errorResponseCmds.clear()
        sim.corruptBigDataCrcRemaining = 1
        val bd = client.sendBigData(BleConstants.BD_HOURLY_SPO2, byteArrayOf(0xFF.toByte()))
        assertEquals(BleConstants.BD_HOURLY_SPO2, bd.cmdId)
        assertEquals(0, sim.corruptBigDataCrcRemaining)
        transport.disconnect()

        assertThrows(IllegalArgumentException::class.java) {
            Packet16.buildFrame(BleConstants.CMD_BATTERY, ByteArray(15))
        }
    }
}
