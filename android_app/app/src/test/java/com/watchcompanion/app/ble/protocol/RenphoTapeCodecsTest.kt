package com.watchcompanion.app.ble.protocol

import com.watchcompanion.app.ble.tape.FakeTapeSimulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenphoTapeCodecsTest {
    private val sim = FakeTapeSimulator()

    @Test
    fun `led jump command builds single-bit 0x93 for standard parts and null for custom`() {
        val waistCmd = RenphoTapeCodecs.buildLedJumpCommand(TapeBodyPart.WAIST)
        assertNotNull(waistCmd)
        val parsed = RenphoTapeCodecs.parseFrame(waistCmd!!)
        assertNotNull(parsed)
        assertEquals(RenphoTapeCodecs.CMD_SET_MODE_PARTS, parsed!!.cmd)
        // waist = code 6 -> 1 << 5 = 0x000020
        assertEquals(byteArrayOf(0x01, 0x00, 0x00, 0x20).toList(), parsed.payload.toList())

        assertNull(RenphoTapeCodecs.buildLedJumpCommand(TapeBodyPart.CUSTOM_1))
        assertNull(RenphoTapeCodecs.buildLedJumpCommand(TapeBodyPart.CUSTOM_6))
    }

    @Test
    fun `debouncer fires once per 5-frame save burst and ignores stale save-all value`() {
        val debouncer = TapeLiveDebouncer()
        val burst = sim.saveBurst(82.45, TapeBodyPart.WAIST, burstCount = 5)
        val triggers = burst.mapNotNull { bytes ->
            val frame = RenphoTapeCodecs.parseFrame(bytes)!!
            debouncer.onLiveFrame(RenphoTapeCodecs.decodeLiveMeasurement(frame.payload)!!)
        }
        assertEquals(1, triggers.size)
        val save = triggers.single() as TapeLiveDebouncer.ActionTrigger.SavePart
        assertEquals(TapeBodyPart.WAIST, save.part)
        assertEquals(82.45, save.valueCm, 0.001)

        val saveAllBurst = sim.saveAllBurst(99.99, TapeBodyPart.HIP, burstCount = 5)
        val saveAllTriggers = saveAllBurst.mapNotNull { bytes ->
            val frame = RenphoTapeCodecs.parseFrame(bytes)!!
            debouncer.onLiveFrame(RenphoTapeCodecs.decodeLiveMeasurement(frame.payload)!!)
        }
        assertEquals(1, saveAllTriggers.size)
        assertTrue(saveAllTriggers.single() is TapeLiveDebouncer.ActionTrigger.SaveAllSession)
    }

    @Test
    fun `decodes golden synthetic 0x96 page 3 vector from renpho_ry002_spec`() {
        // 55 aa 96 00 0e 03 01 00 00 00 3c 0e 10 11 94 0c 80 0c 80 be
        val hex = "55aa96000e03010000003c0e1011940c800c80be"
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val frame = RenphoTapeCodecs.parseFrame(bytes)
        assertNotNull(frame)
        assertEquals(RenphoTapeCodecs.CMD_OFFLINE_RECORD, frame!!.cmd)

        val page = RenphoTapeCodecs.decodeOfflineRecordPage(frame.payload)
        assertNotNull(page)
        assertEquals(3, page!!.page)
        assertEquals(1, page.recIndex)
        assertEquals(60L, page.elapsedSecondsAgo)
        assertEquals(36.00, page.partsCm.getValue("neck"), 0.001)
        assertEquals(45.00, page.partsCm.getValue("shoulder"), 0.001)
        assertEquals(32.00, page.partsCm.getValue("right_arm"), 0.001)
        assertEquals(32.00, page.partsCm.getValue("left_arm"), 0.001)
    }

    @Test
    fun `decodes switch=1 sleep frame and 0x10 part switch`() {
        val sleepBytes = sim.liveFrame(0.0, TapeBodyPart.CHEST, isSleeping = true)
        val live = RenphoTapeCodecs.decodeLiveMeasurement(
            RenphoTapeCodecs.parseFrame(sleepBytes)!!.payload
        )!!
        assertTrue(live.isSleeping)

        val swBytes = sim.switchPartFrame(TapeBodyPart.LEFT_THIGH)
        val switched = RenphoTapeCodecs.decodeSwitchPart(
            RenphoTapeCodecs.parseFrame(swBytes)!!.payload
        )
        assertEquals(TapeBodyPart.LEFT_THIGH, switched)
    }
}
