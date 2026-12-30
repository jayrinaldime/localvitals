package com.watchcompanion.app.ble.protocol.zepp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.round

data class ZeppActivityMinute(
    val tsUtc: Long,
    val category: Int,
    val baseMode: Int,
    val intensity: Int,
    val steps: Int,
    val hrBpm: Int?,
    val isOffWrist: Boolean,
    val isCharging: Boolean
)

data class ZeppStressMinute(val tsUtc: Long, val stressValue: Int)

data class ZeppSpO2Record(val tsUtc: Long, val spo2Pct: Int, val isAuto: Boolean)

data class ZeppSleepStageSegment(val startOffsetMin: Int, val stopOffsetMin: Int, val rawMode: Int, val stage: String)

data class ZeppShortSleep(val startOffsetMin: Int, val stopOffsetMin: Int, val durationMin: Int)

data class ZeppSleepResult(
    val tsUtc: Long,
    val belongTimeUtc: Long,
    val version: Int,
    val hasMainSleep: Boolean,
    val mainStartMin: Int,
    val mainEndMin: Int,
    val onBedMin: Int,
    val offBedMin: Int,
    val avgHr: Int,
    val sleepScore: Int,
    val remMin: Int,
    val lightMin: Int,
    val deepMin: Int,
    val wakeMin: Int,
    val mainStages: List<ZeppSleepStageSegment>,
    val shortSleeps: List<ZeppShortSleep>,
    val shortStages: List<ZeppSleepStageSegment>
)

data class ZeppHrvRmssdRecord(val tsUtc: Long, val tzQuarterHours: Int, val rmssdMs: Int)

data class ZeppHrvSdnnRecord(val tsUtc: Long, val tzQuarterHours: Int, val sdnnMs: Long)

data class ZeppRealtimeActivity(val steps: Long, val distanceM: Long, val caloriesKcal: Long)

data class ZeppBatteryInfo(val levelPct: Int, val isCharging: Boolean, val lastChargeTsUtc: Long? = null)

data class ZeppSecHrSample(val tsUtc: Long, val bpm: Int)

data class ZeppSecHrBlock(val startTsUtc: Long, val sampleCount: Int, val bpmBytes: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ZeppSecHrBlock) return false
        return startTsUtc == other.startTsUtc &&
            sampleCount == other.sampleCount &&
            bpmBytes.contentEquals(other.bpmBytes)
    }

    override fun hashCode(): Int {
        var result = startTsUtc.hashCode()
        result = 31 * result + sampleCount
        result = 31 * result + bpmBytes.contentHashCode()
        return result
    }
}

data class ZeppWristTempMinute(val tsUtc: Long, val flags: Int, val tempC: Double)

data class ZeppRespRateRecord(
    val tsUtc: Long,
    val tzQuarterHours: Int,
    val breathsPerMin: Double,
    val snr: Int? = null,
    val channel: Int? = null,
    val isEvent: Boolean = false
)

data class ZeppOsaSpO2Record(val tsUtc: Long, val spo2Pct: Int, val timeFlag: Int)

data class ZeppOsaEventRecord(val tsUtc: Long, val spo2Decrease: Int)

data class ZeppOsaResult(
    val belongTimeUtc: Long,
    val odiValidTime: Long,
    val odiRefined: Double,
    val odiScore: Int,
    val odNumRefined: Int
)

data class ZeppRhrRecord(val tsUtc: Long, val tzQuarterHours: Int, val rhrBpm: Int)

data class ZeppDailyMaxHrRecord(val tsUtc: Long, val tzQuarterHours: Int, val maxHrBpm: Int)

data class ZeppPaiRecord(
    val version: Int,
    val tsUtc: Long,
    val tzQuarterHours: Int,
    val dailyPai: Double,
    val totalPai: Double,
    val restHr: Int,
    val maxHr: Int
)

data class ZeppActivityExtMinute(
    val tsUtc: Long,
    val steps: Int,
    val caloriesRaw: Int,
    val distanceCm: Int,
    val floors: Int
)

