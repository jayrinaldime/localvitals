package com.watchcompanion.app.ble.protocol

import java.io.ByteArrayOutputStream

data class BigDataPacket(val cmdId: Int, val payload: ByteArray, val rawFrame: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BigDataPacket) return false
        return cmdId == other.cmdId &&
            payload.contentEquals(other.payload) &&
            rawFrame.contentEquals(other.rawFrame)
    }

    override fun hashCode(): Int {
        var result = cmdId
        result = 31 * result + payload.contentHashCode()
        result = 31 * result + rawFrame.contentHashCode()
        return result
    }
}

/**
 * BigData `0xBC` framing, CRC-16/MODBUS (`0xFFFF` for empty payload), and MTU chunking.
 * Mirrors `core/src/core/ble/framer.py`.
 */
object BigDataCodec {
    private const val HEADER_SIZE = 6
    private const val MIN_CHUNK_LEN = 20
    private const val DEFAULT_MTU = 23
    private const val ATT_OVERHEAD = 3
    private const val CRC_INIT = 0xFFFF
    private const val CRC_POLY = 0xA001

    fun crc16Modbus(data: ByteArray): Int {
        if (data.isEmpty()) return CRC_INIT
        var crc = CRC_INIT
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 1) != 0) {
                    (crc ushr 1) xor CRC_POLY
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }

    fun buildFrame(cmdId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val len = payload.size
        val crc = crc16Modbus(payload)
        val out = ByteArray(HEADER_SIZE + len)
        out[0] = BleConstants.BIGDATA_HEADER.toByte()
        out[1] = (cmdId and 0xFF).toByte()
        out[2] = (len and 0xFF).toByte()
        out[3] = ((len ushr 8) and 0xFF).toByte()
        out[4] = (crc and 0xFF).toByte()
        out[5] = ((crc ushr 8) and 0xFF).toByte()
        payload.copyInto(out, destinationOffset = HEADER_SIZE)
        return out
    }

    fun chunkBytes(data: ByteArray, mtuSize: Int = DEFAULT_MTU): List<ByteArray> {
        val chunkLen = maxOf(MIN_CHUNK_LEN, mtuSize - ATT_OVERHEAD)
        if (data.isEmpty()) return emptyList()
        val chunks = ArrayList<ByteArray>((data.size + chunkLen - 1) / chunkLen)
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + chunkLen, data.size)
            chunks += data.copyOfRange(offset, end)
            offset = end
        }
        return chunks
    }
}

/**
 * Stateful reassembler for chunked `0xBC` BigData BLE notifications.
 */
class BigDataReassembler(private val expectedCmd: Int? = null) {
    private val buffer = ByteArrayOutputStream()
    private var expectedTotalBytes: Int? = null

    fun reset() {
        buffer.reset()
        expectedTotalBytes = null
    }

    fun feed(chunk: ByteArray): BigDataPacket? {
        val isInvalidStart = buffer.size() == 0 &&
            (chunk.firstOrNull()?.toInt()?.and(0xFF) != BleConstants.BIGDATA_HEADER)
        if (chunk.isEmpty() || isInvalidStart) return null

        buffer.write(chunk)
        val bytes = buffer.toByteArray()
        val targetLen = resolveTargetLength(bytes) ?: return null
        if (bytes.size < targetLen) return null

        return finalizePacket(bytes, targetLen)
    }

    private fun resolveTargetLength(bytes: ByteArray): Int? {
        if (expectedTotalBytes != null) return expectedTotalBytes
        if (bytes.size < HEADER_SIZE) return null

        val rxCmd = bytes.u8(1)
        if (expectedCmd != null && rxCmd != (expectedCmd and 0xFF)) {
            reset()
            return null
        }
        val payloadLen = bytes.u16Le(2)
        val resolved = HEADER_SIZE + payloadLen
        expectedTotalBytes = resolved
        return resolved
    }

    private fun finalizePacket(bytes: ByteArray, targetLen: Int): BigDataPacket {
        val raw = bytes.copyOfRange(0, targetLen)
        val rxCmd = raw.u8(1)
        val rxCrc = raw.u16Le(4)
        val payload = raw.copyOfRange(HEADER_SIZE, targetLen)
        val calcCrc = BigDataCodec.crc16Modbus(payload)
        reset()
        if (rxCrc != calcCrc) {
            throw ProtocolFrameException(
                "BigData 0x%02X CRC-16 mismatch: got 0x%04X, expected 0x%04X".format(
                    rxCmd,
                    rxCrc,
                    calcCrc
                )
            )
        }
        return BigDataPacket(cmdId = rxCmd, payload = payload, rawFrame = raw)
    }

    private companion object {
        const val HEADER_SIZE = 6
    }
}
