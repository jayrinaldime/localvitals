package com.watchcompanion.app.ble.protocol

import java.time.ZonedDateTime
import kotlin.math.floor

/**
 * System, capability, battery, find-watch, notification, live measurement, and push codecs.
 * Mirrors `core/src/core/protocol/{system,notifications,live,push}.py`.
 */
object SystemCodecs {
    private const val MAX_NOTIFY_BYTES = 44
    private const val NOTIFY_CHUNK_BYTES = 11
    private const val BATTERY_MAX_PCT = 100

    fun buildSetTimePayload(nowLocal: ZonedDateTime = ZonedDateTime.now(), langId: Int = 1): ByteArray {
        val tzHours = nowLocal.offset.totalSeconds / 3600.0
        val wrappedHours = ((tzHours + 24.0) % 24.0)
        val tzByte = floor(wrappedHours * 2.0 + 1.0).toInt() and 0xFF
        return byteArrayOf(
            BcdCodec.toBcd(nowLocal.year % 2000).toByte(),
            BcdCodec.toBcd(nowLocal.monthValue).toByte(),
            BcdCodec.toBcd(nowLocal.dayOfMonth).toByte(),
            BcdCodec.toBcd(nowLocal.hour).toByte(),
            BcdCodec.toBcd(nowLocal.minute).toByte(),
            BcdCodec.toBcd(nowLocal.second).toByte(),
            (langId and 0xFF).toByte(),
            tzByte.toByte()
        )
    }

    fun parsePrimaryCaps(payload14: ByteArray): PrimaryCapabilities {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte primary caps payload" }
        val b = payload14
        return PrimaryCapabilities(
            temperatureCard = b.u8(0) == 1,
            watchfacePlate = (b.u8(1) and 0x01) != 0,
            heartRate = (b.u8(1) and 0x40) == 0,
            sleep = (b.u8(1) and 0x80) == 0,
            femaleHealth = (b.u8(2) and 0x01) != 0,
            spo2 = (b.u8(3) and 0x02) != 0,
            bloodPressure = (b.u8(3) and 0x04) != 0,
            oneKeyMeasure = (b.u8(3) and 0x10) != 0,
            screenWidth = b.u16Le(4),
            screenHeight = b.u16Le(6),
            newSleep0x27 = b.u8(8) == 1,
            builtInGps = (b.u8(10) and 0x08) != 0,
            appMeasure0x69 = (b.u8(10) and 0x20) != 0,
            bloodSugar = (b.u8(11) and 0x80) != 0,
            stress = (b.u8(13) and 0x10) != 0,
            hrv = (b.u8(13) and 0x20) != 0
        )
    }

    fun parseExtendedCaps(payload14: ByteArray): ExtendedCapabilities {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte extended caps payload" }
        val b = payload14
        return ExtendedCapabilities(
            screenless = (b.u8(1) and 0x40) != 0,
            sedentaryReminder = (b.u8(3) and 0x04) != 0,
            drinkReminder = (b.u8(3) and 0x08) != 0,
            notifications = (b.u8(3) and 0x20) != 0,
            alarm = (b.u8(6) and 0x40) != 0,
            dnd = (b.u8(6) and 0x80) != 0,
            callReminder = (b.u8(7) and 0x02) != 0,
            ecg = (b.u8(9) and 0x02) != 0,
            audio = (b.u8(9) and 0x10) != 0,
            meetingRecord = (b.u8(9) and 0x20) != 0,
            watchBodyBattery = (b.u8(9) and 0x40) != 0,
            appStartSport = (b.u8(11) and 0x01) != 0
        )
    }

    fun parseBatteryResponse(deviceMac: String, payload14: ByteArray, recordedTsUtc: Long): ParsedBatteryReading {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte battery payload" }
        val pct = payload14.u8(0).coerceIn(0, BATTERY_MAX_PCT)
        return ParsedBatteryReading(
            deviceMac = deviceMac,
            recordedTsUtc = recordedTsUtc,
            levelPct = pct,
            isCharging = payload14.u8(1) == 1,
            source = "poll"
        )
    }

    fun buildFindDevicePayload(): ByteArray = BleConstants.FIND_DEVICE_PAYLOAD.copyOf()

