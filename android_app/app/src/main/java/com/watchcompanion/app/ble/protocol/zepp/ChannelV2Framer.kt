package com.watchcompanion.app.ble.protocol.zepp

import java.io.ByteArrayOutputStream

class ZeppProtocolException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

data class ChannelV2Message(val moduleId: Int, val sessId: Int, val payload: ByteArray, val encrypted: Boolean) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChannelV2Message) return false
        return moduleId == other.moduleId &&
            sessId == other.sessId &&
            encrypted == other.encrypted &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = moduleId
        result = 31 * result + sessId
        result = 31 * result + encrypted.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

data class ChannelV2Ack(val rxSessId: Int, val status: Int, val rxPktIdx: Int)

/**
 * Pure-Kotlin ZeppOS Channel V2 packetizer, ACK builder, and reassembler.
 * Matches `core/src/core/ble/zepp/channel_v2.py` bit-for-bit.
 */
object ChannelV2Framer {
    fun buildPackets(
        moduleId: Int,
        sessId: Int,
        wirePayload: ByteArray,
        origLen: Int,
        encrypted: Boolean = false,
        reqAck: Boolean = true,
        mtu: Int = 244
    ): List<ByteArray> {
        val effectiveMtu = maxOf(20, mtu)
        val firstCap = maxOf(1, effectiveMtu - 11)
        val contCap = maxOf(1, effectiveMtu - 5)

        val packets = mutableListOf<ByteArray>()
        var offset = 0
        var pktIdx = 0
        val total = wirePayload.size

        while (true) {
            val isFirst = pktIdx == 0
            val cap = if (isFirst) firstCap else contCap
            val end = minOf(offset + cap, total)
            val chunk = wirePayload.copyOfRange(offset, end)
            offset = end
            val isLast = offset >= total

            var flags = 0
            if (isFirst) flags = flags or ZeppConstants.CHV2_FLAG_FIRST
            if (isLast) flags = flags or ZeppConstants.CHV2_FLAG_LAST
            if (reqAck) flags = flags or ZeppConstants.CHV2_FLAG_REQ_ACK
            if (encrypted) flags = flags or ZeppConstants.CHV2_FLAG_ENCRYPTED

            val headerSize = if (isFirst) 11 else 5
            val pkt = ByteArray(headerSize + chunk.size)
            pkt[0] = ZeppConstants.CHV2_FRAME_DATA.toByte()
            pkt[1] = flags.toByte()
            pkt[2] = 0x00
            pkt[3] = (sessId and 0xFF).toByte()
            pkt[4] = (pktIdx and 0xFF).toByte()
            if (isFirst) {
                O4gCipher.writeU32Le(pkt, 5, origLen.toLong() and 0xFFFFFFFFL)
                pkt[9] = (moduleId and 0xFF).toByte()
                pkt[10] = ((moduleId ushr 8) and 0xFF).toByte()
            }
            chunk.copyInto(pkt, headerSize)
            packets.add(pkt)
            pktIdx++
            if (isLast) break
        }
        return packets
    }

    fun buildAckFrame(rxSessId: Int, rxPktIdx: Int, status: Int = ZeppConstants.CHV2_ACK_STATUS_OK): ByteArray =
        byteArrayOf(
            ZeppConstants.CHV2_FRAME_ACK.toByte(),
            0x00,
            (rxSessId and 0xFF).toByte(),
            (status and 0xFF).toByte(),
            (rxPktIdx and 0xFF).toByte()
        )

    fun parseAckFrame(data: ByteArray): ChannelV2Ack? {
        if (data.size < 5 || (data[0].toInt() and 0xFF) != ZeppConstants.CHV2_FRAME_ACK) {
            return null
        }
        return ChannelV2Ack(
            rxSessId = data[2].toInt() and 0xFF,
            status = data[3].toInt() and 0xFF,
            rxPktIdx = data[4].toInt() and 0xFF
        )
    }
}

/**
 * Stateful Channel V2 frame reassembler for incoming notifications on `00000017`.
 */
class ChannelV2Reassembler {
    private data class RxAssembly(
        val sessId: Int,
        val moduleId: Int,
        val origLen: Int,
        val encrypted: Boolean,
        val buffer: ByteArrayOutputStream = ByteArrayOutputStream()
    )

    private val assemblies = mutableMapOf<Int, RxAssembly>()

    data class FeedResult(val message: ChannelV2Message? = null, val ackToSend: ByteArray? = null)

    @Suppress("ReturnCount")
    fun feed(data: ByteArray, crypto: ZeppSessionCrypto?): FeedResult {
        if (data.size < 5 || (data[0].toInt() and 0xFF) != ZeppConstants.CHV2_FRAME_DATA) {
            return FeedResult()
        }
        val flags = data[1].toInt() and 0xFF
        val rxSess = data[3].toInt() and 0xFF
        val rxPkt = data[4].toInt() and 0xFF

        val ack = if ((flags and ZeppConstants.CHV2_FLAG_REQ_ACK) != 0) {
            ChannelV2Framer.buildAckFrame(rxSess, rxPkt)
        } else {
            null
        }

        val asm: RxAssembly = if ((flags and ZeppConstants.CHV2_FLAG_FIRST) != 0) {
            if (data.size < 11) return FeedResult(ackToSend = ack)
            val origLen = O4gCipher.readU32Le(data, 5).toInt()
            val moduleId = (data[9].toInt() and 0xFF) or ((data[10].toInt() and 0xFF) shl 8)
            val created = RxAssembly(
                sessId = rxSess,
                moduleId = moduleId,
                origLen = origLen,
                encrypted = (flags and ZeppConstants.CHV2_FLAG_ENCRYPTED) != 0
            )
            created.buffer.write(data, 11, data.size - 11)
            assemblies[rxSess] = created
            created
        } else {
            val existing = assemblies[rxSess] ?: return FeedResult(ackToSend = ack)
            existing.buffer.write(data, 5, data.size - 5)
            existing
        }

        if ((flags and ZeppConstants.CHV2_FLAG_LAST) == 0) {
            return FeedResult(ackToSend = ack)
        }

        assemblies.remove(rxSess)
        val raw = asm.buffer.toByteArray()
        val payload = if (asm.encrypted) {
            if (crypto == null) {
                throw ZeppProtocolException(
                    "Received encrypted Channel V2 frame for mod ${asm.moduleId} before auth"
                )
            }
            O4gCipher.decrypt(crypto, asm.sessId, asm.origLen, raw)
        } else {
            if (asm.origLen in 0..raw.size) raw.copyOfRange(0, asm.origLen) else raw
        }

        return FeedResult(
            message = ChannelV2Message(
                moduleId = asm.moduleId,
                sessId = asm.sessId,
                payload = payload,
                encrypted = asm.encrypted
            ),
            ackToSend = ack
        )
    }

    fun clear() {
        assemblies.clear()
    }
}