data class ZeppAfResultRecord(val tsUtc: Long, val resultCode: Int) {
    /**
     * Verified enum from decompiled Zepp `AFibData` / `NewAFibData`:
     * 0 = INSUFFICIENT_DATA, 1 = ATRIAL_FIBRILLATION, 2 = NORMAL,
     * 3 = BAD_SIGNAL, 8 = UNABLE_JUDGE, 100 = JHM_HIGH_HR, 101 = JHM_LOW_HR.
     */
    val isAfibPositive: Boolean get() = resultCode == 1
}

data class ZeppRecoveryHrRecord(val tsUtc: Long, val samples: List<Int>)

data class ZeppWorkoutDetail(val startTsMs: Long?, val hrSamples: List<Pair<Long, Int>>)

data class ZeppReadinessScore(
    val tsUtc: Long,
    val tzQuarterHours: Int,
    val readinessScore: Int,
    val physicalScore: Int? = null,
    val mentalScore: Int? = null,
    val sleepHrv: Int? = null,
    val sleepRhr: Int? = null
)

data class GdspHeader(
    val dtype: Int,
    val status: Int,
    val totalCount: Long,
    val startTsUtc: Long,
    val tzQuarterHours: Int,
    val extra: ByteArray = ByteArray(0)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GdspHeader) return false
        return dtype == other.dtype &&
            status == other.status &&
            totalCount == other.totalCount &&
            startTsUtc == other.startTsUtc &&
            tzQuarterHours == other.tzQuarterHours &&
            extra.contentEquals(other.extra)
    }

    override fun hashCode(): Int {
        var result = dtype
        result = 31 * result + status
        result = 31 * result + totalCount.hashCode()
        result = 31 * result + startTsUtc.hashCode()
        result = 31 * result + tzQuarterHours
        result = 31 * result + extra.contentHashCode()
        return result
    }
}

/**
 * Pure-Kotlin binary stream decoders for Amazfit Helio Strap GDSP & standard BLE payloads.
 * Matches `core/src/core/ble/zepp/decoders.py` and `gdsp.py` bit-for-bit.
 */
@Suppress("TooManyFunctions", "ComplexCondition")
object GdspCodecs {
    fun encodeGdspHeaderRequest(dtype: Int, startUtc: Long, tzQuarterHours: Int = 0): ByteArray {
        val offset = ZoneOffset.ofTotalSeconds(tzQuarterHours * 15 * 60)
        val dt = Instant.ofEpochSecond(startUtc).atOffset(offset)
        val buf = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(ZeppConstants.GDSP_CMD_HEADER.toByte())
        buf.put((dtype and 0xFF).toByte())
        buf.putShort(dt.year.toShort())
        buf.put(dt.monthValue.toByte())
        buf.put(dt.dayOfMonth.toByte())
        buf.put(dt.hour.toByte())
        buf.put(dt.minute.toByte())
        buf.put(dt.second.toByte())
        buf.put(tzQuarterHours.toByte())
        buf.put(0x00)
        return buf.array()
    }

