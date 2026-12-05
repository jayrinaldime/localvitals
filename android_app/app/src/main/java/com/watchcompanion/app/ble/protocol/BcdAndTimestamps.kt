package com.watchcompanion.app.ble.protocol

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * BCD encoding/decoding matching `core/src/core/protocol/bcd.py`.
 */
object BcdCodec {
    private const val MAX_BCD = 99

    fun toBcd(value: Int): Int {
        require(value in 0..MAX_BCD) { "BCD value out of range (0..99): $value" }
        return ((value / 10) shl 4) or (value % 10)
    }

    fun fromBcd(byteVal: Int): Int {
        val u = byteVal and 0xFF
        return ((u ushr 4) * 10) + (u and 0x0F)
    }
}

/**
 * Canonical local-slot and UTC timestamp calculations matching `core/src/core/sync/timestamps.py`.
 */
object WatchTimestamps {
    private const val SECONDS_PER_MINUTE = 60L

    fun dateForDayOffset(anchorDate: LocalDate, dayOffset: Int): LocalDate = anchorDate.minusDays(dayOffset.toLong())

    fun slotToUtcSeconds(localDate: LocalDate, slotIndex: Int, slotMinutes: Int, tzOffsetMin: Int): Long {
        val offset = ZoneOffset.ofTotalSeconds(tzOffsetMin * SECONDS_PER_MINUTE.toInt())
        val base = localDate.atStartOfDay().toInstant(offset)
        return base.plusSeconds(slotIndex.toLong() * slotMinutes.toLong() * SECONDS_PER_MINUTE).epochSecond
    }

    fun localMidnightQueryTs(localDate: LocalDate, tzOffsetMin: Int): Long {
        val offset = ZoneOffset.ofTotalSeconds(tzOffsetMin * SECONDS_PER_MINUTE.toInt())
        val midnight = localDate.atStartOfDay().toInstant(offset).epochSecond
        return midnight + (tzOffsetMin.toLong() * SECONDS_PER_MINUTE)
    }

    fun localDateFromEpochSeconds(epochSeconds: Long, tzOffsetMin: Int): LocalDate {
        val offset = ZoneOffset.ofTotalSeconds(tzOffsetMin * SECONDS_PER_MINUTE.toInt())
        return Instant.ofEpochSecond(epochSeconds).atOffset(offset).toLocalDate()
    }
}

internal fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

internal fun ByteArray.u16Le(index: Int): Int = u8(index) or (u8(index + 1) shl 8)

internal fun ByteArray.u16Be(index: Int): Int = (u8(index) shl 8) or u8(index + 1)

internal fun ByteArray.u24Be(index: Int): Int = (u8(index) shl 16) or (u8(index + 1) shl 8) or u8(index + 2)

internal fun u32LeBytes(value: Long): ByteArray = byteArrayOf(
    (value and 0xFF).toByte(),
    ((value ushr 8) and 0xFF).toByte(),
    ((value ushr 16) and 0xFF).toByte(),
    ((value ushr 24) and 0xFF).toByte()
)

internal fun u16LeBytes(value: Int): ByteArray = byteArrayOf(
    (value and 0xFF).toByte(),
    ((value ushr 8) and 0xFF).toByte()
)

internal fun ByteArray.toHexString(): String = joinToString(separator = "") { "%02x".format(it.toInt() and 0xFF) }

internal fun String.hexToByteArray(): ByteArray {
    val clean = replace(" ", "").replace("\n", "").trim()
    require(clean.length % 2 == 0) { "Hex string must have even length" }
    return ByteArray(clean.length / 2) { idx ->
        clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
    }
}
