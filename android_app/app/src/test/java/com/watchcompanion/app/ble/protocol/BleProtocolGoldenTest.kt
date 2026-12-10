package com.watchcompanion.app.ble.protocol

import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BleProtocolGoldenTest {
    @Test
    fun `ble protocol package has zero android imports`() {
        val protocolDir = listOf(
            File("src/main/java/com/watchcompanion/app/ble/protocol"),
            File("app/src/main/java/com/watchcompanion/app/ble/protocol")
        ).first { it.isDirectory }
        val ktFiles = protocolDir.listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue(ktFiles.isNotEmpty(), "Expected Kotlin files under ble/protocol/")
        for (file in ktFiles) {
            val content = file.readText()
            assertFalse(
                content.contains("import android."),
                "File ${file.name} must not import android.*"
            )
        }
    }

    @Test
    fun `16-byte known hex vectors match core tests and bluetooth spec`() {
        assertArrayEquals(
            "03000000000000000000000000000003".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_BATTERY)
        )
        assertArrayEquals(
            "5055aa0000000000000000000000004f".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_FIND_DEVICE, BleConstants.FIND_DEVICE_PAYLOAD)
        )
        assertArrayEquals(
            "3c00000000000000000000000000003c".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_CAPS_EXT)
        )
        assertArrayEquals(
            "48000000000000000000000000000048".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_TODAY_TOTALS)
        )
        assertArrayEquals(
            "43000f005f01000000000000000000b2".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_STEP_DETAILS, ActivityCodec.buildStepDetailsPayload(0))
        )
        assertArrayEquals(
            "37000000000000000000000000000037".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_STRESS_HISTORY, Series30mCollector.buildHistoryPayload(0))
        )
        assertArrayEquals(
            "39000000000000000000000000000039".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_HRV_HISTORY, Series30mCollector.buildHistoryPayload(0))
        )
        assertArrayEquals(
            "6901000000000000000000000000006a".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_LIVE_START, LiveMeasurementCodec.buildStartPayload(LiveMetricType.HR))
        )
        assertArrayEquals(
            "6a01000000000000000000000000006b".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_LIVE_STOP, LiveMeasurementCodec.buildStopPayload(LiveMetricType.HR))
        )
        assertArrayEquals(
            "69032500000000000000000000000091".hexToByteArray(),
            Packet16.buildFrame(
                BleConstants.CMD_LIVE_START,
                LiveMeasurementCodec.buildStartPayload(LiveMetricType.SPO2)
            )
        )
        assertArrayEquals(
            "6a03000000000000000000000000006d".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_LIVE_STOP, LiveMeasurementCodec.buildStopPayload(LiveMetricType.SPO2))
        )
        assertArrayEquals(
            "69082500000000000000000000000096".hexToByteArray(),
            Packet16.buildFrame(
                BleConstants.CMD_LIVE_START,
                LiveMeasurementCodec.buildStartPayload(LiveMetricType.STRESS)
            )
        )
        assertArrayEquals(
            "690a2500000000000000000000000098".hexToByteArray(),
            Packet16.buildFrame(BleConstants.CMD_LIVE_START, LiveMeasurementCodec.buildStartPayload(LiveMetricType.HRV))
        )
        assertTrue(
            Packet16.verifyChecksum(Packet16.buildFrame(BleConstants.CMD_FIND_DEVICE, BleConstants.FIND_DEVICE_PAYLOAD))
        )
    }

    @Test
    fun `16-byte corrupt checksum and error bit 0x80 are handled`() {
        val pkt = Packet16.buildFrame(BleConstants.CMD_BATTERY)
        pkt[15] = (pkt[15].toInt() xor 0x01).toByte()
        assertFalse(Packet16.verifyChecksum(pkt))
        assertThrows(ProtocolFrameException::class.java) {
            Packet16.parseFrame(pkt)
        }

        val errPkt = Packet16.buildFrame(BleConstants.CMD_BATTERY or 0x80)
        val parsed = Packet16.parseFrame(errPkt)
        assertEquals(BleConstants.CMD_BATTERY, parsed.cmdId)
        assertTrue(parsed.isError)
    }

    @Test
    fun `bigdata known hex vectors chunking and crc validation`() {
        assertArrayEquals(
            "bc2702008180ff01".hexToByteArray(),
            BigDataCodec.buildFrame(BleConstants.BD_SLEEP, SleepCodec.buildSleepBigDataPayload(allDays = true))
        )
        assertArrayEquals(
            "bc2a0100bf4000".hexToByteArray(),
            BigDataCodec.buildFrame(BleConstants.BD_HOURLY_SPO2, Spo2Codec.buildBigDataQueryPayload(allDays = false))
        )
        assertArrayEquals(
            "bc490100ff00ff".hexToByteArray(),
            BigDataCodec.buildFrame(BleConstants.BD_MANUAL_SPO2, Spo2Codec.buildBigDataQueryPayload(allDays = true))
        )
        assertEquals(0xFFFF, BigDataCodec.crc16Modbus(ByteArray(0)))

        val payload = ByteArray(64) { it.toByte() }
        val frame = BigDataCodec.buildFrame(BleConstants.BD_HOURLY_SPO2, payload)
        val chunks = BigDataCodec.chunkBytes(frame, mtuSize = 23)
        assertTrue(chunks.size > 1)

        val reassembler = BigDataReassembler(expectedCmd = BleConstants.BD_HOURLY_SPO2)
        var result: BigDataPacket? = null
        for (chunk in chunks) {
            result = reassembler.feed(chunk)
        }
        assertNotNull(result)
        assertEquals(BleConstants.BD_HOURLY_SPO2, result!!.cmdId)
        assertArrayEquals(payload, result.payload)

        // Mismatched command resets reassembler
        val mismatchReassembler = BigDataReassembler(expectedCmd = BleConstants.BD_SLEEP)
        assertNull(mismatchReassembler.feed(chunks.first()))

        // Corrupt CRC raises ProtocolFrameError
        val badFrame = BigDataCodec.buildFrame(BleConstants.BD_SLEEP, byteArrayOf(0xFF.toByte(), 0x01))
        badFrame[badFrame.lastIndex] = (badFrame[badFrame.lastIndex].toInt() xor 0xFF).toByte()
        assertThrows(ProtocolFrameException::class.java) {
            BigDataReassembler(expectedCmd = BleConstants.BD_SLEEP).feed(badFrame)
        }
    }

    @Test
    fun `set time 0x01 and capability bitmasks 0x01 and 0x3c match core tests`() {
        val dt = ZonedDateTime.of(2026, 11, 28, 9, 30, 15, 0, ZoneOffset.ofHours(9))
        val setTimePayload = SystemCodecs.buildSetTimePayload(dt, langId = 1)
        assertArrayEquals(
            byteArrayOf(0x26, 0x11, 0x28, 0x09, 0x30, 0x15, 0x01, 19),
            setTimePayload
        )

        val resp01 = "01000001120000000001002000003065".hexToByteArray()
        val resp3c = "3c00400020000000000000000000009c".hexToByteArray()

        val pCaps = SystemCodecs.parsePrimaryCaps(Packet16.parseFrame(resp01).payload14)
        assertTrue(pCaps.heartRate)
        assertTrue(pCaps.sleep)
        assertTrue(pCaps.spo2)
        assertFalse(pCaps.bloodPressure)
        assertTrue(pCaps.newSleep0x27)
        assertTrue(pCaps.appMeasure0x69)
        assertTrue(pCaps.stress)
        assertTrue(pCaps.hrv)
        assertEquals(0, pCaps.screenWidth)
        assertEquals(0, pCaps.screenHeight)

        val eCaps = SystemCodecs.parseExtendedCaps(Packet16.parseFrame(resp3c).payload14)
        assertTrue(eCaps.screenless)
        assertTrue(eCaps.notifications)
        assertFalse(eCaps.alarm)
        assertFalse(eCaps.ecg)
    }

    @Test
    fun `battery and sensor configs parse and encode 0x02 OFF byte`() {
        val respBat = "03630100000000000000000000000067".hexToByteArray()
        val bat = SystemCodecs.parseBatteryResponse(MAC, Packet16.parseFrame(respBat).payload14, 1_700_000_000L)
        assertEquals(99, bat.levelPct)
        assertTrue(bat.isCharging)

        val respHr = "1601010a050000000000000000000027".hexToByteArray()
        val hrCfg = SensorConfigCodecs.parseHrConfig(Packet16.parseFrame(respHr).payload14)
        assertTrue(hrCfg.enabled)
        assertEquals(10, hrCfg.intervalMin)

        val writePayload = SensorConfigCodecs.buildHrConfigWrite(
            HrSensorConfig(enabled = false, intervalMin = 10, highHrThreshold = 160, warningSwitch = 2)
        )
        assertEquals(0x02, writePayload[0].toInt() and 0xFF)
        assertEquals(0x02, writePayload[1].toInt() and 0xFF) // OFF must be 0x02, not 0x00

        val spo2Resp = "2c01010000000000000000000000002e".hexToByteArray()
        val stressResp = "36010100000000000000000000000038".hexToByteArray()
        val hrvResp = "3801010000000000000000000000003a".hexToByteArray()
        assertTrue(SensorConfigCodecs.parseSpo2Config(Packet16.parseFrame(spo2Resp).payload14).enabled)
        assertTrue(SensorConfigCodecs.parseStressConfig(Packet16.parseFrame(stressResp).payload14).enabled)
        assertTrue(SensorConfigCodecs.parseHrvConfig(Packet16.parseFrame(hrvResp).payload14).enabled)
    }

    @Test
    fun `activity 0x48 and 0x43 and hr 0x15 match core tests`() {
        val p48 = ByteArray(14).apply {
            // 1234 steps, 100 running, 560 cal, 950 m, 25 min active
            this[1] = 0x04
            this[2] = 0xD2.toByte()
            this[5] = 100
            this[7] = 0x02
            this[8] = 0x30
            this[10] = 0x03
            this[11] = 0xB6.toByte()
            this[13] = 25
        }
        val daily = ActivityCodec.parseTodayTotals(MAC, p48, LocalDate.of(2026, 11, 28), 1_700_000_000L)
        assertEquals(1234, daily.totalSteps)
        assertEquals(100, daily.runningSteps)
        assertEquals(560, daily.calories)
        assertEquals(950, daily.distanceM)
        assertEquals(1500, daily.activeSeconds)

        val stepCol = StepDetailsCollector(MAC, tzOffsetMin = 540)
        val header = ByteArray(14).apply {
            this[0] = 0xF0.toByte()
            this[2] = 0x01
        }
        assertTrue(stepCol.feed(header))
        val slotPkt = ByteArray(14).apply {
            this[0] = BcdCodec.toBcd(26).toByte()
            this[1] = BcdCodec.toBcd(11).toByte()
            this[2] = BcdCodec.toBcd(28).toByte()
            this[3] = 32
            this[4] = 0
            this[5] = 1
            // cal = 12, steps = 450, dist = 320
            this[6] = 12
            this[8] = 0xC2.toByte()
            this[9] = 0x01
            this[10] = 0x40
            this[11] = 0x01
        }
        assertFalse(stepCol.feed(slotPkt))
        val stepResult = stepCol.result()
        assertEquals(1, stepResult.records.size)
        assertEquals(450, stepResult.records[0].steps)
        assertEquals(120, stepResult.records[0].calories)
        assertEquals(320, stepResult.records[0].distanceM)

        val hrDate = LocalDate.of(2026, 11, 28)
        assertArrayEquals(
            u32LeBytes(WatchTimestamps.localMidnightQueryTs(hrDate, 540)),
            HeartRateCodec.buildHrHistoryPayload(hrDate, 540)
        )
        val hrCol = HeartRate5mCollector(MAC, hrDate, dayOffset = 1, tzOffsetMin = 540)
        assertTrue(
            hrCol.feed(
                ByteArray(14).apply {
                    this[0] = 0x00
                    this[1] = 3
                    this[2] = 5
                }
            )
        )
        assertTrue(hrCol.feed(byteArrayOf(0x01, 0, 0, 0, 0, 62, 64, 0, 70, 72, 0, 0, 0, 0)))
        assertFalse(
            hrCol.feed(
                ByteArray(14).apply {
                    this[0] = 0x02
                    this[1] = 75
                }
            )
        )
        val hrResult = hrCol.finalizeResult()
        assertEquals(22, hrResult.fetchedRaw)
        assertEquals(17, hrResult.skippedInvalid)
        assertEquals(listOf(62, 64, 70, 72, 75), hrResult.records.map { it.bpm })
    }

    @Test
    fun `sleep 0x27 midnight crossing legacy 0x44 spo2 0x2a 0x49 stress 0x37 and hrv 0x39`() {
        // Midnight crossing sleep: endMin = 420 (07:00 on 2026-11-28), totalMin = 480 (8h -> starts 23:00 on 2026-11-27)
        // Raw wire codes (e8/H1.java): 3=deep (120m), 2=light (240m), 4=rem (90m), 5=awake (30m)
        val block = byteArrayOf(0, 12) +
            u16LeBytes(1380) +
            u16LeBytes(420) +
            byteArrayOf(3, 120.toByte(), 2, 240.toByte(), 4, 90, 5, 30)
        val sleepPayload = byteArrayOf(1) + block
        val sleepRes = SleepCodec.parseSleepBigData(MAC, sleepPayload, LocalDate.of(2026, 11, 28), 540)
        assertEquals(1, sleepRes.fetchedRaw)
        assertEquals(0, sleepRes.skippedInvalid)
        val s = sleepRes.records.single()
        assertEquals(480, s.totalMin)
        assertEquals(120, s.deepMin)
        assertEquals(240, s.lightMin)
        assertEquals(90, s.remMin)
        assertEquals(30, s.awakeMin)
        assertEquals(LocalDate.of(2026, 11, 27), WatchTimestamps.localDateFromEpochSeconds(s.startTsUtc, 540))
        assertEquals(LocalDate.of(2026, 11, 28), WatchTimestamps.localDateFromEpochSeconds(s.endTsUtc, 540))
        assertEquals(64, s.segmentsSha256.length)

        // Legacy 0x44 sleep: 3 x 15-min epochs (45m > 30m threshold)
        val legacyCol = LegacySleepCollector(MAC, 540)
        assertTrue(legacyCol.feed(ByteArray(14).apply { this[0] = 0xF0.toByte() }))
        assertTrue(legacyCol.feed(legacySleepPkt(slot = 8, pktIdx = 0, total = 3, type = 1, dur = 15, motion = 20)))
        assertTrue(legacyCol.feed(legacySleepPkt(slot = 9, pktIdx = 1, total = 3, type = 3, dur = 15, motion = 25)))
        assertFalse(legacyCol.feed(legacySleepPkt(slot = 10, pktIdx = 2, total = 3, type = 2, dur = 15, motion = 80)))
        val legacyRes = legacyCol.finalizeResult()
        assertEquals(1, legacyRes.records.size)
        assertEquals("legacy_0x44", legacyRes.records[0].protocolVersion)
        assertEquals(30, legacyRes.records[0].deepMin)
        assertEquals(15, legacyRes.records[0].lightMin)

        // Hourly SpO2 0x2A: hour 8 -> max=99, min=96; plus swapped/out-of-range hour 9 skipped if invalid
        val spo2Rec = ByteArray(49).apply {
            this[0] = 0
            this[1 + 8 * 2] = 96 // intentionally swapped to test lo/hi normalization
            this[2 + 8 * 2] = 99
            this[1 + 9 * 2] = 50 // invalid < 70
            this[2 + 9 * 2] = 55
        }
        val spo2Res = Spo2Codec.parseHourlySpo2(MAC, spo2Rec, LocalDate.of(2026, 11, 28), 540)
        assertEquals(1, spo2Res.records.size)
        assertEquals(8, spo2Res.records[0].hourIndex)
        assertEquals(96, spo2Res.records[0].minSpo2)
        assertEquals(99, spo2Res.records[0].maxSpo2)

        // Manual SpO2 0x49
        val mPayload = byteArrayOf(0) + u16LeBytes(615) + byteArrayOf(98)
        val mRes = Spo2Codec.parseManualSpo2(MAC, mPayload, LocalDate.of(2026, 11, 28), 540)
        assertEquals(1, mRes.records.size)
        assertEquals(98.0, mRes.records[0].value)

        // Stress 0x37 & HRV 0x39
        val col2 = Series30mCollector(0)
        assertTrue(
            col2.feed(
                ByteArray(14).apply {
                    this[0] = 0x00
                    this[1] = 3
                    this[2] = 30
                }
            )
        )
        assertTrue(
            col2.feed(
                ByteArray(14).apply {
                    this[0] = 0x01
                    this[1] = 0
                    this[2] = 25
                    this[3] = 35
                    this[5] = 55
                }
            )
        )
        assertFalse(
            col2.feed(
                ByteArray(14).apply {
                    this[0] = 0x02
                    this[1] = 42
                }
            )
        )
        val stRows = col2.toStressRecords(MAC, LocalDate.of(2026, 11, 28), 540)
        assertEquals(listOf(25, 35, 55, 42), stRows.records.map { it.stressValue })
        val hrvRows = col2.toHrvRecords(MAC, LocalDate.of(2026, 11, 28), 540)
        assertEquals(listOf(25, 35, 55, 42), hrvRows.records.map { it.hrvMs })
    }

    @Test
    fun `live measurement push 0x73 and notification 0x72 match core tests`() {
        val livePkt = Packet16.buildFrame(BleConstants.CMD_LIVE_START, byteArrayOf(1, 0, 72, 118, 76))
        val frame = LiveMeasurementCodec.parseLivePacket(livePkt)
        assertNotNull(frame)
        assertEquals(72, frame!!.value)
        assertFalse(frame.isStop)
        assertEquals(LiveErrorStatus.OK, frame.errorStatus)

        val nwFrame = LiveMeasurementCodec.parseLivePacket(
            Packet16.buildFrame(BleConstants.CMD_LIVE_START, byteArrayOf(1, 2, 0))
        )
        assertEquals(LiveErrorStatus.NOT_WORN, nwFrame!!.errorStatus)

        val errFrame = LiveMeasurementCodec.parseLivePacket(
            Packet16.buildFrame(BleConstants.CMD_LIVE_START, byteArrayOf(1, 1, 0))
        )
        assertEquals(LiveErrorStatus.DEVICE_ERROR, errFrame!!.errorStatus)

        val pushPkt = Packet16.buildFrame(BleConstants.CMD_PUSH_73, byteArrayOf(0x31, 175.toByte()))
        val ev = PushPacketCodec.parsePushPacket(pushPkt)
        assertEquals("high_hr_alert", ev.eventName)
        assertEquals(175, ev.highHrBpm)

        val notifyShort = SystemCodecs.buildNotificationPayloads("Door open")
        assertEquals(1, notifyShort.size)
        assertEquals(BleConstants.DEFAULT_NOTIFY_TYPE, notifyShort[0].u8(0))
        assertEquals(1, notifyShort[0].u8(1))
        assertEquals(0, notifyShort[0].u8(2))
        assertEquals("Door open", notifyShort[0].copyOfRange(3, notifyShort[0].size).toString(Charsets.UTF_8))

        val notifyLong = SystemCodecs.buildNotificationPayloads("X".repeat(100))
        assertEquals(4, notifyLong.size)
        notifyLong.forEachIndexed { idx, bytes ->
            assertEquals(4, bytes.u8(1))
            assertEquals(idx, bytes.u8(2))
            assertEquals(11, bytes.size - 3)
        }
    }

    @Test
    fun `workout 0x77 control and 0x78 big-endian telemetry match core golden vectors`() {
        val startRunning = WorkoutControlCommand.buildFrame(WorkoutAction.START, WorkoutSportType.RUNNING)
        assertEquals("7701070000000000000000000000007f", startRunning.toHexString())

        val pauseWorkout = WorkoutControlCommand.buildFrame(WorkoutAction.PAUSE, WorkoutSportType.WORKOUT)
        assertEquals("77020a00000000000000000000000083", pauseWorkout.toHexString())

        val resumeWorkout = WorkoutControlCommand.buildFrame(WorkoutAction.RESUME, WorkoutSportType.WORKOUT)
        assertEquals("77030a00000000000000000000000084", resumeWorkout.toHexString())

        val stopWorkout = WorkoutControlCommand.buildFrame(WorkoutAction.STOP, WorkoutSportType.WORKOUT)
        assertEquals("77040a00000000000000000000000085", stopWorkout.toHexString())

        val payload14 = byteArrayOf(
            WorkoutSportType.RUNNING.toByte(),
            WorkoutTelemetryStatus.RUNNING.code.toByte(),
            0x07,
            0x35,
            148.toByte(),
            0x00,
            0x10,
            0x72,
            0x00,
            0x0C,
            0x4E,
            0x03,
            0x49,
            0x68
        )
        val frame78 = Packet16.buildFrame(BleConstants.CMD_WORKOUT_TELEMETRY, payload14)
        val parsed = LiveWorkoutTelemetryParser.parseFrame(frame78)
        assertNotNull(parsed)
        assertEquals(WorkoutSportType.RUNNING, parsed!!.sportType)
        assertEquals(WorkoutTelemetryStatus.RUNNING, parsed.status)
        assertEquals(1845, parsed.durationSec)
        assertEquals(148, parsed.heartRateBpm)
        assertEquals(4210, parsed.steps)
        assertEquals(3150, parsed.distanceM)
        assertEquals(215400, parsed.caloriesCal)
        assertEquals(215, parsed.caloriesKcal)

        val sim = com.watchcompanion.app.testutil.FakeWatchSimulator()
        val startReplies = sim.handle16bWrite(startRunning)
        assertEquals(4, startReplies.size)
        val telemetry = startReplies.drop(1).mapNotNull { LiveWorkoutTelemetryParser.parseFrame(it) }
        assertEquals(listOf(128, 136, 142), telemetry.map { it.heartRateBpm })
        assertEquals(listOf(5, 10, 15), telemetry.map { it.durationSec })

        val pauseReplies = sim.handle16bWrite(pauseWorkout)
        assertEquals(WorkoutTelemetryStatus.PAUSED, LiveWorkoutTelemetryParser.parseFrame(pauseReplies[1])!!.status)

        val resumeReplies = sim.handle16bWrite(resumeWorkout)
        assertEquals(WorkoutTelemetryStatus.RESUMED, LiveWorkoutTelemetryParser.parseFrame(resumeReplies[1])!!.status)

        val stopReplies = sim.handle16bWrite(stopWorkout)
        assertEquals(WorkoutTelemetryStatus.ENDED, LiveWorkoutTelemetryParser.parseFrame(stopReplies[1])!!.status)
    }

    private fun legacySleepPkt(slot: Int, pktIdx: Int, total: Int, type: Int, dur: Int, motion: Int): ByteArray =
        ByteArray(14).apply {
            this[0] = BcdCodec.toBcd(26).toByte()
            this[1] = BcdCodec.toBcd(11).toByte()
            this[2] = BcdCodec.toBcd(28).toByte()
            this[3] = slot.toByte()
            this[4] = pktIdx.toByte()
            this[5] = total.toByte()
            this[6] = type.toByte()
            this[7] = dur.toByte()
            this[8] = motion.toByte()
        }

    private companion object {
        const val MAC = "AA:BB:CC:DD:EE:FF"
    }
}