    fun parseGdspHeaderResponse(dtype: Int, resp: ByteArray): GdspHeader {
        if (resp.size < 3 ||
            (resp[0].toInt() and 0xFF) != 0x10 ||
            (resp[1].toInt() and 0xFF) != ZeppConstants.GDSP_CMD_HEADER
        ) {
            throw ZeppProtocolException("Unexpected GDSP 0x01 response")
        }
        val status = resp[2].toInt() and 0xFF
        if (status != ZeppConstants.GDSP_STATUS_SUCCESS || resp.size < 15) {
            return GdspHeader(dtype = dtype, status = status, totalCount = 0, startTsUtc = 0, tzQuarterHours = 0)
        }
        val bb = ByteBuffer.wrap(resp).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(3)
        val totalCount = bb.int.toLong() and 0xFFFFFFFFL
        val yr = bb.short.toInt() and 0xFFFF
        val mo = bb.get().toInt() and 0xFF
        val dy = bb.get().toInt() and 0xFF
        val hr = bb.get().toInt() and 0xFF
        val mn = bb.get().toInt() and 0xFF
        val sc = bb.get().toInt() and 0xFF
        val tzQ = bb.get().toInt()
        val startTs = try {
            val offset = ZoneOffset.ofTotalSeconds(tzQ * 15 * 60)
            ZonedDateTime.of(yr, mo, dy, hr, mn, sc, 0, offset).toEpochSecond()
        } catch (_: RuntimeException) {
            0L
        }
        val extra = if (resp.size > 15) resp.copyOfRange(15, resp.size) else ByteArray(0)
        return GdspHeader(
            dtype = dtype,
            status = status,
            totalCount = totalCount,
            startTsUtc = startTs,
            tzQuarterHours = tzQ,
            extra = extra
        )
    }

    fun decodeActivity0x01(raw: ByteArray, startTsUtc: Long): List<ZeppActivityMinute> {
        val count = raw.size / 8
        val out = ArrayList<ZeppActivityMinute>(count)
        for (i in 0 until count) {
            val off = i * 8
            val cat = raw[off].toInt() and 0xFF
            val intensity = raw[off + 1].toInt() and 0xFF
            val steps = raw[off + 2].toInt() and 0xFF
            val hrRaw = raw[off + 3].toInt() and 0xFF
            val baseMode = cat and 0x0F
            out.add(
                ZeppActivityMinute(
                    tsUtc = startTsUtc + i * 60L,
                    category = cat,
                    baseMode = baseMode,
                    intensity = intensity,
                    steps = steps,
                    hrBpm = if (hrRaw in 30..240) hrRaw else null,
                    isOffWrist = baseMode == 3,
                    isCharging = baseMode == 6
                )
            )
        }
        return out
    }

    fun decodeStress0x13(raw: ByteArray, startTsUtc: Long): List<ZeppStressMinute> {
        val out = mutableListOf<ZeppStressMinute>()
        for (i in raw.indices) {
            val v = raw[i].toInt() and 0xFF
            if (v in 1..100) {
                out.add(ZeppStressMinute(tsUtc = startTsUtc + i * 60L, stressValue = v))
            }
        }
        return out
    }

    fun decodeSpo20x25(raw: ByteArray): List<ZeppSpO2Record> {
        if (raw.size < 66 || (raw[0].toInt() and 0xFF) != 0x02) return emptyList()
        val bodyLen = raw.size - 1
        val count = bodyLen / 65
        val out = mutableListOf<ZeppSpO2Record>()
        for (i in 0 until count) {
            val off = 1 + i * 65
            val ts = O4gCipher.readU32Le(raw, off)
            val packed = raw[off + 4].toInt() and 0xFF
            val isAuto = (packed and 0x80) != 0
            val spo2Pct = packed and 0x7F
            if (ts > 0L && spo2Pct in 70..100) {
                out.add(ZeppSpO2Record(tsUtc = ts, spo2Pct = spo2Pct, isAuto = isAuto))
            }
        }
        return out
    }

