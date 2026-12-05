package com.watchcompanion.app.ble.protocol

import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Sleep (`0x27` BigData, `0x3E` Naps, `0x44` Legacy 15-min) and SpO2 (`0x2A` hourly, `0x49` manual) codecs.
 * Mirrors `core/src/core/protocol/{sleep,spo2}.py` and `X6/K.java` / `e8/H1.java`.
 */
object SleepCodec {
    private const val SECONDS_PER_MINUTE = 60L
    private const val MIN_BLOCK_LEN = 6
    private const val MIN_LEGACY_SLEEP_MIN = 30

    fun buildSleepBigDataPayload(allDays: Boolean = true): ByteArray =
        byteArrayOf(if (allDays) 0xFF.toByte() else 0x00, 0x01)

    fun buildLegacySleepPayload(dayOffset: Int): ByteArray =
        byteArrayOf((dayOffset and 0xFF).toByte(), 0x0F, 0x00, 0x5F)

    fun parseSleepBigData(
        deviceMac: String,
        payload: ByteArray,
        anchorDate: LocalDate,
        tzOffsetMin: Int,
        isNap: Boolean = false
    ): CollectorResult<ParsedSleepSession> {
        if (payload.size < 2) {
            return CollectorResult(emptyList(), fetchedRaw = 0, skippedInvalid = 0)
        }
        val tzOffset = ZoneOffset.ofTotalSeconds(tzOffsetMin * SECONDS_PER_MINUTE.toInt())
        val protocolVersion = if (isNap) "bigdata_0x3e" else "bigdata_0x27"
        val ctx = SleepDecodeContext(
            anchorDate = anchorDate,
            tzOffsetMin = tzOffsetMin,
            tzOffset = tzOffset,
            isNap = isNap,
            protocolVersion = protocolVersion
        )
        val sessions = ArrayList<ParsedSleepSession>()
        var fetchedRaw = 0
        var skipped = 0
        var pos = 1

        while (pos + 2 <= payload.size) {
            val dayOffset = payload.u8(pos)
            val dataLen = payload.u8(pos + 1)
            val blockLen = dataLen + 2
            if (pos + blockLen > payload.size || blockLen < MIN_BLOCK_LEN) break

            val block = payload.copyOfRange(pos, pos + blockLen)
            pos += blockLen
            fetchedRaw++

            val session = parseSingleBigDataBlock(
                deviceMac = deviceMac,
                block = block,
                dayOffset = dayOffset,
                ctx = ctx
            )
            if (session == null) {
                skipped++
            } else {
                sessions += session
            }
        }
        return CollectorResult(sessions, fetchedRaw = fetchedRaw, skippedInvalid = skipped)
    }

    private data class SleepDecodeContext(
        val anchorDate: LocalDate,
        val tzOffsetMin: Int,
        val tzOffset: ZoneOffset,
        val isNap: Boolean,
        val protocolVersion: String
    )

    private fun parseSingleBigDataBlock(
        deviceMac: String,
        block: ByteArray,
        dayOffset: Int,
        ctx: SleepDecodeContext
    ): ParsedSleepSession? {
        val anchorDate = ctx.anchorDate
        val tzOffsetMin = ctx.tzOffsetMin
        val tzOffset = ctx.tzOffset
        val isNap = ctx.isNap
        val protocolVersion = ctx.protocolVersion
        val endMin = block.u16Le(4)
        val rawPairs = ArrayList<Pair<Int, Int>>()
        var i = 6
        while (i + 1 < block.size) {
            rawPairs += block.u8(i) to block.u8(i + 1)
            i += 2
        }
        val totalMin = rawPairs.sumOf { it.second }
        if (totalMin <= 0) return null

        val wakeDate = WatchTimestamps.dateForDayOffset(anchorDate, dayOffset)
        val endInstant = wakeDate.atStartOfDay().toInstant(tzOffset).plusSeconds(endMin.toLong() * SECONDS_PER_MINUTE)
        val startInstant = endInstant.minusSeconds(totalMin.toLong() * SECONDS_PER_MINUTE)
        val startTs = startInstant.epochSecond
        val endTs = endInstant.epochSecond
        if (endTs < startTs) return null

        val segments = ArrayList<ParsedSleepSegment>(rawPairs.size)
        var cursorTs = startTs
        var deepMin = 0
        var lightMin = 0
        var remMin = 0
        var awakeMin = 0

        rawPairs.forEachIndexed { seqIdx, (stageCode, dur) ->
            val stageName = if (isNap && stageCode != 0) {
                "nap"
            } else {
                BleConstants.SLEEP_STAGE_NAMES[stageCode] ?: "light"
            }
            when (stageName) {
                "deep" -> deepMin += dur
                "light" -> lightMin += dur
                "rem" -> remMin += dur
                "awake" -> awakeMin += dur
            }
            segments += ParsedSleepSegment(
                seqIndex = seqIdx,
                stage = stageName,
                rawStageCode = stageCode,
                startTsUtc = cursorTs,
                durationMin = dur
            )
            cursorTs += dur.toLong() * SECONDS_PER_MINUTE
        }

        return ParsedSleepSession(
            deviceMac = deviceMac,
            localDate = wakeDate.toString(),
            isNap = isNap,
            startTsUtc = startTs,
            endTsUtc = endTs,
            tzOffsetMin = tzOffsetMin,
            totalMin = totalMin,
            deepMin = deepMin,
            lightMin = lightMin,
            remMin = remMin,
            awakeMin = awakeMin,
            protocolVersion = protocolVersion,
            segmentsSha256 = computeSegmentsSha256(segments),
            segments = segments
        )
    }

