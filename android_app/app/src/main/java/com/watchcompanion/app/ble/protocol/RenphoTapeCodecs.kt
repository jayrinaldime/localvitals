package com.watchcompanion.app.ble.protocol

/**
 * Pure-Kotlin clean-room protocol codecs for the Renpho R-Y002 (V2 / FW 5.0)
 * zero-pairing Bluetooth smart body tape measure.
 *
 * Strictly zero `android.*` imports so all framing, debouncing, and bitmask logic
 * runs deterministically on the JVM.
 */
object RenphoTapeCodecs {
    const val SERVICE_UUID = "00001a10-0000-1000-8000-00805f9b34fb"
    const val CHAR_WRITE_UUID = "00001a11-0000-1000-8000-00805f9b34fb"
    const val CHAR_NOTIFY_UUID = "00001a12-0000-1000-8000-00805f9b34fb"
    const val COMPANY_ID = 0x1A10
    const val LOCAL_NAME = "R-Y002"

    const val HEADER_0 = 0x55
    const val HEADER_1 = 0xAA

    const val CMD_SWITCH_PART = 0x10
    const val CMD_LIVE_MEASUREMENT = 0x14
    const val CMD_OFFLINE_STATUS = 0x17
    const val CMD_SET_MODE_PARTS = 0x93
    const val CMD_OFFLINE_ACK = 0x95
    const val CMD_OFFLINE_RECORD = 0x96
    const val CMD_ONLINE_SYNC = 0x9A

    const val ACTION_LIVE = 0
    const val ACTION_SAVE = 1
    const val ACTION_SAVE_ALL = 2

    fun buildFrame(cmd: Int, payload: ByteArray): ByteArray {
        val totalLen = 6 + payload.size
        val out = ByteArray(totalLen)
        out[0] = HEADER_0.toByte()
        out[1] = HEADER_1.toByte()
        out[2] = (cmd and 0xFF).toByte()
        out[3] = ((payload.size ushr 8) and 0xFF).toByte()
        out[4] = (payload.size and 0xFF).toByte()
        payload.copyInto(out, destinationOffset = 5)
        var sum = 0
        for (i in 0 until totalLen - 1) {
            sum = (sum + (out[i].toInt() and 0xFF)) and 0xFF
        }
        out[totalLen - 1] = sum.toByte()
        return out
    }

    fun parseFrame(bytes: ByteArray): TapeFrame? {
        val headerValid = bytes.size >= 6 &&
            (bytes[0].toInt() and 0xFF) == HEADER_0 &&
            (bytes[1].toInt() and 0xFF) == HEADER_1
        val payloadLen = if (headerValid) {
            ((bytes[3].toInt() and 0xFF) shl 8) or (bytes[4].toInt() and 0xFF)
        } else {
            -1
        }
        if (!headerValid || bytes.size != 6 + payloadLen) return null
        var sum = 0
        for (i in 0 until bytes.size - 1) {
            sum = (sum + (bytes[i].toInt() and 0xFF)) and 0xFF
        }
        val expectedChecksum = bytes[bytes.size - 1].toInt() and 0xFF
        if (sum != expectedChecksum) return null
        return TapeFrame(
            cmd = bytes[2].toInt() and 0xFF,
            payload = bytes.copyOfRange(5, 5 + payloadLen)
        )
    }

    /**
     * Build a single-bit `0x93` (`mode=1`, `1 << (code - 1)`) LED jump command for
     * standard parts `1..12`. Returns `null` for app-side `custom_1..custom_6` (`13..18`)
     * because the R-Y002 hardware LED display only supports parts `1..12`.
     */
    fun buildLedJumpCommand(part: TapeBodyPart): ByteArray? {
        if (!part.isStandard || part.code !in 1..12) return null
        val mask = 1 shl (part.code - 1)
        val payload = byteArrayOf(
            0x01,
            ((mask ushr 16) and 0xFF).toByte(),
            ((mask ushr 8) and 0xFF).toByte(),
            (mask and 0xFF).toByte()
        )
        return buildFrame(CMD_SET_MODE_PARTS, payload)
    }

