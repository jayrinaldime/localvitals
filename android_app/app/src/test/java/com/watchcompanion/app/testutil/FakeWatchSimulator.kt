package com.watchcompanion.app.testutil

import com.watchcompanion.app.ble.protocol.BcdCodec
import com.watchcompanion.app.ble.protocol.BigDataCodec
import com.watchcompanion.app.ble.protocol.BigDataPacket
import com.watchcompanion.app.ble.protocol.BigDataReassembler
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.Packet16
import com.watchcompanion.app.ble.protocol.ParsedFrame16
import com.watchcompanion.app.ble.protocol.WatchTimestamps
import java.time.LocalDate

/**
 * Deterministic synthetic `HK13_XXXX` smartwatch simulator for automated JVM testing.
 * Generates valid 16-byte checksummed responses and MTU-chunked `0xBC` BigData CRC-16/MODBUS
 * streams with optional fault injection.
 */
class FakeWatchSimulator(
    var deviceMac: String = "AA:BB:CC:DD:EE:FF",
    var deviceName: String = "HK13_XXXX",
    var firmwareRev: String = "HK13_1.00.10_260902",
    var hardwareRev: String = "HK13_V1.0",
    var softwareRev: String = "1.0.0",
    var anchorDate: LocalDate = LocalDate.of(2026, 12, 5),
    var tzOffsetMin: Int = 540,
    var batteryPct: Int = 84,
    var isCharging: Boolean = false,
    var useLegacySleep: Boolean = false
) {
    // Mutable watch sensor configuration registers
    var hrEnabled: Boolean = true
    var hrIntervalMin: Int = 10
    var hrMinSupportedInterval: Int = 5
    var hrLowThreshold: Int = 0
    var hrHighThreshold: Int = 0
    var hrWarningSwitch: Int = 2
    var spo2Enabled: Boolean = false
    var stressEnabled: Boolean = true
    var hrvEnabled: Boolean = false

    // Fault injection knobs
    var mtuSize: Int = 23
    var connectFailuresRemaining: Int = 0
    var corruptBigDataCrcRemaining: Int = 0
    val errorResponseCmds: MutableSet<Int> = mutableSetOf()
    val corruptChecksumOnceCmds: MutableSet<Int> = mutableSetOf()
    val timeoutCmds: MutableSet<Int> = mutableSetOf()
    var disconnectOnCmd: Int? = null
    var liveReadingCount: Int = 3
    var liveNotWornFirst: Boolean = false
    var workoutTelemetryCount: Int = 3
    var workoutHrSequence: List<Int> = listOf(128, 136, 142)
    var workoutRejectNextStart: Boolean = false

    // Recorded command audit trail
    val sentFrames16: MutableList<ParsedFrame16> = mutableListOf()
    val sentBigData: MutableList<BigDataPacket> = mutableListOf()
    val sentRawCommands: MutableList<Int> = mutableListOf()

    private val incomingBigDataReassembler = BigDataReassembler()

    fun handle16bWrite(rawFrame: ByteArray): List<ByteArray> {
        val frame = Packet16.parseFrame(rawFrame)
        sentFrames16 += frame
        sentRawCommands += frame.cmdId

        if (frame.cmdId in timeoutCmds) {
            return emptyList()
        }
        if (frame.cmdId in errorResponseCmds) {
            return listOf(Packet16.buildFrame(frame.cmdId or 0x80))
        }

        val replies = dispatch16bCommand(frame)
        return if (corruptChecksumOnceCmds.remove(frame.cmdId) && replies.isNotEmpty()) {
            val corrupted = replies.first().copyOf()
            corrupted[15] = (corrupted[15].toInt() xor 0xFF).toByte()
            listOf(corrupted) + replies.drop(1)
        } else {
            replies
        }
    }

    fun handleBigDataWriteChunk(chunk: ByteArray): List<ByteArray> {
        val packet = incomingBigDataReassembler.feed(chunk) ?: return emptyList()
        sentBigData += packet
        sentRawCommands += packet.cmdId

        if (packet.cmdId in timeoutCmds) {
            return emptyList()
        }

        val responsePayload = dispatchBigDataCommand(packet)
        val rawFrame = BigDataCodec.buildFrame(packet.cmdId, responsePayload)
        if (corruptBigDataCrcRemaining > 0) {
            corruptBigDataCrcRemaining--
            rawFrame[rawFrame.lastIndex] = (rawFrame[rawFrame.lastIndex].toInt() xor 0x55).toByte()
        }
        return BigDataCodec.chunkBytes(rawFrame, mtuSize)
    }

    private fun dispatch16bCommand(frame: ParsedFrame16): List<ByteArray> = when (frame.cmdId) {
        BleConstants.CMD_SET_TIME -> listOf(buildSetTimeReply())
        BleConstants.CMD_CAPS_EXT -> listOf(buildExtendedCapsReply())
        BleConstants.CMD_BATTERY -> listOf(
            Packet16.buildFrame(
                BleConstants.CMD_BATTERY,
                byteArrayOf(batteryPct.toByte(), if (isCharging) 1 else 0)
            )
        )
        BleConstants.CMD_TODAY_TOTALS -> listOf(buildTodayTotalsReply())
        BleConstants.CMD_STEP_DETAILS -> buildStepDetailsReplies(frame.payload14[0].toInt() and 0xFF)
        BleConstants.CMD_HR_HISTORY -> buildHrHistoryReplies(frame.payload14)
        BleConstants.CMD_LEGACY_SLEEP -> buildLegacySleepReplies(frame.payload14[0].toInt() and 0xFF)
        BleConstants.CMD_STRESS_HISTORY -> buildSeries30mReplies(
            cmdId = BleConstants.CMD_STRESS_HISTORY,
            dayOffset = frame.payload14[0].toInt() and 0xFF,
            samples = listOf(28, 32, 41, 35)
        )
        BleConstants.CMD_HRV_HISTORY -> buildSeries30mReplies(
            cmdId = BleConstants.CMD_HRV_HISTORY,
            dayOffset = frame.payload14[0].toInt() and 0xFF,
            samples = listOf(58, 62, 65, 60)
        )
        else -> dispatchControlOrConfigCommand(frame)
    }

    private fun dispatchControlOrConfigCommand(frame: ParsedFrame16): List<ByteArray> = when (frame.cmdId) {
        BleConstants.CMD_HR_CONFIG -> listOf(handleHrConfig(frame.payload14))
        BleConstants.CMD_SPO2_CONFIG -> listOf(handleSpo2Config(frame.payload14))
        BleConstants.CMD_STRESS_CONFIG -> listOf(handleStressConfig(frame.payload14))
        BleConstants.CMD_HRV_CONFIG -> listOf(handleHrvConfig(frame.payload14))
        BleConstants.CMD_FIND_DEVICE,
        BleConstants.CMD_NOTIFICATION_PUSH -> listOf(Packet16.buildFrame(frame.cmdId))
        BleConstants.CMD_LIVE_START -> buildLiveStartReplies(frame.payload14)
        BleConstants.CMD_LIVE_STOP -> listOf(
            Packet16.buildFrame(BleConstants.CMD_LIVE_STOP, byteArrayOf(frame.payload14[0], 0x00, 0x00))
        )
        BleConstants.CMD_WORKOUT_CONTROL -> buildWorkoutControlReplies(frame.payload14)
        else -> listOf(Packet16.buildFrame(frame.cmdId))
    }

    private fun dispatchBigDataCommand(packet: BigDataPacket): ByteArray = when (packet.cmdId) {
        BleConstants.BD_SLEEP -> buildSleepBigDataPayload()
        BleConstants.BD_NAP -> buildNapBigDataPayload()
        BleConstants.BD_HOURLY_SPO2 -> buildHourlySpo2Payload()
        BleConstants.BD_MANUAL_SPO2 -> buildManualSpo2Payload()
        BleConstants.BD_MANUAL_HR -> buildManualHrPayload()
        else -> ByteArray(0)
    }

    private fun buildSetTimeReply(): ByteArray {
        val payload = byteArrayOf(
            0x00,
            0x00,
            0x01,
            0x12,
            0x00,
            0x00,
            0x00,
            0x00,
            if (useLegacySleep) 0x00 else 0x01,
            0x00,
            0x20,
            0x00,
            0x00,
            0x30
        )
        return Packet16.buildFrame(BleConstants.CMD_SET_TIME, payload)
    }

    private fun buildExtendedCapsReply(): ByteArray = Packet16.buildFrame(
        BleConstants.CMD_CAPS_EXT,
        byteArrayOf(0x00, 0x40, 0x00, 0x20, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
    )

    private fun buildTodayTotalsReply(): ByteArray {
        // 6420 steps, 500 running, 340 cal, 4800 m, 45 min active
        val p = ByteArray(14)
        p[1] = (6420 ushr 8).toByte()
        p[2] = (6420 and 0xFF).toByte()
        p[4] = (500 ushr 8).toByte()
        p[5] = (500 and 0xFF).toByte()
        p[7] = (340 ushr 8).toByte()
        p[8] = (340 and 0xFF).toByte()
        p[10] = (4800 ushr 8).toByte()
        p[11] = (4800 and 0xFF).toByte()
        p[13] = 45
        return Packet16.buildFrame(BleConstants.CMD_TODAY_TOTALS, p)
    }

    private fun buildStepDetailsReplies(dayOffset: Int): List<ByteArray> {
        if (dayOffset > 0) {
            return listOf(Packet16.buildFrame(BleConstants.CMD_STEP_DETAILS, byteArrayOf(0xFF.toByte())))
        }
        val header = Packet16.buildFrame(
            BleConstants.CMD_STEP_DETAILS,
            byteArrayOf(0xF0.toByte(), 0x00, 0x01)
        )
        val d = anchorDate
        val slotPkt = ByteArray(14).apply {
            this[0] = BcdCodec.toBcd(d.year % 2000).toByte()
            this[1] = BcdCodec.toBcd(d.monthValue).toByte()
            this[2] = BcdCodec.toBcd(d.dayOfMonth).toByte()
            this[3] = 32
            this[4] = 0
            this[5] = 1
            this[6] = 12 // * 10 = 120 cal
            this[8] = (450 and 0xFF).toByte()
            this[9] = (450 ushr 8).toByte()
            this[10] = (320 and 0xFF).toByte()
            this[11] = (320 ushr 8).toByte()
        }
        return listOf(header, Packet16.buildFrame(BleConstants.CMD_STEP_DETAILS, slotPkt))
    }

    private fun buildHrHistoryReplies(queryPayload: ByteArray): List<ByteArray> {
        val todayQuery = WatchTimestamps.localMidnightQueryTs(anchorDate, tzOffsetMin)
        val reqQuery = (queryPayload[0].toLong() and 0xFF) or
            ((queryPayload[1].toLong() and 0xFF) shl 8) or
            ((queryPayload[2].toLong() and 0xFF) shl 16) or
            ((queryPayload[3].toLong() and 0xFF) shl 24)
        if (reqQuery != todayQuery) {
            return listOf(Packet16.buildFrame(BleConstants.CMD_HR_HISTORY, byteArrayOf(0xFF.toByte())))
        }
        val p0 = Packet16.buildFrame(BleConstants.CMD_HR_HISTORY, byteArrayOf(0x00, 0x03, 0x05))
        val p1 = Packet16.buildFrame(
            BleConstants.CMD_HR_HISTORY,
            byteArrayOf(0x01, 0, 0, 0, 0, 62, 64, 0, 70, 72, 0, 0, 0, 0)
        )
        val p2 = Packet16.buildFrame(
            BleConstants.CMD_HR_HISTORY,
            byteArrayOf(0x02, 75, 73)
        )
        return listOf(p0, p1, p2)
    }

    private fun buildLegacySleepReplies(dayOffset: Int): List<ByteArray> {
        if (dayOffset > 0) {
            return listOf(Packet16.buildFrame(BleConstants.CMD_LEGACY_SLEEP, byteArrayOf(0xFF.toByte())))
        }
        val d = anchorDate
        val header = Packet16.buildFrame(BleConstants.CMD_LEGACY_SLEEP, byteArrayOf(0xF0.toByte()))
        fun epoch(slot: Int, idx: Int, type: Int, motion: Int): ByteArray = Packet16.buildFrame(
            BleConstants.CMD_LEGACY_SLEEP,
            byteArrayOf(
                BcdCodec.toBcd(d.year % 2000).toByte(),
                BcdCodec.toBcd(d.monthValue).toByte(),
                BcdCodec.toBcd(d.dayOfMonth).toByte(),
                slot.toByte(),
                idx.toByte(),
                3,
                type.toByte(),
                15,
                motion.toByte()
            )
        )
        return listOf(header, epoch(4, 0, 1, 20), epoch(5, 1, 3, 25), epoch(6, 2, 2, 75))
    }

    private fun buildSeries30mReplies(cmdId: Int, dayOffset: Int, samples: List<Int>): List<ByteArray> {
        if (dayOffset > 0) {
            return listOf(Packet16.buildFrame(cmdId, byteArrayOf(0xFF.toByte())))
        }
        val p0 = Packet16.buildFrame(cmdId, byteArrayOf(0x00, 0x02, 30))
        val p1Payload = ByteArray(14).apply {
            this[0] = 0x01
            this[1] = dayOffset.toByte()
            samples.take(12).forEachIndexed { idx, v -> this[2 + idx] = v.toByte() }
        }
        return listOf(p0, Packet16.buildFrame(cmdId, p1Payload))
    }

    private fun handleHrConfig(payload: ByteArray): ByteArray {
        if ((payload[0].toInt() and 0xFF) == 0x02) {
            hrEnabled = (payload[1].toInt() and 0xFF) == 0x01
            hrIntervalMin = payload[2].toInt() and 0xFF
            hrMinSupportedInterval = (payload[3].toInt() and 0xFF).let { if (it == 0) 5 else it }
            hrLowThreshold = payload[4].toInt() and 0xFF
            hrHighThreshold = payload[5].toInt() and 0xFF
            hrWarningSwitch = payload[6].toInt() and 0xFF
        }
        return Packet16.buildFrame(
            BleConstants.CMD_HR_CONFIG,
            byteArrayOf(
                0x01,
                if (hrEnabled) 0x01 else 0x02,
                hrIntervalMin.toByte(),
                hrMinSupportedInterval.toByte(),
                hrLowThreshold.toByte(),
                hrHighThreshold.toByte(),
                hrWarningSwitch.toByte()
            )
        )
    }

    private fun handleSpo2Config(payload: ByteArray): ByteArray {
        if ((payload[0].toInt() and 0xFF) == 0x02) {
            spo2Enabled = (payload[1].toInt() and 0xFF) == 0x01
        }
        return Packet16.buildFrame(
            BleConstants.CMD_SPO2_CONFIG,
            byteArrayOf(0x01, if (spo2Enabled) 0x01 else 0x00)
        )
    }

    private fun handleStressConfig(payload: ByteArray): ByteArray {
        if ((payload[0].toInt() and 0xFF) == 0x02) {
            stressEnabled = (payload[1].toInt() and 0xFF) == 0x01
        }
        return Packet16.buildFrame(
            BleConstants.CMD_STRESS_CONFIG,
            byteArrayOf(0x01, if (stressEnabled) 0x01 else 0x00)
        )
    }

    private fun handleHrvConfig(payload: ByteArray): ByteArray {
        if ((payload[0].toInt() and 0xFF) == 0x02) {
            hrvEnabled = (payload[1].toInt() and 0xFF) == 0x01
        }
        return Packet16.buildFrame(
            BleConstants.CMD_HRV_CONFIG,
            byteArrayOf(0x01, if (hrvEnabled) 0x01 else 0x00, 0x00, 30)
        )
    }

    private fun buildLiveStartReplies(payload: ByteArray): List<ByteArray> {
        val typeCode = payload[0].toInt() and 0xFF
        val sampleVal = when (typeCode) {
            1 -> 74
            3 -> 98
            8 -> 31
            10 -> 64
            else -> 70
        }
        val out = ArrayList<ByteArray>()
        if (liveNotWornFirst) {
            out += Packet16.buildFrame(BleConstants.CMD_LIVE_START, byteArrayOf(typeCode.toByte(), 2, 0))
        }
        repeat(liveReadingCount) { idx ->
            out += Packet16.buildFrame(
                BleConstants.CMD_LIVE_START,
                byteArrayOf(typeCode.toByte(), 0, (sampleVal + idx).toByte(), 118, 76)
            )
        }
        return out
    }

    private fun buildSleepBigDataPayload(): ByteArray {
        if (useLegacySleep) return ByteArray(0)
        // Count = 1, dayOffset = 0, dataLen = 10, start = 150, end = 420 (07:00), deep[3]=90m, light[2]=120m, rem[4]=60m
        return byteArrayOf(
            1,
            0,
            10,
            150.toByte(),
            0,
            (420 and 0xFF).toByte(),
            (420 ushr 8).toByte(),
            3,
            90,
            2,
            120,
            4,
            60
        )
    }

    private fun buildNapBigDataPayload(): ByteArray = byteArrayOf(
        1,
        0,
        6,
        (800 and 0xFF).toByte(),
        (800 ushr 8).toByte(),
        (830 and 0xFF).toByte(),
        (830 ushr 8).toByte(),
        5,
        30
    )

    private fun buildHourlySpo2Payload(): ByteArray = ByteArray(49).apply {
        this[0] = 0
        this[1 + 8 * 2] = 99
        this[2 + 8 * 2] = 96
    }

    private fun buildManualSpo2Payload(): ByteArray = byteArrayOf(
        0,
        (615 and 0xFF).toByte(),
        (615 ushr 8).toByte(),
        98
    )

    private fun buildManualHrPayload(): ByteArray = byteArrayOf(
        0,
        (540 and 0xFF).toByte(),
        (540 ushr 8).toByte(),
        78
    )

    private fun buildWorkoutControlReplies(payload14: ByteArray): List<ByteArray> {
        val action = payload14[0].toInt() and 0xFF
        val sportType = payload14[1].toInt() and 0xFF
        val ack = Packet16.buildFrame(
            BleConstants.CMD_WORKOUT_CONTROL,
            byteArrayOf(action.toByte(), sportType.toByte())
        )
        val replies = mutableListOf(ack)
        when (action) {
            1 -> {
                if (workoutRejectNextStart) {
                    workoutRejectNextStart = false
                    replies += buildWorkoutTelemetryFrame(
                        sportType = sportType,
                        status = 3,
                        durationSec = 0,
                        hrBpm = 0,
                        steps = 0,
                        distanceM = 0,
                        caloriesCal = 0
                    )
                } else {
                    for (i in 0 until workoutTelemetryCount) {
                        val hr = workoutHrSequence.getOrElse(i) { workoutHrSequence.lastOrNull() ?: 135 }
                        replies += buildWorkoutTelemetryFrame(
                            sportType = sportType,
                            status = 1,
                            durationSec = (i + 1) * 5,
                            hrBpm = hr,
                            steps = (i + 1) * 12,
                            distanceM = (i + 1) * 10,
                            caloriesCal = (i + 1) * 1500
                        )
                    }
                }
            }
            2 -> replies += buildWorkoutTelemetryFrame(
                sportType = sportType,
                status = 2,
                durationSec = 15,
                hrBpm = 122,
                steps = 36,
                distanceM = 30,
                caloriesCal = 4500
            )
            3 -> {
                replies += buildWorkoutTelemetryFrame(
                    sportType = sportType,
                    status = 5,
                    durationSec = 16,
                    hrBpm = 125,
                    steps = 38,
                    distanceM = 32,
                    caloriesCal = 4800
                )
                replies += buildWorkoutTelemetryFrame(
                    sportType = sportType,
                    status = 1,
                    durationSec = 20,
                    hrBpm = 132,
                    steps = 48,
                    distanceM = 40,
                    caloriesCal = 6000
                )
            }
            4 -> replies += buildWorkoutTelemetryFrame(
                sportType = sportType,
                status = 3,
                durationSec = 25,
                hrBpm = 118,
                steps = 52,
                distanceM = 44,
                caloriesCal = 6500
            )
        }
        return replies
    }

    private fun buildWorkoutTelemetryFrame(
        sportType: Int,
        status: Int,
        durationSec: Int,
        hrBpm: Int,
        steps: Int,
        distanceM: Int,
        caloriesCal: Int
    ): ByteArray {
        val p = ByteArray(14)
        p[0] = (sportType and 0xFF).toByte()
        p[1] = (status and 0xFF).toByte()
        p[2] = ((durationSec ushr 8) and 0xFF).toByte()
        p[3] = (durationSec and 0xFF).toByte()
        p[4] = (hrBpm and 0xFF).toByte()
        p[5] = ((steps ushr 16) and 0xFF).toByte()
        p[6] = ((steps ushr 8) and 0xFF).toByte()
        p[7] = (steps and 0xFF).toByte()
        p[8] = ((distanceM ushr 16) and 0xFF).toByte()
        p[9] = ((distanceM ushr 8) and 0xFF).toByte()
        p[10] = (distanceM and 0xFF).toByte()
        p[11] = ((caloriesCal ushr 16) and 0xFF).toByte()
        p[12] = ((caloriesCal ushr 8) and 0xFF).toByte()
        p[13] = (caloriesCal and 0xFF).toByte()
        return Packet16.buildFrame(BleConstants.CMD_WORKOUT_TELEMETRY, p)
    }
}
