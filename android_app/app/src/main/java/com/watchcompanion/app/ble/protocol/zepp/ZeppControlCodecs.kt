package com.watchcompanion.app.ble.protocol.zepp

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import kotlin.math.round

data class ZeppAlarmRecord(
    val alarmId: Int,
    val hour: Int,
    val minute: Int,
    val repeatMask: Int = 0,
    val enabled: Boolean = true,
    val smart: Boolean = false,
    val snooze: Boolean = false,
    val title: String = "",
    val tag: Int = 0
)

sealed class ZeppSettingValue {
    data class BoolVal(val value: Boolean) : ZeppSettingValue()
    data class EnumVal(val value: Int) : ZeppSettingValue()
    data class IntVal(val value: Long) : ZeppSettingValue()
    data class TimeVal(val hour: Int, val minute: Int) : ZeppSettingValue()
}

data class ZeppSettingWriteItem(val fieldId: Int, val ftype: Int, val value: Any)

/**
 * Pure-Kotlin builders & parsers for ZeppOS control modules (Mod 10, 15, 22, 23, 24, 73).
 * Matches `core/src/core/ble/zepp/controls.py` bit-for-bit.
 */
@Suppress("TooManyFunctions", "CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
object ZeppControlCodecs {
    fun buildVibratePayload(pattern: List<Pair<Int, Int>> = listOf(300 to 200, 300 to 200)): ByteArray {
        val buf = ByteBuffer.allocate(5 + pattern.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x03)
        buf.put(0x00)
        buf.put(0x01)
        buf.put(0x01)
        buf.put((pattern.size and 0xFF).toByte())
        for ((onMs, offMs) in pattern) {
            buf.putShort(onMs.coerceIn(0, 65535).toShort())
            buf.putShort(offMs.coerceIn(0, 65535).toShort())
        }
        return buf.array()
    }

    fun buildSettingsQueryValues(
        category: Int = ZeppConstants.SETTINGS_CAT_HEALTH,
        fieldIds: List<Int> = emptyList()
    ): ByteArray {
        val out = ByteArray(4 + fieldIds.size)
        out[0] = 0x03
        out[1] = 0x00
        out[2] = (category and 0xFF).toByte()
        out[3] = (fieldIds.size and 0xFF).toByte()
        for (i in fieldIds.indices) {
            out[4 + i] = (fieldIds[i] and 0xFF).toByte()
        }
        return out
    }

    fun buildSettingsQuerySchema(category: Int = ZeppConstants.SETTINGS_CAT_HEALTH): ByteArray =
        byteArrayOf(0x03, 0x01, (category and 0xFF).toByte(), 0x00)

    fun buildSettingsWrite(
        items: List<ZeppSettingWriteItem>,
        category: Int = ZeppConstants.SETTINGS_CAT_HEALTH,
        version: Int = 3
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x05)
        out.write(category and 0xFF)
        out.write(version and 0xFF)
        out.write(0x00)
        out.write(items.size and 0xFF)
        for (item in items) {
            out.write(item.fieldId and 0xFF)
            out.write(item.ftype and 0xFF)
            when (item.ftype) {
                ZeppConstants.SETTINGS_FTYPE_BOOL -> out.write(if (item.value == true || item.value == 1) 1 else 0)
                ZeppConstants.SETTINGS_FTYPE_ENUM -> out.write(((item.value as Number).toInt()) and 0xFF)
                ZeppConstants.SETTINGS_FTYPE_INT -> {
                    val b = ByteArray(4)
                    O4gCipher.writeU32Le(b, 0, (item.value as Number).toLong())
                    out.write(b)
                }
                ZeppConstants.SETTINGS_FTYPE_TIME -> {
                    val pair = item.value as Pair<*, *>
                    out.write(((pair.first as Number).toInt()) and 0xFF)
                    out.write(((pair.second as Number).toInt()) and 0xFF)
                }
                else -> throw IllegalArgumentException("Unsupported SettingsModule ftype: 0x${item.ftype.toString(16)}")
            }
        }
        return out.toByteArray()
    }

    fun parseSettingsValuesResponse(resp: ByteArray): Map<Int, ZeppSettingValue> {
        if (resp.size < 6 || (resp[0].toInt() and 0xFF) != 0x04 || (resp[1].toInt() and 0xFF) != 0x01) {
            return emptyMap()
        }
        val count = resp[5].toInt() and 0xFF
        var pos = 6
        val parsed = mutableMapOf<Int, ZeppSettingValue>()
        for (i in 0 until count) {
            if (pos + 2 > resp.size) break
            val fid = resp[pos].toInt() and 0xFF
            val ftype = resp[pos + 1].toInt() and 0xFF
            pos += 2
            when {
                ftype == ZeppConstants.SETTINGS_FTYPE_BOOL && pos + 3 <= resp.size -> {
                    parsed[fid] = ZeppSettingValue.BoolVal(resp[pos].toInt() != 0)
                    pos += 3
                }
                ftype == ZeppConstants.SETTINGS_FTYPE_ENUM && pos + 3 <= resp.size -> {
                    parsed[fid] = ZeppSettingValue.EnumVal(resp[pos].toInt() and 0xFF)
                    pos += 3
                }
                ftype == ZeppConstants.SETTINGS_FTYPE_INT && pos + 4 <= resp.size -> {
                    val v = (resp[pos].toInt() and 0xFF) or ((resp[pos + 1].toInt() and 0xFF) shl 8)
                    parsed[fid] = ZeppSettingValue.IntVal(v.toLong())
                    pos += 4
                }
                ftype == 0x03 && pos + 6 <= resp.size -> {
                    parsed[fid] = ZeppSettingValue.IntVal(O4gCipher.readU32Le(resp, pos))
                    pos += 6
                }
                ftype == ZeppConstants.SETTINGS_FTYPE_TIME && pos + 4 <= resp.size -> {
                    parsed[fid] = ZeppSettingValue.TimeVal(resp[pos].toInt() and 0xFF, resp[pos + 1].toInt() and 0xFF)
                    pos += 4
                }
                else -> break
            }
        }
        return parsed
    }

    // AlarmModule (Mod 15 / 0x000F)
    fun buildAlarmVersionQuery(): ByteArray = byteArrayOf(0x01)
    fun buildAlarmListQuery(): ByteArray = byteArrayOf(0x09)
    fun buildAlarmClearPayload(): ByteArray = byteArrayOf(0x0B)
    fun buildAlarmDeletePayload(alarmIds: List<Int>): ByteArray = ByteArray(2 + alarmIds.size).also { buf ->
        buf[0] = 0x05
        buf[1] = (alarmIds.size and 0xFF).toByte()
        for (i in alarmIds.indices) {
            buf[2 + i] = (alarmIds[i] and 0xFF).toByte()
        }
    }

    fun buildAlarmAddPayload(alarms: List<ZeppAlarmRecord>, includeTitle: Boolean = true): ByteArray =
        buildAlarmListPayload(0x03, alarms, includeTitle)

    fun buildAlarmModifyPayload(alarms: List<ZeppAlarmRecord>, includeTitle: Boolean = true): ByteArray =
        buildAlarmListPayload(0x07, alarms, includeTitle)

    private fun buildAlarmListPayload(cmd: Int, alarms: List<ZeppAlarmRecord>, includeTitle: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(cmd)
        out.write(alarms.size and 0xFF)
        for (rec in alarms) {
            if (includeTitle) {
                val titleBytes = rec.title.toByteArray(Charsets.UTF_8)
                val len = minOf(63, titleBytes.size)
                out.write(titleBytes, 0, len)
                out.write(0x00)
            }
            val flags = (if (rec.enabled) 1 else 0) or (if (rec.smart) 2 else 0) or (if (rec.snooze) 4 else 0)
            val bb = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            bb.put(flags.toByte())
            bb.put((rec.alarmId and 0xFF).toByte())
            bb.put((rec.hour and 0xFF).toByte())
            bb.put((rec.minute and 0xFF).toByte())
            bb.putInt(rec.repeatMask)
            bb.put((rec.tag and 0xFF).toByte())
            bb.put(0x00)
            out.write(bb.array())
        }
        return out.toByteArray()
    }

    fun parseAlarmListResponse(resp: ByteArray, hasTitle: Boolean = true): List<ZeppAlarmRecord> {
        if (resp.size < 2 || (resp[0].toInt() and 0xFF) != 0x0A) return emptyList()
        val count = resp[1].toInt() and 0xFF
        var pos = 2
        val out = mutableListOf<ZeppAlarmRecord>()
        for (i in 0 until count) {
            var title = ""
            if (hasTitle) {
                var nul = pos
                while (nul < resp.size && resp[nul].toInt() != 0) nul++
                if (nul >= resp.size) break
                title = String(resp, pos, nul - pos, Charsets.UTF_8)
                pos = nul + 1
            }
            if (pos + 10 > resp.size) break
            val bb = ByteBuffer.wrap(resp, pos, 10).order(ByteOrder.LITTLE_ENDIAN)
            val flags = bb.get().toInt() and 0xFF
            val aid = bb.get().toInt() and 0xFF
            val hr = bb.get().toInt() and 0xFF
            val mn = bb.get().toInt() and 0xFF
            val repMask = bb.int
            val tag = bb.get().toInt() and 0xFF
            bb.get() // reserved
            pos += 10
            if (hr in 0..23 && mn in 0..59) {
                out.add(
                    ZeppAlarmRecord(
                        alarmId = aid,
                        hour = hr,
                        minute = mn,
                        repeatMask = repMask,
                        enabled = (flags and 0x01) != 0,
                        smart = (flags and 0x02) != 0,
                        snooze = (flags and 0x04) != 0,
                        title = title,
                        tag = tag
                    )
                )
            }
        }
        return out
    }

    // UserInfoModule (Mod 23 / 0x0017)
    fun buildUserInfoRead(mask: Int = 0x07FF): ByteArray {
        val out = ByteArray(5)
        out[0] = 0x03
        O4gCipher.writeU32Le(out, 1, mask.toLong() and 0xFFFFFFFFL)
        return out
    }

    fun buildUserInfoWrite(
        birthDate: String? = null,
        sex: String? = null,
        heightCm: Double? = null,
        weightKg: Double? = null
    ): ByteArray {
        var mask = 0
        val body = ByteArrayOutputStream()
        if (birthDate != null && birthDate.length >= 10) {
            try {
                val dt = LocalDate.parse(birthDate.substring(0, 10))
                mask = mask or ZeppConstants.USER_INFO_BIT_BIRTHDAY
                val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(dt.year.toShort())
                b.put(dt.monthValue.toByte())
                b.put(dt.dayOfMonth.toByte())
                body.write(b.array())
            } catch (_: RuntimeException) {
                // Ignore invalid date format
            }
        }
        if (sex != null) {
            val sNorm = sex.trim().lowercase()
            val genderByte = when (sNorm) {
                "male", "m" -> 0
                "female", "f" -> 1
                else -> 2
            }
            mask = mask or ZeppConstants.USER_INFO_BIT_GENDER
            body.write(genderByte)
        }
        if (heightCm != null && heightCm > 0.0) {
            mask = mask or ZeppConstants.USER_INFO_BIT_HEIGHT
            val b = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(round(heightCm).toInt().toShort())
            body.write(b.array())
        }
        if (weightKg != null && weightKg > 0.0) {
            mask = mask or ZeppConstants.USER_INFO_BIT_WEIGHT
            val b = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(round(weightKg * 200.0).toInt().toShort())
            body.write(b.array())
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArray(5 + bodyBytes.size)
        out[0] = 0x01
        O4gCipher.writeU32Le(out, 1, mask.toLong() and 0xFFFFFFFFL)
        bodyBytes.copyInto(out, 5)
        return out
    }

    // ReadinessModule (Mod 73 / 0x0049)
    fun buildReadinessVersionQuery(): ByteArray = byteArrayOf(0x00)

    fun buildReadinessScoreQuery(sinceTs: Long): ByteArray {
        val out = ByteArray(5)
        out[0] = 0x08
        O4gCipher.writeU32Le(out, 1, maxOf(0L, sinceTs))
        return out
    }

    // RealtimeActivityModule (Mod 22 / 0x0016)
    fun buildRealtimeActivityQuery(): ByteArray = byteArrayOf(0x03)

    // GDSP Mod 75 helpers
    fun buildGdspVersionQuery(): ByteArray = byteArrayOf(ZeppConstants.GDSP_CMD_VERSION.toByte())
    fun buildGdspStartStream(): ByteArray = byteArrayOf(ZeppConstants.GDSP_CMD_START_STREAM.toByte())
    fun buildGdspCloseNonDestructive(): ByteArray = byteArrayOf(ZeppConstants.GDSP_CMD_CLOSE.toByte(), 0x00)
}
