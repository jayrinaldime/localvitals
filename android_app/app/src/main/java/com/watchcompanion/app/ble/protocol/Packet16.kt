package com.watchcompanion.app.ble.protocol

class ProtocolFrameException(message: String) : IllegalArgumentException(message)

class WatchCommandException(val cmdId: Int, val rawFrame: ByteArray, message: String) : RuntimeException(message)

data class ParsedFrame16(
    val cmdId: Int,
    val isError: Boolean,
    val payload14: ByteArray,
    val checksum: Int,
    val rawBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedFrame16) return false
        return cmdId == other.cmdId &&
            isError == other.isError &&
            checksum == other.checksum &&
            payload14.contentEquals(other.payload14) &&
            rawBytes.contentEquals(other.rawBytes)
    }

    override fun hashCode(): Int {
        var result = cmdId
        result = 31 * result + isError.hashCode()
        result = 31 * result + payload14.contentHashCode()
        result = 31 * result + checksum
        result = 31 * result + rawBytes.contentHashCode()
        return result
    }
}

/**
 * 16-byte fixed packet framing (`sum(bytes[0..14]) & 0xFF`, error bit `0x80`).
 * Mirrors `core/src/core/ble/framer.py`.
 */
object Packet16 {
    const val FRAME_SIZE: Int = 16
    const val MAX_PAYLOAD_SIZE: Int = 14
    private const val ERROR_FLAG: Int = 0x80
    private const val CMD_MASK: Int = 0x7F

    fun buildFrame(cmdId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        require(payload.size <= MAX_PAYLOAD_SIZE) {
            "16-byte command payload cannot exceed $MAX_PAYLOAD_SIZE bytes (got ${payload.size})"
        }
        val frame = ByteArray(FRAME_SIZE)
        frame[0] = (cmdId and 0xFF).toByte()
        payload.copyInto(frame, destinationOffset = 1)
        frame[FRAME_SIZE - 1] = computeChecksum(frame).toByte()
        return frame
    }

    fun verifyChecksum(bytes: ByteArray): Boolean =
        bytes.size == FRAME_SIZE && computeChecksum(bytes) == (bytes[FRAME_SIZE - 1].toInt() and 0xFF)

    fun parseFrame(bytes: ByteArray): ParsedFrame16 {
        if (bytes.size != FRAME_SIZE) {
            throw ProtocolFrameException("Expected $FRAME_SIZE-byte packet, got ${bytes.size} bytes")
        }
        val expectedChecksum = computeChecksum(bytes)
        val actualChecksum = bytes[FRAME_SIZE - 1].toInt() and 0xFF
        if (expectedChecksum != actualChecksum) {
            throw ProtocolFrameException(
                "16-byte packet checksum mismatch: got 0x%02X, expected 0x%02X".format(
                    actualChecksum,
                    expectedChecksum
                )
            )
        }
        val rawCmd = bytes[0].toInt() and 0xFF
        return ParsedFrame16(
            cmdId = rawCmd and CMD_MASK,
            isError = (rawCmd and ERROR_FLAG) != 0,
            payload14 = bytes.copyOfRange(1, FRAME_SIZE - 1),
            checksum = actualChecksum,
            rawBytes = bytes.copyOf()
        )
    }

    private fun computeChecksum(bytes: ByteArray): Int {
        var sum = 0
        for (i in 0 until FRAME_SIZE - 1) {
            sum += bytes[i].toInt() and 0xFF
        }
        return sum and 0xFF
    }
}
