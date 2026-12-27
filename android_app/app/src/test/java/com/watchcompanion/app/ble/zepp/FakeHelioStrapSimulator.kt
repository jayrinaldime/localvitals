package com.watchcompanion.app.ble.zepp

import com.watchcompanion.app.ble.protocol.hexToByteArray
import com.watchcompanion.app.ble.protocol.zepp.B163Ecdh
import com.watchcompanion.app.ble.protocol.zepp.ChannelV2Framer
import com.watchcompanion.app.ble.protocol.zepp.ChannelV2Reassembler
import com.watchcompanion.app.ble.protocol.zepp.O4gCipher
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.ble.protocol.zepp.ZeppSessionCrypto
import com.watchcompanion.app.ble.transport.GattConnectionState
import com.watchcompanion.app.ble.transport.GattNotification
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.ble.transport.GattWriteType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.CRC32
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reusable JVM simulator for Amazfit Helio Strap (`stuttgartw`) over [GattTransport].
 * Implements Phase 2 AuthModule2 (B-163 ECDH + AES-128-ECB), EchoModule, Settings (Mod 10),
 * Alarms (Mod 15), Vibrate (Mod 24), and non-destructive GDSP Mod 75 streaming.
 */
class FakeHelioStrapSimulator(
    val authKey: ByteArray = "00112233445566778899aabbccddeeff".hexToByteArray(),
    val strapPriv24: ByteArray = "1112131415161718191a1b1c1d1e1f202122232425262701".hexToByteArray(),
    val random16: ByteArray = "a0a1a2a3a4a5a6a7a8a9aaabacadaeaf".hexToByteArray(),
    override val negotiatedMtu: Int = 244
) : GattTransport {
    private val _connectionState = MutableStateFlow(GattConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<GattConnectionState> = _connectionState.asStateFlow()

    private val _notifications = MutableSharedFlow<GattNotification>(extraBufferCapacity = 256)
    override val notifications: SharedFlow<GattNotification> = _notifications.asSharedFlow()

    override var connectedAddress: String? = null
    override var connectedName: String? = null

    private val reassembler = ChannelV2Reassembler()
    private val strapKeyPair = B163Ecdh.generateKeypair(strapPriv24)
    private var crypto: ZeppSessionCrypto? = null
    private var txSess = 100

    var vibrateCount = 0
        private set
    var gdspCloseCount = 0
        private set
    var lastCurrentTimeWritten: ByteArray? = null
        private set
    var gdspStreams: MutableMap<Int, ByteArray> = mutableMapOf()

    override suspend fun connect(address: String, deviceName: String?) {
        connectedAddress = address
        connectedName = deviceName ?: "Amazfit Helio Strap"
        _connectionState.value = GattConnectionState.CONNECTED
    }

    override suspend fun disconnect() {
        _connectionState.value = GattConnectionState.DISCONNECTED
    }

    override suspend fun readCharacteristic(serviceUuid: UUID, characteristicUuid: UUID): ByteArray =
        when (characteristicUuid) {
            ZeppConstants.CHAR_STD_BATTERY -> byteArrayOf(87)
            ZeppConstants.CHAR_DIS_FIRMWARE -> "3.1.4.2".toByteArray(Charsets.UTF_8)
            ZeppConstants.CHAR_DIS_HARDWARE -> "stuttgartw".toByteArray(Charsets.UTF_8)
            else -> ByteArray(0)
        }

    override suspend fun enableNotifications(serviceUuid: UUID, characteristicUuid: UUID, enable: Boolean) = Unit

    override suspend fun writeCharacteristic(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        value: ByteArray,
        writeType: GattWriteType
    ) {
        if (characteristicUuid == ZeppConstants.CHAR_STD_CURRENT_TIME) {
            lastCurrentTimeWritten = value.copyOf()
            return
        }
        if (characteristicUuid != ZeppConstants.CHAR_CHV2_WRITE) return

        val res = reassembler.feed(value, crypto)
        if (res.ackToSend != null) {
            _notifications.emit(GattNotification(ZeppConstants.CHAR_CHV2_WRITE, res.ackToSend))
        }
        val msg = res.message ?: return
        handleModuleMessage(msg.moduleId, msg.payload, msg.encrypted)
    }

    private suspend fun sendResponse(moduleId: Int, payload: ByteArray, encrypted: Boolean) {
        val sessId = txSess++
        val wire = if (encrypted) {
            O4gCipher.encrypt(requireNotNull(crypto), sessId, payload)
        } else {
            payload
        }
        val pkts = ChannelV2Framer.buildPackets(
            moduleId = moduleId,
            sessId = sessId,
            wirePayload = wire,
            origLen = payload.size,
            encrypted = encrypted,
            reqAck = false,
            mtu = negotiatedMtu
        )
        for (pkt in pkts) {
            _notifications.emit(GattNotification(ZeppConstants.CHAR_CHV2_NOTIFY, pkt))
        }
    }

    private var activeGdspDtype: Int? = null

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private suspend fun handleModuleMessage(moduleId: Int, payload: ByteArray, encrypted: Boolean) {
        when (moduleId) {
            ZeppConstants.MOD_AUTH2 -> {
                when (payload.firstOrNull()?.toInt()?.and(0xFF)) {
                    0x00 -> sendResponse(moduleId, byteArrayOf(0x10, 0x00, 0x01), encrypted = false)
                    0x04 -> {
                        val clientPub48 = payload.copyOfRange(4, 52)
                        val shared = B163Ecdh.computeSharedSecret(strapKeyPair.privateKey24, clientPub48)
                        crypto = O4gCipher.deriveSessionCrypto(shared, authKey)
                        val resp = byteArrayOf(0x10, 0x04, 0x01) + random16 + strapKeyPair.publicKey48
                        sendResponse(moduleId, resp, encrypted = false)
                    }
                    0x05 -> {
                        val expected = O4gCipher.buildAuthChallengePayload(
                            authKey,
                            requireNotNull(crypto).sessionKey,
                            random16
                        )
                        val ok = payload.contentEquals(expected)
                        sendResponse(moduleId, byteArrayOf(0x10, 0x05, if (ok) 0x01 else 0x04), encrypted = false)
                    }
                }
            }
            ZeppConstants.MOD_ECHO -> {
                // Report Mod 10 & Mod 24 as encrypted
                sendResponse(moduleId, byteArrayOf(0x04, 0x01, 0x02, 0x0A, 0x00, 0x18, 0x00), encrypted = false)
            }
            ZeppConstants.MOD_MOTOR_VIBRATE -> {
                check(encrypted) { "MotorVibrateModule must be encrypted" }
                vibrateCount++
                sendResponse(moduleId, byteArrayOf(0x04, 0x01), encrypted = true)
            }
            ZeppConstants.MOD_SETTINGS -> {
                check(encrypted) { "SettingsModule must be encrypted" }
                if (payload.firstOrNull() == 0x03.toByte()) {
                    sendResponse(
                        moduleId,
                        byteArrayOf(0x04, 0x01, 0x08, 0x03, 0x00, 0x01, 0x01, 0x10, 0x01, 0x00, 0x00),
                        encrypted = true
                    )
                } else {
                    sendResponse(moduleId, byteArrayOf(0x06, 0x01), encrypted = true)
                }
            }
            ZeppConstants.MOD_ALARM -> {
                when (payload.firstOrNull()?.toInt()?.and(0xFF)) {
                    0x09 -> sendResponse(moduleId, byteArrayOf(0x0A, 0x00), encrypted = false)
                    0x03 -> sendResponse(moduleId, byteArrayOf(0x04, 0x01), encrypted = false)
                    0x05 -> sendResponse(moduleId, byteArrayOf(0x06, 0x01), encrypted = false)
                }
            }
            ZeppConstants.MOD_GDSP -> {
                when (payload.firstOrNull()?.toInt()?.and(0xFF)) {
                    ZeppConstants.GDSP_CMD_VERSION -> {
                        sendResponse(moduleId, byteArrayOf(0x10, 0x00, 0x01, 0x01, 0x00, 0x01, 0x00, 0x01, 0x01), false)
                    }
                    ZeppConstants.GDSP_CMD_HEADER -> {
                        val dtype = payload[1].toInt() and 0xFF
                        val data = gdspStreams[dtype]
                        if (data == null || data.isEmpty()) {
                            sendResponse(
                                moduleId,
                                byteArrayOf(0x10, 0x01, 0x01, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
                                false
                            )
                        } else {
                            activeGdspDtype = dtype
                            val resp = ByteBuffer.allocate(15).order(ByteOrder.LITTLE_ENDIAN)
                            resp.put(0x10)
                            resp.put(0x01)
                            resp.put(0x01)
                            resp.putInt(data.size)
                            resp.putShort(2026)
                            resp.put(1)
                            resp.put(15)
                            resp.put(0)
                            resp.put(0)
                            resp.put(0)
                            resp.put(0)
                            sendResponse(moduleId, resp.array(), encrypted = false)
                        }
                    }
                    ZeppConstants.GDSP_CMD_START_STREAM -> {
                        val dtype = activeGdspDtype ?: return
                        val data = gdspStreams[dtype] ?: ByteArray(0)
                        var seq = 0
                        var off = 0
                        while (off < data.size) {
                            val end = minOf(off + 180, data.size)
                            val chunk = byteArrayOf((seq++ and 0xFF).toByte()) + data.copyOfRange(off, end)
                            _notifications.emit(GattNotification(ZeppConstants.CHAR_GDSP_DATA, chunk))
                            off = end
                        }
                        val crc = CRC32().apply { update(data) }.value and 0xFFFFFFFFL
                        val resp = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
                        resp.put(0x10)
                        resp.put(0x02)
                        resp.put(0x01)
                        resp.putInt(crc.toInt())
                        sendResponse(moduleId, resp.array(), encrypted = false)
                    }
                    ZeppConstants.GDSP_CMD_CLOSE -> {
                        gdspCloseCount++
                        activeGdspDtype = null
                        sendResponse(moduleId, byteArrayOf(0x10, 0x03, 0x01), encrypted = false)
                    }
                }
            }
        }
    }
}