    fun decodeSleep0x48(raw: ByteArray): List<ZeppSleepResult> {
        val recSize = 594
        val count = raw.size / recSize
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val out = ArrayList<ZeppSleepResult>(count)
        for (i in 0 until count) {
            val off = i * recSize
            bb.position(off)
            val ts = bb.int.toLong() and 0xFFFFFFFFL
            val belongTime = bb.int.toLong() and 0xFFFFFFFFL
            val ver = bb.get().toInt() and 0xFF
            val hasMain = (bb.get().toInt() and 0xFF) != 0
            val mainStart = bb.short.toInt()
            val mainEnd = bb.short.toInt()
            val onBed = bb.short.toInt()
            val offBed = bb.short.toInt()
            bb.get() // is_rem_sup
            bb.get() // is_short_sup
            bb.get() // has_short
            val avgHr = bb.get().toInt() and 0xFF
            val sleepScore = bb.get().toInt() and 0xFF
            val shortCount = bb.get().toInt() and 0xFF

            val shortSleeps = mutableListOf<ZeppShortSleep>()
            bb.position(off + 24)
            for (sIdx in 0 until 10) {
                val sStart = bb.short.toInt()
                val sStop = bb.short.toInt()
                val sLen = bb.short.toInt()
                if (sIdx < shortCount && sLen > 0) {
                    shortSleeps.add(ZeppShortSleep(sStart, sStop, sLen))
                }
            }

            bb.position(off + 84)
            val mainStageCnt = bb.get().toInt() and 0xFF
            val shortStageCnt = bb.get().toInt() and 0xFF

            fun parseStages(baseOff: Int, limit: Int): List<ZeppSleepStageSegment> {
                val segs = mutableListOf<ZeppSleepStageSegment>()
                for (idx in 0 until minOf(limit, 50)) {
                    bb.position(baseOff + idx * 5)
                    val st = bb.short.toInt()
                    val sp = bb.short.toInt()
                    val mode = bb.get().toInt() and 0xFF
                    val stageName = ZeppConstants.SLEEP_STAGE_MAP[mode]
                    if (stageName != null && sp > st) {
                        segs.add(ZeppSleepStageSegment(st, sp, mode, stageName))
                    }
                }
                return segs
            }

            val mainStages = parseStages(off + 86, mainStageCnt)
            val shortStages = parseStages(off + 336, shortStageCnt)

            bb.position(off + 586)
            val remLen = maxOf(0, bb.short.toInt())
            val lightLen = maxOf(0, bb.short.toInt())
            val deepLen = maxOf(0, bb.short.toInt())
            val wakeLen = maxOf(0, bb.short.toInt())

            out.add(
                ZeppSleepResult(
                    tsUtc = ts,
                    belongTimeUtc = belongTime,
                    version = ver,
                    hasMainSleep = hasMain,
                    mainStartMin = mainStart,
                    mainEndMin = mainEnd,
                    onBedMin = onBed,
                    offBedMin = offBed,
                    avgHr = avgHr,
                    sleepScore = sleepScore,
                    remMin = remLen,
                    lightMin = lightLen,
                    deepMin = deepLen,
                    wakeMin = wakeLen,
                    mainStages = mainStages,
                    shortSleeps = shortSleeps,
                    shortStages = shortStages
                )
            )
        }
        return out
    }

    fun decodeHrv0x49(raw: ByteArray): List<ZeppHrvRmssdRecord> {
        val out = mutableListOf<ZeppHrvRmssdRecord>()
        for (i in 0 until raw.size / 6) {
            val off = i * 6
            val ts = O4gCipher.readU32Le(raw, off)
            val tzQ = raw[off + 4].toInt()
            val rmssd = raw[off + 5].toInt() and 0xFF
            if (ts > 0L && rmssd in 1..255) {
                out.add(ZeppHrvRmssdRecord(ts, tzQ, rmssd))
            }
        }
        return out
    }

    fun decodeHrvSdnn0x4E(raw: ByteArray): List<ZeppHrvSdnnRecord> {
        val out = mutableListOf<ZeppHrvSdnnRecord>()
        for (i in 0 until raw.size / 9) {
            val off = i * 9
            val ts = O4gCipher.readU32Le(raw, off)
            val tzQ = raw[off + 4].toInt()
            val sdnn = O4gCipher.readU32Le(raw, off + 5)
            if (ts > 0L) {
                out.add(ZeppHrvSdnnRecord(ts, tzQ, sdnn))
            }
        }
        return out
    }

    fun decodeRealtimeActivityMod22(resp: ByteArray): ZeppRealtimeActivity? {
        if (resp.size < 15 || (resp[0].toInt() and 0xFF) != 0x04 || (resp[1].toInt() and 0xFF) != 0x01) {
            return null
        }
        return ZeppRealtimeActivity(
            steps = O4gCipher.readU32Le(resp, 3),
            distanceM = O4gCipher.readU32Le(resp, 7),
            caloriesKcal = O4gCipher.readU32Le(resp, 11)
        )
    }

