package com.watchcompanion.app.ble.transport

import com.watchcompanion.app.ble.protocol.BigDataCodec
import com.watchcompanion.app.ble.protocol.BigDataPacket
import com.watchcompanion.app.ble.protocol.BigDataReassembler
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.Packet16
import com.watchcompanion.app.ble.protocol.ParsedFrame16
import com.watchcompanion.app.ble.protocol.ProtocolFrameException
import com.watchcompanion.app.ble.protocol.PushEvent
import com.watchcompanion.app.ble.protocol.PushPacketCodec
import com.watchcompanion.app.ble.protocol.WatchCommandException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

data class DeviceHardwareInfo(val firmwareRev: String?, val hardwareRev: String?, val softwareRev: String?)

/**
 * Protocol command runner over [GattTransport] handling 16-byte checksum framing,
 * multi-packet collectors, `0xBC` BigData chunking/reassembly, and retries.
 *
 * All notification listeners subscribe via [CoroutineStart.UNDISPATCHED] *before* writing
 * to the GATT characteristic so fast/synchronous watch replies are never dropped.
 */
class WatchProtocolClient(private val transport: GattTransport, private val onPush: ((PushEvent) -> Unit)? = null) {
    private val cmdMutex = Mutex()

    suspend fun readDeviceInfo(): DeviceHardwareInfo {
        val fw = readDisText(BleConstants.DIS_FW_REV_UUID)
        val hw = readDisText(BleConstants.DIS_HW_REV_UUID)
        val sw = readDisText(BleConstants.DIS_SW_REV_UUID)
        return DeviceHardwareInfo(firmwareRev = fw, hardwareRev = hw, softwareRev = sw)
    }

    private suspend fun readDisText(charUuid: UUID): String? = runCatching {
        val bytes = transport.readCharacteristic(BleConstants.DIS_SERVICE_UUID, charUuid)
        bytes.toString(Charsets.UTF_8).trim('\u0000', ' ', '\r', '\n').ifEmpty { null }
    }.getOrElse { err ->
        if (err is CancellationException) throw err
        null
    }

    suspend fun send16bFireAndForget(cmdId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val pkt = Packet16.buildFrame(cmdId, payload)
        cmdMutex.withLock {
            transport.writeCharacteristic(
                serviceUuid = BleConstants.UART_SERVICE_UUID,
                characteristicUuid = BleConstants.UART_WRITE_UUID,
                value = pkt,
                writeType = GattWriteType.WITH_RESPONSE
            )
            delay(FIRE_AND_FORGET_SETTLE_MS)
        }
        return pkt
    }

