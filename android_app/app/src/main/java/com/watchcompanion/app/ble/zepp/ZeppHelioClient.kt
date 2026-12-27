package com.watchcompanion.app.ble.zepp

import com.watchcompanion.app.ble.protocol.zepp.B163Ecdh
import com.watchcompanion.app.ble.protocol.zepp.ChannelV2Framer
import com.watchcompanion.app.ble.protocol.zepp.ChannelV2Message
import com.watchcompanion.app.ble.protocol.zepp.ChannelV2Reassembler
import com.watchcompanion.app.ble.protocol.zepp.GdspCodecs
import com.watchcompanion.app.ble.protocol.zepp.GdspHeader
import com.watchcompanion.app.ble.protocol.zepp.O4gCipher
import com.watchcompanion.app.ble.protocol.zepp.ZeppAlarmRecord
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.ble.protocol.zepp.ZeppControlCodecs
import com.watchcompanion.app.ble.protocol.zepp.ZeppProtocolException
import com.watchcompanion.app.ble.protocol.zepp.ZeppReadinessScore
import com.watchcompanion.app.ble.protocol.zepp.ZeppSessionCrypto
import com.watchcompanion.app.ble.protocol.zepp.ZeppSettingValue
import com.watchcompanion.app.ble.protocol.zepp.ZeppSettingWriteItem
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.ble.transport.GattWriteType
import java.io.ByteArrayOutputStream
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class GdspSegment(val header: GdspHeader, val rawBytes: ByteArray, val crc32: Long) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GdspSegment) return false
        return header == other.header && crc32 == other.crc32 && rawBytes.contentEquals(other.rawBytes)
    }

    override fun hashCode(): Int {
        var result = header.hashCode()
        result = 31 * result + crc32.hashCode()
        result = 31 * result + rawBytes.contentHashCode()
        return result
    }
}

/**
 * Coroutine-based ZeppOS Channel V2, AuthModule2 (B-163 ECDH + o4g), GDSP Mod 75, and
 * control module client running over any [GattTransport] (Android BLE or [FakeGattTransport]).
 */