    fun decodeStdBattery0x2A19(raw: ByteArray): ZeppBatteryInfo? {
        if (raw.isEmpty()) return null
        val level = (raw[0].toInt() and 0xFF).coerceIn(0, 100)
        return ZeppBatteryInfo(levelPct = level, isCharging = false)
    }

    fun decodeHuamiBattery00000006(raw: ByteArray): ZeppBatteryInfo? {
        if (raw.size < 3) return null
        val level = (raw[1].toInt() and 0xFF).coerceIn(0, 100)
        val isCharging = raw[2].toInt() != 0
        var lastChargeTs: Long? = null
        if (raw.size >= 18) {
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            bb.position(11)
            val yr = bb.short.toInt() and 0xFFFF
            val mo = bb.get().toInt() and 0xFF
            val dy = bb.get().toInt() and 0xFF
            val hr = bb.get().toInt() and 0xFF
            val mn = bb.get().toInt() and 0xFF
            val sc = bb.get().toInt() and 0xFF
            if (yr in 2020..2100 && mo in 1..12 && dy in 1..31) {
                lastChargeTs = try {
                    ZonedDateTime.of(yr, mo, dy, hr, mn, sc, 0, ZoneOffset.UTC).toEpochSecond()
                } catch (_: RuntimeException) {
                    null
                }
            }
        }
        return ZeppBatteryInfo(levelPct = level, isCharging = isCharging, lastChargeTsUtc = lastChargeTs)
    }

    fun encodeCurrentTime0x2A2B(dt: ZonedDateTime): ByteArray {
        val tzQ = dt.offset.totalSeconds / 900
        val dow = dt.dayOfWeek.value // 1=Mon .. 7=Sun
        val buf = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(dt.year.toShort())
        buf.put(dt.monthValue.toByte())
        buf.put(dt.dayOfMonth.toByte())
        buf.put(dt.hour.toByte())
        buf.put(dt.minute.toByte())
        buf.put(dt.second.toByte())
        buf.put(dow.toByte())
        buf.put(0)
        buf.put(0)
        buf.put(tzQ.toByte())
        return buf.array()
    }

    fun decodeCurrentTime0x2A2B(raw: ByteArray): Pair<ZonedDateTime, Int> {
        require(raw.size >= 11) { "Current Time 0x2A2B must be >= 11 bytes, got ${raw.size}" }
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val yr = bb.short.toInt() and 0xFFFF
        val mo = bb.get().toInt() and 0xFF
        val dy = bb.get().toInt() and 0xFF
        val hr = bb.get().toInt() and 0xFF
        val mn = bb.get().toInt() and 0xFF
        val sc = bb.get().toInt() and 0xFF
        bb.get() // dow
        bb.get() // frac
        bb.get() // reason
        val tzQ = bb.get().toInt()
        val offset = ZoneOffset.ofTotalSeconds(tzQ * 15 * 60)
        return ZonedDateTime.of(yr, mo, dy, hr, mn, sc, 0, offset) to tzQ
    }

    fun decodeIwdcSportHr0x55(raw: ByteArray): List<ZeppSecHrSample> {
        val out = mutableListOf<ZeppSecHrSample>()
        for (i in 0 until raw.size / 5) {
            val off = i * 5
            val ts = O4gCipher.readU32Le(raw, off)
            val bpm = raw[off + 4].toInt() and 0xFF
            if (ts > 0L && bpm in 30..240) {
                out.add(ZeppSecHrSample(ts, bpm))
            }
        }
        return out
    }

