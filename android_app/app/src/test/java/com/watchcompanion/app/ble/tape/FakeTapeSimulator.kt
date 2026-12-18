package com.watchcompanion.app.ble.tape

import com.watchcompanion.app.ble.protocol.RenphoTapeCodecs
import com.watchcompanion.app.ble.protocol.TapeBodyPart

/**
 * Pure-Kotlin synthetic Renpho R-Y002 packet generator for JVM unit & ViewModel tests.
 */
class FakeTapeSimulator {
    fun liveFrame(
        valueCm: Double,
        part: TapeBodyPart,
        action: Int = RenphoTapeCodecs.ACTION_LIVE,
        isSleeping: Boolean = false
    ): ByteArray {
        val raw = (valueCm * 100.0).toInt().coerceIn(0, 65535)
        val payload = byteArrayOf(
            ((raw ushr 8) and 0xFF).toByte(),
            (raw and 0xFF).toByte(),
            0x3B,
            part.code.toByte(),
            action.toByte(),
            0x01,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            (if (isSleeping) 1 else 0).toByte()
        )
        return RenphoTapeCodecs.buildFrame(RenphoTapeCodecs.CMD_LIVE_MEASUREMENT, payload)
    }

    fun saveBurst(valueCm: Double, part: TapeBodyPart, burstCount: Int = 5): List<ByteArray> =
        List(burstCount) { liveFrame(valueCm, part, action = RenphoTapeCodecs.ACTION_SAVE) } +
            liveFrame(valueCm, part, action = RenphoTapeCodecs.ACTION_LIVE)

    fun saveAllBurst(staleValueCm: Double, part: TapeBodyPart, burstCount: Int = 5): List<ByteArray> =
        List(burstCount) {
            liveFrame(staleValueCm, part, action = RenphoTapeCodecs.ACTION_SAVE_ALL)
        } + liveFrame(staleValueCm, part, action = RenphoTapeCodecs.ACTION_LIVE)

    fun switchPartFrame(part: TapeBodyPart): ByteArray = RenphoTapeCodecs.buildFrame(
        RenphoTapeCodecs.CMD_SWITCH_PART,
        byteArrayOf(part.code.toByte())
    )

    fun offlineStatusFrame(hasPending: Boolean, count: Int): ByteArray = RenphoTapeCodecs.buildFrame(
        RenphoTapeCodecs.CMD_OFFLINE_STATUS,
        byteArrayOf((if (hasPending) 1 else 0).toByte(), count.toByte())
    )
}