    fun buildOfflineAckCommand(): ByteArray = buildFrame(CMD_OFFLINE_ACK, byteArrayOf(0x00))

    fun buildPullOfflineSessionCommand(recordIndex: Int? = null): ByteArray {
        val arg = if (recordIndex == null) 0xAA else ((recordIndex - 1) and 0xFF)
        return buildFrame(CMD_OFFLINE_RECORD, byteArrayOf(arg.toByte()))
    }

    fun buildOnlineInitCommand(): ByteArray = buildFrame(CMD_ONLINE_SYNC, byteArrayOf(0x01))

    fun decodeLiveMeasurement(payload: ByteArray): TapeLiveFrame? {
        if (payload.size < 12) return null
        val rawValue = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        val partCode = payload[3].toInt() and 0xFF
        val action = payload[4].toInt() and 0xFF
        val unitFlag = payload[5].toInt() and 0xFF
        val mode = payload[6].toInt() and 0xFF
        val collectBits = ((payload[7].toInt() and 0xFF) shl 16) or
            ((payload[8].toInt() and 0xFF) shl 8) or
            (payload[9].toInt() and 0xFF)
        val batteryFlag = payload[10].toInt() and 0xFF
        val isSleeping = (payload[11].toInt() and 0xFF) == 1
        return TapeLiveFrame(
            valueCm = rawValue / 100.0,
            part = TapeBodyPart.fromCode(partCode),
            partCode = partCode,
            action = action,
            unitFlag = unitFlag,
            mode = mode,
            collectBits = collectBits,
            batteryFlag = batteryFlag,
            isSleeping = isSleeping
        )
    }

    fun decodeSwitchPart(payload: ByteArray): TapeBodyPart? {
        if (payload.isEmpty()) return null
        return TapeBodyPart.fromCode(payload[0].toInt() and 0xFF)
    }

    fun decodeOfflineStatus(payload: ByteArray): TapeOfflineStatus? {
        if (payload.size < 2) return null
        val hasPending = (payload[0].toInt() and 0xFF) == 1
        val count = payload[1].toInt() and 0xFF
        return TapeOfflineStatus(hasPending = hasPending, count = count)
    }

    fun decodeOfflineRecordPage(payload: ByteArray): TapeOfflinePage? {
        if (payload.size < 6) return null
        val page = payload[0].toInt() and 0xFF
        val recIndex = payload[1].toInt() and 0xFF
        return when (page) {
            3 -> decodeOfflinePage3(payload, recIndex)
            2 -> decodeOfflinePage2(payload, recIndex)
            1 -> decodeOfflinePage1(payload, recIndex)
            0 -> decodeOfflinePage0(payload, recIndex)
            else -> null
        }
    }

    private fun decodeOfflinePage3(payload: ByteArray, recIndex: Int): TapeOfflinePage? {
        if (payload.size < 14) return null
        val elapsedSec = ((payload[2].toLong() and 0xFF) shl 24) or
            ((payload[3].toLong() and 0xFF) shl 16) or
            ((payload[4].toLong() and 0xFF) shl 8) or
            (payload[5].toLong() and 0xFF)
        return TapeOfflinePage(
            page = 3,
            recIndex = recIndex,
            elapsedSecondsAgo = elapsedSec,
            partsCm = buildMap {
                putPartIfPositive("neck", readU16Be(payload, 6))
                putPartIfPositive("shoulder", readU16Be(payload, 8))
                putPartIfPositive("right_arm", readU16Be(payload, 10))
                putPartIfPositive("left_arm", readU16Be(payload, 12))
            }
        )
    }