    fun decodeSecHrV20x57(raw: ByteArray): List<ZeppSecHrBlock> {
        val blocks = mutableListOf<ZeppSecHrBlock>()
        var pos = 0
        while (pos + 6 <= raw.size) {
            val startTs = O4gCipher.readU32Le(raw, pos)
            val count = (raw[pos + 4].toInt() and 0xFF) or ((raw[pos + 5].toInt() and 0xFF) shl 8)
            pos += 6
            if (count == 0 || pos + count > raw.size) break
            val blob = raw.copyOfRange(pos, pos + count)
            pos += count
            if (startTs > 0L) {
                blocks.add(ZeppSecHrBlock(startTs, count, blob))
            }
        }
        return blocks
    }

    fun decodeWristTemp0x2E(raw: ByteArray, startTsUtc: Long): List<ZeppWristTempMinute> {
        val out = mutableListOf<ZeppWristTempMinute>()
        for (i in 0 until raw.size / 8) {
            val off = i * 8
            val flags = (raw[off].toInt() and 0xFF) or ((raw[off + 1].toInt() and 0xFF) shl 8)
            val tempX100 = (raw[off + 2].toInt() and 0xFF) or ((raw[off + 3].toInt() and 0xFF) shl 8)
            if (tempX100 == 0 || tempX100 == 0xFFFF) continue
            val tempC = round(tempX100.toDouble()) / 100.0
            if (tempC in 20.0..45.0) {
                out.add(ZeppWristTempMinute(startTsUtc + i * 60L, flags, tempC))
            }
        }
        return out
    }

    fun decodeRespRate0x38(raw: ByteArray): List<ZeppRespRateRecord> {
        val out = mutableListOf<ZeppRespRateRecord>()
        for (i in 0 until raw.size / 8) {
            val off = i * 8
            val ts = O4gCipher.readU32Le(raw, off)
            val tzQ = raw[off + 4].toInt()
            val br = raw[off + 5].toInt() and 0xFF
            val snr = raw[off + 6].toInt() and 0xFF
            val chan = raw[off + 7].toInt() and 0xFF
            if (ts > 0L && br in 1..80) {
                out.add(ZeppRespRateRecord(ts, tzQ, br.toDouble(), snr, chan, isEvent = false))
            }
        }
        return out
    }

    fun decodeOsaResult0x4A(raw: ByteArray): List<ZeppOsaResult> {
        val recSize = 2896
        val out = mutableListOf<ZeppOsaResult>()
        for (i in 0 until raw.size / recSize) {
            val off = i * recSize
            val belong = O4gCipher.readU32Le(raw, off)
            val validTime = O4gCipher.readU32Le(raw, off + 4)
            val odiRaw = O4gCipher.readU32Le(raw, off + 8)
            val score = raw[off + 12].toInt() and 0xFF
            val odNum = raw[off + 15].toInt() and 0xFF
            if (belong > 0L) {
                val odiRefined = if (odiRaw > 100L) round(odiRaw.toDouble()) / 100.0 else odiRaw.toDouble()
                out.add(
                    ZeppOsaResult(
                        belongTimeUtc = belong,
                        odiValidTime = validTime,
                        odiRefined = odiRefined,
                        odiScore = score,
                        odNumRefined = odNum
                    )
                )
            }
        }
        return out
    }

    fun decodeRhr0x3A(raw: ByteArray): List<ZeppRhrRecord> {
        val out = mutableListOf<ZeppRhrRecord>()
        for (i in 0 until raw.size / 6) {
            val off = i * 6
            val ts = O4gCipher.readU32Le(raw, off)
            val tzQ = raw[off + 4].toInt()
            val rhr = raw[off + 5].toInt() and 0xFF
            if (ts > 0L && rhr in 30..240) {
                out.add(ZeppRhrRecord(ts, tzQ, rhr))
            }
        }
        return out
    }