    suspend fun send16bSingle(
        cmdId: Int,
        payload: ByteArray = ByteArray(0),
        timeoutMs: Long = DEFAULT_RESPONSE_TIMEOUT_MS,
        maxRetries: Int = DEFAULT_MAX_RETRIES
    ): ParsedFrame16 {
        val pkt = Packet16.buildFrame(cmdId, payload)
        val expectedCmd = cmdId and 0x7F
        var lastError: Throwable? = null

        for (attempt in 1..maxRetries) {
            try {
                return cmdMutex.withLock {
                    withTimeout(timeoutMs) {
                        coroutineScope {
                            val replyDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                                awaitSingle16bReply(expectedCmd)
                            }
                            transport.writeCharacteristic(
                                serviceUuid = BleConstants.UART_SERVICE_UUID,
                                characteristicUuid = BleConstants.UART_WRITE_UUID,
                                value = pkt,
                                writeType = GattWriteType.WITH_RESPONSE
                            )
                            replyDeferred.await()
                        }
                    }
                }
            } catch (tce: TimeoutCancellationException) {
                lastError = tce
            } catch (exc: BleTransportException) {
                lastError = exc
            } catch (exc: IllegalStateException) {
                lastError = exc
            }
            if (attempt < maxRetries) {
                delay(RETRY_STEP_MS * attempt)
            }
        }
        throw GattOperationException(
            "Command 0x%02X failed after $maxRetries attempts".format(cmdId and 0xFF),
            lastError
        )
    }

    private suspend fun awaitSingle16bReply(expectedCmd: Int): ParsedFrame16 = transport.notifications
        .filter { it.characteristicUuid == BleConstants.UART_NOTIFY_UUID }
        .mapNotNull { note ->
            val frame = parseValid16bOrNull(note.payload) ?: return@mapNotNull null
            if (frame.cmdId == BleConstants.CMD_PUSH_73 || frame.cmdId == BleConstants.CMD_PUSH_78) {
                onPush?.invoke(PushPacketCodec.parsePushPacket(frame.rawBytes))
                return@mapNotNull null
            }
            if (frame.cmdId != expectedCmd) return@mapNotNull null
            if (frame.isError) {
                throw WatchCommandException(
                    cmdId = expectedCmd,
                    rawFrame = frame.rawBytes,
                    message = "Watch returned error bit for 0x%02X".format(expectedCmd)
                )
            }
            frame
        }
        .first()

    suspend fun send16bMulti(
        cmdId: Int,
        payload: ByteArray,
        timeoutMs: Long = DEFAULT_RESPONSE_TIMEOUT_MS,
        onPayload: (ByteArray) -> Boolean
    ): List<ParsedFrame16> {
        val pkt = Packet16.buildFrame(cmdId, payload)
        val expectedCmd = cmdId and 0x7F
        val collected = ArrayList<ParsedFrame16>()

        cmdMutex.withLock {
            withTimeout(timeoutMs) {
                coroutineScope {
                    val doneDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                        transport.notifications
                            .filter { it.characteristicUuid == BleConstants.UART_NOTIFY_UUID }
                            .mapNotNull { note -> parseValid16bOrNull(note.payload) }
                            .first { frame ->
                                handleMultiFrame(frame, expectedCmd, collected, onPayload)
                            }
                    }
                    transport.writeCharacteristic(
                        serviceUuid = BleConstants.UART_SERVICE_UUID,
                        characteristicUuid = BleConstants.UART_WRITE_UUID,
                        value = pkt,
                        writeType = GattWriteType.WITH_RESPONSE
                    )
                    doneDeferred.await()
                }
            }
        }
        return collected
    }

    private fun handleMultiFrame(
        frame: ParsedFrame16,
        expectedCmd: Int,
        collected: MutableList<ParsedFrame16>,
        onPayload: (ByteArray) -> Boolean
    ): Boolean {
        if (frame.cmdId == BleConstants.CMD_PUSH_73 || frame.cmdId == BleConstants.CMD_PUSH_78) {
            onPush?.invoke(PushPacketCodec.parsePushPacket(frame.rawBytes))
            return false
        }
        if (frame.cmdId != expectedCmd) return false
        if (frame.isError) {
            throw WatchCommandException(
                cmdId = expectedCmd,
                rawFrame = frame.rawBytes,
                message = "Watch returned error bit for multi-cmd 0x%02X".format(expectedCmd)
            )
        }
        collected += frame
        return !onPayload(frame.payload14)
    }

    suspend fun sendBigData(
        cmdId: Int,
        payload: ByteArray = ByteArray(0),
        timeoutMs: Long = DEFAULT_BIGDATA_TIMEOUT_MS,
        maxRetries: Int = DEFAULT_MAX_RETRIES
    ): BigDataPacket {
        val frameBytes = BigDataCodec.buildFrame(cmdId, payload)
        var lastError: Throwable? = null

        for (attempt in 1..maxRetries) {
            try {
                return cmdMutex.withLock {
                    withTimeout(timeoutMs) {
                        coroutineScope {
                            val reassembler = BigDataReassembler(expectedCmd = cmdId)
                            val replyDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                                transport.notifications
                                    .filter { it.characteristicUuid == BleConstants.BIGDATA_NOTIFY_UUID }
                                    .mapNotNull { note -> reassembler.feed(note.payload) }
                                    .first()
                            }
                            val chunks = BigDataCodec.chunkBytes(frameBytes, transport.negotiatedMtu)
                            for (chunk in chunks) {
                                transport.writeCharacteristic(
                                    serviceUuid = BleConstants.BIGDATA_SERVICE_UUID,
                                    characteristicUuid = BleConstants.BIGDATA_WRITE_UUID,
                                    value = chunk,
                                    writeType = GattWriteType.WITH_RESPONSE
                                )
                            }
                            replyDeferred.await()
                        }
                    }
                }
            } catch (tce: TimeoutCancellationException) {
                lastError = tce
            } catch (exc: ProtocolFrameException) {
                lastError = exc
            } catch (exc: BleTransportException) {
                lastError = exc
            } catch (exc: IllegalStateException) {
                lastError = exc
            }
            if (attempt < maxRetries) {
                delay(BIGDATA_RETRY_STEP_MS * attempt)
            }
        }
        throw GattOperationException(
            "BigData 0x%02X failed after $maxRetries attempts".format(cmdId and 0xFF),
            lastError
        )
    }

    private fun parseValid16bOrNull(raw: ByteArray): ParsedFrame16? = runCatching {
        Packet16.parseFrame(raw)
    }.getOrNull()

    companion object {
        const val DEFAULT_RESPONSE_TIMEOUT_MS: Long = 10_000L
        const val DEFAULT_BIGDATA_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_MAX_RETRIES: Int = 3
        private const val FIRE_AND_FORGET_SETTLE_MS: Long = 300L
        private const val RETRY_STEP_MS: Long = 400L
        private const val BIGDATA_RETRY_STEP_MS: Long = 500L
    }
}