    internal fun computeSegmentsSha256(segments: List<ParsedSleepSegment>): String {
        val jsonArray = segments.joinToString(prefix = "[", postfix = "]", separator = ",") { seg ->
            "[${seg.seqIndex},\"${seg.stage}\",${seg.rawStageCode},${seg.startTsUtc},${seg.durationMin}]"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(jsonArray.toByteArray(Charsets.UTF_8))
        return digest.toHexString()
    }

    internal fun minLegacySleepMinutes(): Int = MIN_LEGACY_SLEEP_MIN
}

/**
 * Multi-packet collector for legacy `0x44` 15-min sleep epochs (`X6/K.java`, `e8/H1.java`).
 */
class LegacySleepCollector(private val deviceMac: String, private val tzOffsetMin: Int) {
    private var pktCount = 0
    private var fetchedRaw = 0
    private var skippedInvalid = 0
    private val epochs = ArrayList<LegacyEpoch>()

    private data class LegacyEpoch(
        val date: LocalDate,
        val slot: Int,
        val stage: String,
        val rawCode: Int,
        val durationMin: Int
    )

    fun feed(payload14: ByteArray): Boolean {
        val first = payload14.u8(0)
        if (pktCount == 0 && first == 0xFF) return false
        if (pktCount == 0 && first == 0xF0) {
            pktCount++
            return true
        }

        fetchedRaw++
        val year = BcdCodec.fromBcd(first) + 2000
        val month = BcdCodec.fromBcd(payload14.u8(1))
        val day = BcdCodec.fromBcd(payload14.u8(2))
        val slot = payload14.u8(3)
        val pktIdx = payload14.u8(4)
        val totalPkts = payload14.u8(5)
        val sleepType = payload14.u8(6)
        val rawDur = payload14.u8(7).let { if (it in 1..SLOT_MINUTES) it else SLOT_MINUTES }
        val motionScore = payload14.u8(8)

        val date = runCatching { LocalDate.of(year, month, day) }.getOrNull()
        if (date != null && slot in 0..MAX_SLOT_INDEX) {
            val stage = when {
                sleepType == LEGACY_AWAKE_TYPE -> "awake"
                motionScore <= DEEP_MOTION_THRESHOLD -> "deep"
                else -> "light"
            }
            epochs += LegacyEpoch(date = date, slot = slot, stage = stage, rawCode = sleepType, durationMin = rawDur)
        } else {
            skippedInvalid++
        }

        pktCount++
        return pktIdx != totalPkts - 1
    }

    fun finalizeResult(): CollectorResult<ParsedSleepSession> {
        if (epochs.isEmpty()) {
            return CollectorResult(emptyList(), fetchedRaw = fetchedRaw, skippedInvalid = skippedInvalid)
        }
        val sorted = epochs.sortedWith(compareBy<LegacyEpoch> { it.date }.thenBy { it.slot })
        val totalMin = sorted.sumOf { it.durationMin }
        if (totalMin <= SleepCodec.minLegacySleepMinutes()) {
            return CollectorResult(emptyList(), fetchedRaw = fetchedRaw, skippedInvalid = skippedInvalid + 1)
        }

        val wakeDate = sorted.last().date
        val firstEpoch = sorted.first()
        val startTs = WatchTimestamps.slotToUtcSeconds(firstEpoch.date, firstEpoch.slot, SLOT_MINUTES, tzOffsetMin)
        val coalesced = coalesceEpochs(sorted, startTs)
        val deepMin = coalesced.filter { it.stage == "deep" }.sumOf { it.durationMin }
        val lightMin = coalesced.filter { it.stage == "light" }.sumOf { it.durationMin }
        val awakeMin = coalesced.filter { it.stage == "awake" }.sumOf { it.durationMin }
        val endTs = startTs + totalMin.toLong() * SECONDS_PER_MINUTE

        val session = ParsedSleepSession(
            deviceMac = deviceMac,
            localDate = wakeDate.toString(),
            isNap = false,
            startTsUtc = startTs,
            endTsUtc = endTs,
            tzOffsetMin = tzOffsetMin,
            totalMin = totalMin,
            deepMin = deepMin,
            lightMin = lightMin,
            remMin = 0,
            awakeMin = awakeMin,
            protocolVersion = "legacy_0x44",
            segmentsSha256 = SleepCodec.computeSegmentsSha256(coalesced),
            segments = coalesced
        )
        return CollectorResult(listOf(session), fetchedRaw = fetchedRaw, skippedInvalid = skippedInvalid)
    }