    fun decodeDailyMaxHr0x3D(raw: ByteArray): List<ZeppDailyMaxHrRecord> {
        val out = mutableListOf<ZeppDailyMaxHrRecord>()
        for (i in 0 until raw.size / 6) {
            val off = i * 6
            val ts = O4gCipher.readU32Le(raw, off)
            val tzQ = raw[off + 4].toInt()
            val mhr = raw[off + 5].toInt() and 0xFF
            if (ts > 0L && mhr in 30..240) {
                out.add(ZeppDailyMaxHrRecord(ts, tzQ, mhr))
            }
        }
        return out
    }

    fun decodePai0x0D(raw: ByteArray): List<ZeppPaiRecord> {
        val recSize = 102
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val out = mutableListOf<ZeppPaiRecord>()
        for (i in 0 until raw.size / recSize) {
            val off = i * recSize
            bb.position(off)
            val ver = bb.get().toInt() and 0xFF
            val ts = bb.int.toLong() and 0xFFFFFFFFL
            val tzQ = bb.int
            bb.position(off + 55)
            val dailyPai = bb.float.toDouble()
            val totalPai = bb.float.toDouble()
            val restHr = bb.short.toInt() and 0xFFFF
            val maxHr = bb.short.toInt() and 0xFFFF
            if (ts > 0L && dailyPai >= 0.0 && totalPai >= 0.0) {
                out.add(
                    ZeppPaiRecord(
                        version = ver,
                        tsUtc = ts,
                        tzQuarterHours = tzQ,
                        dailyPai = round(dailyPai * 100.0) / 100.0,
                        totalPai = round(totalPai * 100.0) / 100.0,
                        restHr = restHr,
                        maxHr = maxHr
                    )
                )
            }
        }
        return out
    }

    fun decodeTodayActivityExt0x58(raw: ByteArray, startTsUtc: Long): List<ZeppActivityExtMinute> {
        val out = mutableListOf<ZeppActivityExtMinute>()
        for (i in 0 until raw.size / 12) {
            val off = i * 12
            val floors = raw[off + 2].toInt() and 0xFF
            val steps = raw[off + 8].toInt() and 0xFF
            val calu = raw[off + 9].toInt() and 0xFF
            val distCm = (raw[off + 10].toInt() and 0xFF) or ((raw[off + 11].toInt() and 0xFF) shl 8)
            out.add(ZeppActivityExtMinute(startTsUtc + i * 60L, steps, calu, distCm, floors))
        }
        return out
    }

    fun decodeAfResult0x11(raw: ByteArray): List<ZeppAfResultRecord> {
        val out = mutableListOf<ZeppAfResultRecord>()
        for (i in 0 until raw.size / 5) {
            val off = i * 5
            val ts = O4gCipher.readU32Le(raw, off)
            val code = raw[off + 4].toInt() and 0xFF
            if (ts > 0L) {
                out.add(ZeppAfResultRecord(ts, code))
            }
        }
        return out
    }

    fun decodeRecoveryHr0x46(raw: ByteArray): List<ZeppRecoveryHrRecord> {
        val out = mutableListOf<ZeppRecoveryHrRecord>()
        var pos = 0
        while (pos + 8 <= raw.size) {
            val ts = O4gCipher.readU32Le(raw, pos)
            val count = O4gCipher.readU32Le(raw, pos + 4).toInt()
            pos += 8
            if (count <= 0 || pos + count > raw.size) break
            val samples = (pos until pos + count)
                .map { raw[it].toInt() and 0xFF }
                .filter { it in 30..240 }
            pos += count
            if (ts > 0L) {
                out.add(ZeppRecoveryHrRecord(ts, samples))
            }
        }
        return out
    }