    private fun decodeOfflinePage2(payload: ByteArray, recIndex: Int): TapeOfflinePage? {
        if (payload.size < 14) return null
        return TapeOfflinePage(
            page = 2,
            recIndex = recIndex,
            elapsedSecondsAgo = null,
            partsCm = buildMap {
                putPartIfPositive("chest", readU16Be(payload, 2))
                putPartIfPositive("waist", readU16Be(payload, 4))
                putPartIfPositive("abdomen", readU16Be(payload, 6))
                putPartIfPositive("hip", readU16Be(payload, 8))
                putPartIfPositive("right_thigh", readU16Be(payload, 10))
                putPartIfPositive("left_thigh", readU16Be(payload, 12))
            }
        )
    }

    private fun decodeOfflinePage1(payload: ByteArray, recIndex: Int): TapeOfflinePage? {
        if (payload.size < 14) return null
        return TapeOfflinePage(
            page = 1,
            recIndex = recIndex,
            elapsedSecondsAgo = null,
            partsCm = buildMap {
                putPartIfPositive("right_calf", readU16Be(payload, 2))
                putPartIfPositive("left_calf", readU16Be(payload, 4))
                putPartIfPositive("custom_1", readU16Be(payload, 6))
                putPartIfPositive("custom_2", readU16Be(payload, 8))
                putPartIfPositive("custom_3", readU16Be(payload, 10))
                putPartIfPositive("custom_4", readU16Be(payload, 12))
            }
        )
    }

    private fun decodeOfflinePage0(payload: ByteArray, recIndex: Int): TapeOfflinePage = TapeOfflinePage(
        page = 0,
        recIndex = recIndex,
        elapsedSecondsAgo = null,
        partsCm = buildMap {
            putPartIfPositive("custom_5", readU16Be(payload, 2))
            putPartIfPositive("custom_6", readU16Be(payload, 4))
        }
    )

    private val NAME_HINTS = listOf("r-y002", "es-tape", "r-y001", "renpho")

    fun parseAdvertisement(
        localName: String?,
        manufacturerData: ByteArray?,
        serviceUuids: List<String> = emptyList()
    ): TapeAdvertisement? {
        val lowerName = localName?.trim()?.lowercase().orEmpty()
        val nameMatches = NAME_HINTS.any { hint -> lowerName.contains(hint) }
        val serviceMatches = serviceUuids.any { it.equals(SERVICE_UUID, ignoreCase = true) }
        val fallbackName = localName?.takeIf { it.isNotBlank() } ?: LOCAL_NAME
        return when {
            manufacturerData != null && manufacturerData.size >= 10 -> {
                val mac = (4..9).joinToString(":") { idx ->
                    "%02X".format(manufacturerData[idx].toInt() and 0xFF)
                }
                val hwRev = if (manufacturerData.size >= 11) manufacturerData[10].toInt() and 0xFF else null
                val fwRev = if (manufacturerData.size >= 12) manufacturerData[11].toInt() and 0xFF else null
                TapeAdvertisement(
                    deviceName = fallbackName,
                    macAddress = mac,
                    hardwareVersion = hwRev,
                    firmwareVersion = fwRev
                )
            }
            nameMatches || serviceMatches || manufacturerData != null -> {
                TapeAdvertisement(
                    deviceName = fallbackName,
                    macAddress = null,
                    hardwareVersion = null,
                    firmwareVersion = null
                )
            }
            else -> null
        }
    }

    private fun readU16Be(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    private fun MutableMap<String, Double>.putPartIfPositive(key: String, raw: Int) {
        if (raw > 0) {
            put(key, raw / 100.0)
        }
    }
}

enum class TapeBodyPart(val code: Int, val partKey: String, val isStandard: Boolean) {
    NECK(1, "neck", true),
    SHOULDER(2, "shoulder", true),
    RIGHT_ARM(3, "right_arm", true),
    LEFT_ARM(4, "left_arm", true),
    CHEST(5, "chest", true),
    WAIST(6, "waist", true),
    ABDOMEN(7, "abdomen", true),
    HIP(8, "hip", true),
    RIGHT_THIGH(9, "right_thigh", true),
    LEFT_THIGH(10, "left_thigh", true),
    RIGHT_CALF(11, "right_calf", true),
    LEFT_CALF(12, "left_calf", true),
    CUSTOM_1(13, "custom_1", false),
    CUSTOM_2(14, "custom_2", false),
    CUSTOM_3(15, "custom_3", false),
    CUSTOM_4(16, "custom_4", false),
    CUSTOM_5(17, "custom_5", false),
    CUSTOM_6(18, "custom_6", false);