    private fun coalesceEpochs(sorted: List<LegacyEpoch>, startTs: Long): List<ParsedSleepSegment> {
        val out = ArrayList<ParsedSleepSegment>()
        var cursorTs = startTs
        for (ep in sorted) {
            val prev = out.lastOrNull()
            if (prev != null && prev.stage == ep.stage) {
                out[out.lastIndex] = prev.copy(durationMin = prev.durationMin + ep.durationMin)
            } else {
                out += ParsedSleepSegment(
                    seqIndex = out.size,
                    stage = ep.stage,
                    rawStageCode = ep.rawCode,
                    startTsUtc = cursorTs,
                    durationMin = ep.durationMin
                )
            }
            cursorTs += ep.durationMin.toLong() * SECONDS_PER_MINUTE
        }
        return out
    }

    private companion object {
        const val SLOT_MINUTES = 15
        const val MAX_SLOT_INDEX = 95
        const val DEEP_MOTION_THRESHOLD = 50
        const val LEGACY_AWAKE_TYPE = 6
        const val SECONDS_PER_MINUTE = 60L
    }
}

/**
 * SpO2 BigData codecs (`0x2A` hourly min/max & `0x49` manual readings).
 * Mirrors `core/src/core/protocol/spo2.py`.
 */
object Spo2Codec {
    private const val DAY_RECORD_BYTES = 49
    private const val HOURS_PER_DAY = 24
    private const val MIN_VALID_SPO2 = 70
    private const val MAX_VALID_SPO2 = 100
    private const val MINUTES_PER_DAY = 1440

    fun buildBigDataQueryPayload(allDays: Boolean = true): ByteArray = byteArrayOf(if (allDays) 0xFF.toByte() else 0x00)

    fun parseHourlySpo2(
        deviceMac: String,
        payload: ByteArray,
        anchorDate: LocalDate,
        tzOffsetMin: Int
    ): CollectorResult<ParsedSpo2Hourly> {
        val numDays = payload.size / DAY_RECORD_BYTES
        val valid = ArrayList<ParsedSpo2Hourly>(numDays * HOURS_PER_DAY)
        var fetchedRaw = 0
        var skipped = 0

        for (d in 0 until numDays) {
            val base = d * DAY_RECORD_BYTES
            val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, payload.u8(base))
            for (hour in 0 until HOURS_PER_DAY) {
                val maxV = payload.u8(base + 1 + hour * 2)
                val minV = payload.u8(base + 2 + hour * 2)
                fetchedRaw++
                val entry = parseHourlySpo2Slot(deviceMac, targetDate, hour, tzOffsetMin, minV, maxV)
                if (entry == null) {
                    skipped++
                } else {
                    valid += entry
                }
            }
        }
        return CollectorResult(valid, fetchedRaw = fetchedRaw, skippedInvalid = skipped)
    }

    private fun parseHourlySpo2Slot(
        deviceMac: String,
        targetDate: LocalDate,
        hour: Int,
        tzOffsetMin: Int,
        minV: Int,
        maxV: Int
    ): ParsedSpo2Hourly? {
        if (maxV == 0 && minV == 0) return null
        val lo = if (minV > 0 && maxV > 0) minOf(minV, maxV) else maxOf(minV, maxV)
        val hi = maxOf(minV, maxV)
        if (lo !in MIN_VALID_SPO2..MAX_VALID_SPO2 || hi !in MIN_VALID_SPO2..MAX_VALID_SPO2) return null
        return ParsedSpo2Hourly(
            deviceMac = deviceMac,
            localDate = targetDate.toString(),
            hourIndex = hour,
            bucketTsUtc = WatchTimestamps.slotToUtcSeconds(targetDate, hour, 60, tzOffsetMin),
            tzOffsetMin = tzOffsetMin,
            minSpo2 = lo,
            maxSpo2 = hi
        )
    }

    fun parseManualSpo2(
        deviceMac: String,
        payload: ByteArray,
        anchorDate: LocalDate,
        tzOffsetMin: Int
    ): CollectorResult<ParsedPointMeasurement> {
        if (payload.size < 4) {
            return CollectorResult(emptyList(), fetchedRaw = 0, skippedInvalid = 0)
        }
        val dayOffset = payload.u8(0)
        val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, dayOffset)
        val count = (payload.size - 1) / 3
        val valid = ArrayList<ParsedPointMeasurement>(count)
        var skipped = 0

        for (i in 0 until count) {
            val base = 1 + i * 3
            val minuteOfDay = payload.u16Le(base)
            val spo2 = payload.u8(base + 2)
            if (spo2 !in MIN_VALID_SPO2..MAX_VALID_SPO2 || minuteOfDay >= MINUTES_PER_DAY) {
                skipped++
            } else {
                valid += ParsedPointMeasurement(
                    deviceMac = deviceMac,
                    metricType = "spo2",
                    measuredTsUtc = WatchTimestamps.slotToUtcSeconds(targetDate, minuteOfDay, 1, tzOffsetMin),
                    tzOffsetMin = tzOffsetMin,
                    value = spo2.toDouble(),
                    source = "manual_history"
                )
            }
        }
        return CollectorResult(valid, fetchedRaw = count, skippedInvalid = skipped)
    }
}