    fun decodeGpsDetail0x06(raw: ByteArray): ZeppWorkoutDetail {
        var pos = 0
        var baseMs: Long? = null
        val hrSamples = mutableListOf<Pair<Long, Int>>()
        while (pos + 2 <= raw.size) {
            val tag = raw[pos].toInt() and 0xFF
            val length = raw[pos + 1].toInt() and 0xFF
            pos += 2
            if (pos + length > raw.size) break
            if (tag == 0x01 &&
                length >= 12 &&
                raw[pos] == 'p'.code.toByte() &&
                raw[pos + 1] == 's'.code.toByte() &&
                raw[pos + 2] == 'm'.code.toByte() &&
                raw[pos + 3] == 'h'.code.toByte()
            ) {
                baseMs = ByteBuffer.wrap(raw, pos + 4, 8).order(ByteOrder.LITTLE_ENDIAN).long
            } else if (tag == 0x08 && length >= 3 && baseMs != null) {
                val offsetMs = (raw[pos].toInt() and 0xFF) or ((raw[pos + 1].toInt() and 0xFF) shl 8)
                val bpm = raw[pos + 2].toInt() and 0xFF
                if (bpm in 30..240) {
                    hrSamples.add((baseMs + offsetMs) to bpm)
                }
            }
            pos += length
        }
        return ZeppWorkoutDetail(baseMs, hrSamples)
    }

    fun decodeReadinessScoreMod73(resp: ByteArray): List<ZeppReadinessScore> {
        if (resp.size < 43 || (resp[0].toInt() and 0xFF) != 0x09) return emptyList()
        var bodyOffset = 2
        if ((resp.size - 2) % 41 != 0 && resp.size >= 44 && (resp.size - 3) % 41 == 0) {
            bodyOffset = 3
        }
        val recSize = 41
        val bodyLen = resp.size - bodyOffset
        val out = mutableListOf<ZeppReadinessScore>()
        for (i in 0 until bodyLen / recSize) {
            val off = bodyOffset + i * recSize
            val ts = O4gCipher.readU32Le(resp, off)
            val tzQ = resp[off + 8].toInt()
            val sleepHrv = resp[off + 10].toInt() and 0xFF
            val sleepRhr = resp[off + 11].toInt() and 0xFF
            val rdnsScore = resp[off + 16].toInt() and 0xFF
            val phyScore = resp[off + 17].toInt() and 0xFF
            val mentScore = resp[off + 18].toInt() and 0xFF
            if (ts > 0L && rdnsScore in 0..100) {
                out.add(
                    ZeppReadinessScore(
                        tsUtc = ts,
                        tzQuarterHours = tzQ,
                        readinessScore = rdnsScore,
                        physicalScore = if (phyScore <= 100) phyScore else null,
                        mentalScore = if (mentScore <= 100) mentScore else null,
                        sleepHrv = if (sleepHrv > 0) sleepHrv else null,
                        sleepRhr = if (sleepRhr in 30..240) sleepRhr else null
                    )
                )
            }
        }
        return out
    }

    /**
     * Parse standard Bluetooth SIG Heart Rate Measurement characteristic (`0x2A37`).
     * Supports both 8-bit and 16-bit BPM formats and optional RR intervals (1/1024 s).
     */
    data class BleHrsSample(val bpm: Int, val rrIntervalsMs: List<Int> = emptyList())

    fun decodeBleHeartRate0x2A37(raw: ByteArray): BleHrsSample? {
        if (raw.size < 2) return null
        val flags = raw[0].toInt() and 0xFF
        val is16Bit = (flags and 0x01) != 0
        val hasEnergyExpended = (flags and 0x08) != 0
        val hasRr = (flags and 0x10) != 0
        var pos = 1
        val bpm = if (is16Bit) {
            if (pos + 2 > raw.size) return null
            val v = (raw[pos].toInt() and 0xFF) or ((raw[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            v
        } else {
            val v = raw[pos].toInt() and 0xFF
            pos += 1
            v
        }
        if (hasEnergyExpended) {
            pos += 2
        }
        val rrList = mutableListOf<Int>()
        if (hasRr) {
            while (pos + 2 <= raw.size) {
                val rrRaw = (raw[pos].toInt() and 0xFF) or ((raw[pos + 1].toInt() and 0xFF) shl 8)
                pos += 2
                rrList.add(round(rrRaw * 1000.0 / 1024.0).toInt())
            }
        }
        return if (bpm in 30..240) BleHrsSample(bpm, rrList) else null
    }
}