    companion object {
        fun fromCode(code: Int): TapeBodyPart? = entries.firstOrNull { it.code == code }
        fun fromPartKey(key: String): TapeBodyPart? = entries.firstOrNull { it.partKey == key }
    }
}

data class TapeFrame(val cmd: Int, val payload: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is TapeFrame && cmd == other.cmd && payload.contentEquals(other.payload)

    override fun hashCode(): Int = 31 * cmd + payload.contentHashCode()
}

data class TapeLiveFrame(
    val valueCm: Double,
    val part: TapeBodyPart?,
    val partCode: Int,
    val action: Int,
    val unitFlag: Int,
    val mode: Int,
    val collectBits: Int,
    val batteryFlag: Int,
    val isSleeping: Boolean
)

data class TapeOfflineStatus(val hasPending: Boolean, val count: Int)

data class TapeOfflinePage(
    val page: Int,
    val recIndex: Int,
    val elapsedSecondsAgo: Long?,
    val partsCm: Map<String, Double>
)

data class TapeOfflineSession(val recIndex: Int, val elapsedSecondsAgo: Long, val partsCm: Map<String, Double>)

data class TapeAdvertisement(
    val deviceName: String,
    val macAddress: String?,
    val hardwareVersion: Int?,
    val firmwareVersion: Int?
)

/**
 * Edge-trigger debouncer for R-Y002 ~5-frame Save (`action=1`) and Save All (`action=2`) bursts.
 * Strictly ignores `raw_value` on `action=2` per `docs/renpho_ry002_spec.md`.
 */
class TapeLiveDebouncer {
    private var lastAction: Int = RenphoTapeCodecs.ACTION_LIVE

    sealed interface ActionTrigger {
        data class SavePart(val part: TapeBodyPart?, val valueCm: Double) : ActionTrigger
        data object SaveAllSession : ActionTrigger
    }

    fun onLiveFrame(frame: TapeLiveFrame): ActionTrigger? {
        val prev = lastAction
        lastAction = frame.action
        return when {
            prev == RenphoTapeCodecs.ACTION_LIVE && frame.action == RenphoTapeCodecs.ACTION_SAVE ->
                ActionTrigger.SavePart(frame.part, frame.valueCm)
            prev == RenphoTapeCodecs.ACTION_LIVE && frame.action == RenphoTapeCodecs.ACTION_SAVE_ALL ->
                ActionTrigger.SaveAllSession
            else -> null
        }
    }

    fun reset() {
        lastAction = RenphoTapeCodecs.ACTION_LIVE
    }
}

/** Reassembles 4 sequential `0x96` pages (`3, 2, 1, 0`) into a complete offline session. */
class TapeOfflineSessionAssembler {
    private val pagesByRec = mutableMapOf<Int, MutableMap<Int, TapeOfflinePage>>()

    fun addPage(page: TapeOfflinePage): TapeOfflineSession? {
        val bucket = pagesByRec.getOrPut(page.recIndex) { mutableMapOf() }
        bucket[page.page] = page
        if (listOf(3, 2, 1, 0).all { it in bucket }) {
            val p3 = bucket.getValue(3)
            val merged = buildMap {
                putAll(p3.partsCm)
                putAll(bucket.getValue(2).partsCm)
                putAll(bucket.getValue(1).partsCm)
                putAll(bucket.getValue(0).partsCm)
            }
            pagesByRec.remove(page.recIndex)
            return TapeOfflineSession(
                recIndex = page.recIndex,
                elapsedSecondsAgo = p3.elapsedSecondsAgo ?: 0L,
                partsCm = merged
            )
        }
        return null
    }

    fun clear() {
        pagesByRec.clear()
    }
}