@Suppress("ThrowsCount", "LoopWithTooManyJumpStatements")
class ZeppHelioClient(
    private val transport: GattTransport,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private var sessCounter = 0
    private var crypto: ZeppSessionCrypto? = null
    private val encryptedModules = ZeppConstants.DEFAULT_ENCRYPTED_MODULES.toMutableSet()
    private val reassembler = ChannelV2Reassembler()
    private val rxChannel = Channel<ChannelV2Message>(Channel.UNLIMITED)
    private val ackWaiters = ConcurrentHashMap<Pair<Int, Int>, CompletableDeferred<Unit>>()
    private val gdspBuffer = ByteArrayOutputStream()
    private var notifyJob: Job? = null
    private var started = false
    private var ownsScope = false

    val sessionCrypto: ZeppSessionCrypto? get() = crypto

    private fun nextSessId(): Int {
        sessCounter = (sessCounter % 255) + 1
        return sessCounter
    }

    suspend fun start() {
        if (started) return
        notifyJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            transport.notifications.collect { notif ->
                when (notif.characteristicUuid) {
                    ZeppConstants.CHAR_CHV2_WRITE -> {
                        val ack = ChannelV2Framer.parseAckFrame(notif.payload)
                        if (ack != null) {
                            ackWaiters.remove(ack.rxSessId to ack.rxPktIdx)?.complete(Unit)
                        }
                    }
                    ZeppConstants.CHAR_CHV2_NOTIFY -> {
                        val res = try {
                            reassembler.feed(notif.payload, crypto)
                        } catch (_: Exception) {
                            return@collect
                        }
                        if (res.ackToSend != null) {
                            scope.launch {
                                runCatching {
                                    transport.writeCharacteristic(
                                        ZeppConstants.HUAMI_SERVICE_UUID,
                                        ZeppConstants.CHAR_CHV2_NOTIFY,
                                        res.ackToSend,
                                        GattWriteType.WITHOUT_RESPONSE
                                    )
                                }
                            }
                        }
                        res.message?.let { rxChannel.trySend(it) }
                    }
                    ZeppConstants.CHAR_GDSP_DATA -> {
                        if (notif.payload.size > 1) {
                            synchronized(gdspBuffer) {
                                gdspBuffer.write(notif.payload, 1, notif.payload.size - 1)
                            }
                        }
                    }
                }
            }
        }
        transport.enableNotifications(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_CHV2_WRITE, true)
        transport.enableNotifications(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_CHV2_NOTIFY, true)
        transport.enableNotifications(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_GDSP_DATA, true)
        started = true
    }

    suspend fun stop() {
        if (!started) return
        notifyJob?.cancel()
        notifyJob = null
        reassembler.clear()
        ackWaiters.values.forEach { it.cancel() }
        ackWaiters.clear()
        runCatching {
            transport.enableNotifications(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_GDSP_DATA, false)
        }
        runCatching {
            transport.enableNotifications(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_CHV2_NOTIFY, false)
        }
        runCatching {
            transport.enableNotifications(ZeppConstants.HUAMI_SERVICE_UUID, ZeppConstants.CHAR_CHV2_WRITE, false)
        }
        started = false
        if (ownsScope) {
            scope.cancel()
        }
    }

    suspend fun sendModule(
        moduleId: Int,
        payload: ByteArray,
        encrypted: Boolean? = null,
        reqAck: Boolean = true,
        ackTimeoutMs: Long = 3_000L
    ): Int {
        val sessId = nextSessId()
        val useEnc = encrypted ?: (moduleId in encryptedModules)
        val wire = if (useEnc) {
            val activeCrypto = crypto
                ?: throw ZeppProtocolException("Module $moduleId requires encryption before auth")
            O4gCipher.encrypt(activeCrypto, sessId, payload)
        } else {
            payload
        }
        val packets = ChannelV2Framer.buildPackets(
            moduleId = moduleId,
            sessId = sessId,
            wirePayload = wire,
            origLen = payload.size,
            encrypted = useEnc,
            reqAck = reqAck,
            mtu = transport.negotiatedMtu
        )
        for ((pktIdx, pkt) in packets.withIndex()) {
            val waiter = if (reqAck) CompletableDeferred<Unit>() else null
            if (waiter != null) {
                ackWaiters[sessId to pktIdx] = waiter
            }
            try {
                transport.writeCharacteristic(
                    ZeppConstants.HUAMI_SERVICE_UUID,
                    ZeppConstants.CHAR_CHV2_WRITE,
                    pkt,
                    GattWriteType.WITHOUT_RESPONSE
                )
                if (waiter != null) {
                    withTimeout(ackTimeoutMs) { waiter.await() }
                }
            } finally {
                if (waiter != null) {
                    ackWaiters.remove(sessId to pktIdx)
                }
            }
        }
        return sessId
    }

    suspend fun waitForResponse(
        expectedModuleId: Int,
        prefix: ByteArray? = null,
        timeoutMs: Long = 10_000L
    ): ChannelV2Message = withTimeout(timeoutMs) {
        while (true) {
            val msg = rxChannel.receive()
            if (msg.moduleId != expectedModuleId) continue
            if (prefix != null && !msg.payload.startsWith(prefix)) continue
            return@withTimeout msg
        }
        @Suppress("UNREACHABLE_CODE")
        throw ZeppProtocolException("Unreachable")
    }

    suspend fun request(
        moduleId: Int,
        payload: ByteArray,
        expectedPrefix: ByteArray? = null,
        encrypted: Boolean? = null,
        timeoutMs: Long = 10_000L
    ): ByteArray {
        sendModule(moduleId, payload, encrypted = encrypted)
        return waitForResponse(moduleId, prefix = expectedPrefix, timeoutMs = timeoutMs).payload
    }

    suspend fun authenticate(
        authKey: ByteArray,
        clientPriv24: ByteArray? = null,
        timeoutMs: Long = 10_000L
    ): ZeppSessionCrypto {
        if (authKey.size != 16) {
            throw ZeppProtocolException("authKey must be 16 bytes, got ${authKey.size}")
        }
        // Step 1: Query auth info
        request(ZeppConstants.MOD_AUTH2, byteArrayOf(0x00), encrypted = false, timeoutMs = timeoutMs)

        // Step 2: Ephemeral NIST B-163 ECDH
        val keyPair = B163Ecdh.generateKeypair(clientPriv24)
        val ecdhReq = byteArrayOf(0x04, 0x02, 0x00, 0x02) + keyPair.publicKey48
        val ecdhResp = request(
            ZeppConstants.MOD_AUTH2,
            ecdhReq,
            expectedPrefix = byteArrayOf(0x10, 0x04),
            encrypted = false,
            timeoutMs = timeoutMs
        )
        if (ecdhResp.size < 67 || (ecdhResp[2].toInt() and 0xFF) != 0x01) {
            val status = if (ecdhResp.size >= 3) ecdhResp[2].toInt() and 0xFF else -1
            throw ZeppProtocolException("AuthModule2 ECDH failed: status=0x${status.toString(16)}")
        }
        val random16 = ecdhResp.copyOfRange(3, 19)
        val strapPub48 = ecdhResp.copyOfRange(19, 67)
        val shared24 = B163Ecdh.computeSharedSecret(keyPair.privateKey24, strapPub48)
        val derived = O4gCipher.deriveSessionCrypto(shared24, authKey)

        // Step 3: Challenge verification
        val chalCmd = O4gCipher.buildAuthChallengePayload(authKey, derived.sessionKey, random16)
        val chalResp = request(
            ZeppConstants.MOD_AUTH2,
            chalCmd,
            expectedPrefix = byteArrayOf(0x10, 0x05),
            encrypted = false,
            timeoutMs = timeoutMs
        )
        if (chalResp.size < 3 || (chalResp[2].toInt() and 0xFF) != 0x01) {
            val status = if (chalResp.size >= 3) chalResp[2].toInt() and 0xFF else -1
            throw ZeppProtocolException("AuthModule2 challenge rejected (status=$status)")
        }
        crypto = derived
        return derived
    }

    suspend fun discoverEncryptedModules(timeoutMs: Long = 5_000L): Set<Int> {
        val resp = runCatching {
            request(ZeppConstants.MOD_ECHO, byteArrayOf(0x03), encrypted = false, timeoutMs = timeoutMs)
        }.getOrNull() ?: return encryptedModules.toSet()

        if (resp.size >= 3 && (resp[0].toInt() and 0xFF) == 0x04 && (resp[1].toInt() and 0xFF) == 0x01) {
            val count = resp[2].toInt() and 0xFF
            val parsed = mutableSetOf<Int>()
            for (i in 0 until count) {
                val off = 3 + i * 2
                if (off + 2 <= resp.size) {
                    val mod = (resp[off].toInt() and 0xFF) or ((resp[off + 1].toInt() and 0xFF) shl 8)
                    parsed.add(mod)
                }
            }
            if (parsed.isNotEmpty()) {
                encryptedModules.clear()
                encryptedModules.addAll(parsed)
            }
        }
        return encryptedModules.toSet()
    }

    suspend fun queryGdspSupportedStreams(timeoutMs: Long = 10_000L): Map<Int, Int> {
        val resp = request(
            ZeppConstants.MOD_GDSP,
            ZeppControlCodecs.buildGdspVersionQuery(),
            expectedPrefix = byteArrayOf(0x10, ZeppConstants.GDSP_CMD_VERSION.toByte()),
            encrypted = false,
            timeoutMs = timeoutMs
        )
        if (resp.size < 7 || (resp[2].toInt() and 0xFF) != ZeppConstants.GDSP_STATUS_SUCCESS) {
            return emptyMap()
        }
        val count = (resp[5].toInt() and 0xFF) or ((resp[6].toInt() and 0xFF) shl 8)
        val streams = mutableMapOf<Int, Int>()
        for (i in 0 until count) {
            val off = 7 + i * 2
            if (off + 2 <= resp.size) {
                streams[resp[off].toInt() and 0xFF] = resp[off + 1].toInt() and 0xFF
            }
        }
        return streams
    }

    suspend fun closeGdspSession(timeoutMs: Long = 5_000L) {
        runCatching {
            request(
                ZeppConstants.MOD_GDSP,
                ZeppControlCodecs.buildGdspCloseNonDestructive(),
                expectedPrefix = byteArrayOf(0x10, ZeppConstants.GDSP_CMD_CLOSE.toByte()),
                encrypted = false,
                timeoutMs = timeoutMs
            )
        }
    }

    suspend fun fetchGdspSegment(
        dtype: Int,
        startUtc: Long,
        tzQuarterHours: Int = 0,
        timeoutMs: Long = 15_000L
    ): GdspSegment? {
        val req = GdspCodecs.encodeGdspHeaderRequest(dtype, startUtc, tzQuarterHours)
        var resp01 = request(
            ZeppConstants.MOD_GDSP,
            req,
            expectedPrefix = byteArrayOf(0x10, ZeppConstants.GDSP_CMD_HEADER.toByte()),
            encrypted = false,
            timeoutMs = timeoutMs
        )
        var header = GdspCodecs.parseGdspHeaderResponse(dtype, resp01)
        if (header.status == ZeppConstants.GDSP_STATUS_INVALID_STATE) {
            closeGdspSession()
            resp01 = request(
                ZeppConstants.MOD_GDSP,
                req,
                expectedPrefix = byteArrayOf(0x10, ZeppConstants.GDSP_CMD_HEADER.toByte()),
                encrypted = false,
                timeoutMs = timeoutMs
            )
            header = GdspCodecs.parseGdspHeaderResponse(dtype, resp01)
        }
        if (header.status != ZeppConstants.GDSP_STATUS_SUCCESS || header.totalCount <= 0L) {
            if (header.status == ZeppConstants.GDSP_STATUS_SUCCESS) {
                closeGdspSession()
            }
            return null
        }

        synchronized(gdspBuffer) { gdspBuffer.reset() }
        return try {
            val resp02 = request(
                ZeppConstants.MOD_GDSP,
                ZeppControlCodecs.buildGdspStartStream(),
                expectedPrefix = byteArrayOf(0x10, ZeppConstants.GDSP_CMD_START_STREAM.toByte()),
                encrypted = false,
                timeoutMs = timeoutMs
            )
            if (resp02.size < 3 || (resp02[2].toInt() and 0xFF) != ZeppConstants.GDSP_STATUS_SUCCESS) {
                val st = if (resp02.size >= 3) resp02[2].toInt() and 0xFF else -1
                throw ZeppProtocolException("GDSP 0x02 failed for dtype 0x${dtype.toString(16)}: status=$st")
            }
            val raw = synchronized(gdspBuffer) { gdspBuffer.toByteArray() }
            val rxCrc = if (resp02.size >= 7) O4gCipher.readU32Le(resp02, 3) else 0L
            if (rxCrc != 0L) {
                val crc = CRC32().apply { update(raw) }.value and 0xFFFFFFFFL
                if (crc != rxCrc) {
                    throw ZeppProtocolException(
                        "GDSP 0x${dtype.toString(16)} CRC32 mismatch: got 0x${crc.toString(16)}, " +
                            "expected 0x${rxCrc.toString(16)}"
                    )
                }
            }
            GdspSegment(header = header, rawBytes = raw, crc32 = rxCrc)
        } finally {
            closeGdspSession()
        }
    }

    suspend fun triggerVibrate(pattern: List<Pair<Int, Int>> = listOf(300 to 200, 300 to 200)) {
        val resp = request(
            ZeppConstants.MOD_MOTOR_VIBRATE,
            ZeppControlCodecs.buildVibratePayload(pattern),
            expectedPrefix = byteArrayOf(0x04),
            encrypted = true
        )
        if (resp.size < 2 || (resp[1].toInt() and 0xFF) != 0x01) {
            throw ZeppProtocolException("MotorVibrateModule rejected request")
        }
    }

    suspend fun readHealthSettings(): Map<Int, ZeppSettingValue> {
        val resp = request(
            ZeppConstants.MOD_SETTINGS,
            ZeppControlCodecs.buildSettingsQueryValues(ZeppConstants.SETTINGS_CAT_HEALTH),
            expectedPrefix = byteArrayOf(0x04),
            encrypted = true
        )
        return ZeppControlCodecs.parseSettingsValuesResponse(resp)
    }

    suspend fun writeHealthSettings(items: List<ZeppSettingWriteItem>) {
        if (items.isEmpty()) return
        val resp = request(
            ZeppConstants.MOD_SETTINGS,
            ZeppControlCodecs.buildSettingsWrite(items),
            expectedPrefix = byteArrayOf(0x06),
            encrypted = true
        )
        if (resp.size < 2 || (resp[1].toInt() and 0xFF) != 0x01) {
            throw ZeppProtocolException("SettingsModule write failed")
        }
    }

    suspend fun listAlarms(): List<ZeppAlarmRecord> {
        val resp = request(
            ZeppConstants.MOD_ALARM,
            ZeppControlCodecs.buildAlarmListQuery(),
            expectedPrefix = byteArrayOf(0x0A),
            encrypted = false
        )
        return ZeppControlCodecs.parseAlarmListResponse(resp)
    }

    suspend fun addAlarms(alarms: List<ZeppAlarmRecord>) {
        if (alarms.isEmpty()) return
        val resp = request(
            ZeppConstants.MOD_ALARM,
            ZeppControlCodecs.buildAlarmAddPayload(alarms),
            expectedPrefix = byteArrayOf(0x04),
            encrypted = false
        )
        if (resp.size < 2 || (resp[1].toInt() and 0xFF) != 0x01) {
            throw ZeppProtocolException("AlarmModule add failed")
        }
    }

    suspend fun deleteAlarms(alarmIds: List<Int>) {
        if (alarmIds.isEmpty()) return
        val resp = request(
            ZeppConstants.MOD_ALARM,
            ZeppControlCodecs.buildAlarmDeletePayload(alarmIds),
            expectedPrefix = byteArrayOf(0x06),
            encrypted = false
        )
        if (resp.size < 2 || (resp[1].toInt() and 0xFF) != 0x01) {
            throw ZeppProtocolException("AlarmModule delete failed")
        }
    }

    suspend fun readReadinessScores(sinceTs: Long): List<ZeppReadinessScore> {
        val resp = request(
            ZeppConstants.MOD_READINESS,
            ZeppControlCodecs.buildReadinessScoreQuery(sinceTs),
            expectedPrefix = byteArrayOf(0x09),
            encrypted = false
        )
        return GdspCodecs.decodeReadinessScoreMod73(resp)
    }

    suspend fun writeCurrentTime(dt: ZonedDateTime) {
        transport.writeCharacteristic(
            ZeppConstants.STD_CTS_SERVICE_UUID,
            ZeppConstants.CHAR_STD_CURRENT_TIME,
            GdspCodecs.encodeCurrentTime0x2A2B(dt),
            GattWriteType.WITH_RESPONSE
        )
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (this.size < prefix.size) return false
        for (i in prefix.indices) {
            if (this[i] != prefix[i]) return false
        }
        return true
    }
}