    /**
     * Build `0x72` notification payloads (`[msg_type, total_pkts, seq_idx, utf8[:11]]`).
     * Default `oneBasedSeq = false` matches `core/src/core/protocol/notifications.py`.
     */
    fun buildNotificationPayloads(
        message: String,
        msgType: Int = BleConstants.DEFAULT_NOTIFY_TYPE,
        oneBasedSeq: Boolean = false
    ): List<ByteArray> {
        val rawText = message.trim().ifEmpty { "Alert" }
        val encodedFull = rawText.toByteArray(Charsets.UTF_8)
        val encoded = if (encodedFull.size > MAX_NOTIFY_BYTES) {
            encodedFull.copyOfRange(0, MAX_NOTIFY_BYTES)
        } else {
            encodedFull
        }
        val chunks = ArrayList<ByteArray>()
        var offset = 0
        while (offset < encoded.size) {
            val end = minOf(offset + NOTIFY_CHUNK_BYTES, encoded.size)
            chunks += encoded.copyOfRange(offset, end)
            offset = end
        }
        val total = chunks.size
        return chunks.mapIndexed { idx, chunk ->
            val seq = if (oneBasedSeq) idx + 1 else idx
            val pkt = ByteArray(3 + chunk.size)
            pkt[0] = (msgType and 0xFF).toByte()
            pkt[1] = (total and 0xFF).toByte()
            pkt[2] = (seq and 0xFF).toByte()
            chunk.copyInto(pkt, destinationOffset = 3)
            pkt
        }
    }
}

object LiveMeasurementCodec {
    fun buildStartPayload(metric: LiveMetricType): ByteArray =
        byteArrayOf(metric.typeCode.toByte(), metric.startParam.toByte())

    fun buildStopPayload(metric: LiveMetricType): ByteArray = byteArrayOf(metric.typeCode.toByte(), 0x00, 0x00)

    fun parseLivePacket(packet16b: ByteArray): LiveReadingFrame? {
        if (packet16b.size != Packet16.FRAME_SIZE) return null
        val cmdId = packet16b.u8(0) and 0x7F
        if (cmdId != BleConstants.CMD_LIVE_START && cmdId != BleConstants.CMD_LIVE_STOP) {
            return null
        }
        return LiveReadingFrame(
            isStop = cmdId == BleConstants.CMD_LIVE_STOP,
            metricTypeCode = packet16b.u8(1),
            errorCode = packet16b.u8(2),
            value = packet16b.u8(3),
            sbp = packet16b.u8(4),
            dbp = packet16b.u8(5)
        )
    }
}

object PushPacketCodec {
    fun parsePushPacket(packet16b: ByteArray): PushEvent {
        require(packet16b.size == Packet16.FRAME_SIZE) { "Expected 16-byte push packet" }
        val cmdId = packet16b.u8(0) and 0x7F
        val subtype = packet16b.u8(1)
        val rawHex = packet16b.toHexString()

        return when (subtype) {
            BleConstants.PUSH_SUBTYPE_BATTERY -> PushEvent(
                cmdId = cmdId,
                subtype = subtype,
                rawHex = rawHex,
                batteryPct = packet16b.u8(2),
                isCharging = packet16b.u8(3) == 1,
                eventName = "battery_update"
            )
            BleConstants.PUSH_SUBTYPE_HIGH_HR -> PushEvent(
                cmdId = cmdId,
                subtype = subtype,
                rawHex = rawHex,
                highHrBpm = packet16b.u8(2),
                eventName = "high_hr_alert"
            )
            BleConstants.PUSH_SUBTYPE_DRINK_WATER -> PushEvent(
                cmdId = cmdId,
                subtype = subtype,
                rawHex = rawHex,
                eventName = "drink_water_reminder"
            )
            BleConstants.PUSH_SUBTYPE_SEDENTARY -> PushEvent(
                cmdId = cmdId,
                subtype = subtype,
                rawHex = rawHex,
                eventName = "sedentary_reminder"
            )
            else -> PushEvent(
                cmdId = cmdId,
                subtype = subtype,
                rawHex = rawHex,
                eventName = "unknown_0x%02X".format(subtype)
            )
        }
    }
}
