package com.watchcompanion.app.ble.protocol

import java.time.LocalDate

/**
 * Heart rate (`0x15` 5-min, `0x28` manual) codecs matching `core/src/core/protocol/heart_rate.py`.
 */
object HeartRateCodec {
    private const val MIN_VALID_BPM = 30
    private const val MAX_VALID_BPM = 240
    private const val MINUTES_PER_DAY = 1440

    fun buildHrHistoryPayload(targetDate: LocalDate, tzOffsetMin: Int): ByteArray =
        u32LeBytes(WatchTimestamps.localMidnightQueryTs(targetDate, tzOffsetMin))

    fun buildManualHrBigDataPayload(allDays: Boolean = true): ByteArray =
        byteArrayOf(if (allDays) 0xFF.toByte() else 0x00)

    fun parseManualHrBigData(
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
        val bodyCount = (payload.size - 1) / 3
        val valid = ArrayList<ParsedPointMeasurement>(bodyCount)
        var skipped = 0
        for (i in 0 until bodyCount) {
            val base = 1 + i * 3
            val minuteOfDay = payload.u16Le(base)
            val bpm = payload.u8(base + 2)
            if (bpm !in MIN_VALID_BPM..MAX_VALID_BPM || minuteOfDay >= MINUTES_PER_DAY) {
                skipped++
            } else {
                val tsUtc = WatchTimestamps.slotToUtcSeconds(targetDate, minuteOfDay, 1, tzOffsetMin)
                valid += ParsedPointMeasurement(
                    deviceMac = deviceMac,
                    metricType = "hr",
                    measuredTsUtc = tsUtc,
                    tzOffsetMin = tzOffsetMin,
                    value = bpm.toDouble(),
                    source = "manual_history"
                )
            }
        }
        return CollectorResult(valid, fetchedRaw = bodyCount, skippedInvalid = skipped)
    }
}

class HeartRate5mCollector(
    private val deviceMac: String,
    private val targetDate: LocalDate,
    private val dayOffset: Int,
    private val tzOffsetMin: Int
) {
    private var totalPackets: Int = 0
    private var intervalMin: Int = DEFAULT_INTERVAL_MIN
    private val rawSamples = ArrayList<Int>(MAX_DAILY_SLOTS)

    fun feed(payload14: ByteArray): Boolean {
        val idx = payload14.u8(0)
        return when {
            idx == 0xFF -> false
            idx == 0x00 -> {
                totalPackets = payload14.u8(1)
                intervalMin = payload14.u8(2).let { if (it == 0) DEFAULT_INTERVAL_MIN else it }
                true
            }
            idx == 0x01 -> {
                for (i in 5 until Packet16.MAX_PAYLOAD_SIZE) {
                    rawSamples += payload14.u8(i)
                }
                totalPackets == 0 || idx != totalPackets - 1
            }
            else -> {
                for (i in 1 until Packet16.MAX_PAYLOAD_SIZE) {
                    rawSamples += payload14.u8(i)
                }
                val reachedEnd = (totalPackets > 0 && idx == totalPackets - 1) ||
                    (dayOffset == 0 && idx == TODAY_LAST_PACKET_INDEX)
                !reachedEnd
            }
        }
    }

    fun finalizeResult(): CollectorResult<ParsedHeartRate5m> {
        val clipped = rawSamples.take(MAX_DAILY_SLOTS)
        val dateIso = targetDate.toString()
        val valid = ArrayList<ParsedHeartRate5m>(clipped.size)
        var skipped = 0
        clipped.forEachIndexed { slot, bpm ->
            if (bpm !in MIN_VALID_BPM..MAX_VALID_BPM) {
                skipped++
            } else {
                valid += ParsedHeartRate5m(
                    deviceMac = deviceMac,
                    localDate = dateIso,
                    slotIndex = slot,
                    bucketTsUtc = WatchTimestamps.slotToUtcSeconds(targetDate, slot, intervalMin, tzOffsetMin),
                    tzOffsetMin = tzOffsetMin,
                    bpm = bpm
                )
            }
        }
        return CollectorResult(valid, fetchedRaw = clipped.size, skippedInvalid = skipped)
    }

    private companion object {
        const val DEFAULT_INTERVAL_MIN = 5
        const val MAX_DAILY_SLOTS = 288
        const val TODAY_LAST_PACKET_INDEX = 23
        const val MIN_VALID_BPM = 30
        const val MAX_VALID_BPM = 240
    }
}

/**
 * Activity (`0x48` daily totals & `0x43` 15-min buckets) codecs matching `core/src/core/protocol/activity.py`.
 */
object ActivityCodec {
    private const val SECONDS_PER_MINUTE = 60

    fun parseTodayTotals(
        deviceMac: String,
        payload14: ByteArray,
        localDate: LocalDate,
        updatedUtc: Long
    ): ParsedDailySummary {
        require(payload14.size >= Packet16.MAX_PAYLOAD_SIZE) { "Expected 14-byte today totals payload" }
        return ParsedDailySummary(
            deviceMac = deviceMac,
            localDate = localDate.toString(),
            totalSteps = payload14.u24Be(0),
            runningSteps = payload14.u24Be(3),
            calories = payload14.u24Be(6),
            distanceM = payload14.u24Be(9),
            activeSeconds = payload14.u16Be(12) * SECONDS_PER_MINUTE,
            updatedUtc = updatedUtc
        )
    }

    fun buildStepDetailsPayload(dayOffset: Int): ByteArray =
        byteArrayOf((dayOffset and 0xFF).toByte(), 0x0F, 0x00, 0x5F, 0x01)
}

class StepDetailsCollector(private val deviceMac: String, private val tzOffsetMin: Int) {
    private var pktCount = 0
    private var calX10 = false
    private var fetchedRaw = 0
    private var skippedInvalid = 0
    private val records = ArrayList<ParsedActivity15m>()

    fun feed(payload14: ByteArray): Boolean {
        val first = payload14.u8(0)
        if (pktCount == 0 && first == 0xFF) return false
        if (pktCount == 0 && first == 0xF0) {
            calX10 = payload14.u8(2) == 1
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
        val calories = payload14.u16Le(6) * (if (calX10) 10 else 1)
        val steps = payload14.u16Le(8)
        val distanceM = payload14.u16Le(10)

        val recDate = runCatching { LocalDate.of(year, month, day) }.getOrNull()
        if (recDate != null && slot in 0..MAX_ACTIVITY_SLOT) {
            records += ParsedActivity15m(
                deviceMac = deviceMac,
                localDate = recDate.toString(),
                slotIndex = slot,
                bucketTsUtc = WatchTimestamps.slotToUtcSeconds(recDate, slot, SLOT_MINUTES, tzOffsetMin),
                tzOffsetMin = tzOffsetMin,
                steps = steps,
                calories = calories,
                distanceM = distanceM
            )
        } else {
            skippedInvalid++
        }

        pktCount++
        return pktIdx != totalPkts - 1
    }

    fun result(): CollectorResult<ParsedActivity15m> =
        CollectorResult(records.toList(), fetchedRaw = fetchedRaw, skippedInvalid = skippedInvalid)

    private companion object {
        const val MAX_ACTIVITY_SLOT = 95
        const val SLOT_MINUTES = 15
    }
}

/**
 * Shared 30-min multi-packet collector for Stress (`0x37`) and HRV (`0x39`).
 * Mirrors `core/src/core/protocol/stress_hrv.py`.
 */
class Series30mCollector(private val requestedDayOffset: Int) {
    var respDayOffset: Int = requestedDayOffset
        private set
    private var totalPackets: Int = 0
    private var intervalMin: Int = DEFAULT_INTERVAL_MIN
    private val rawValues = ArrayList<Int>(MAX_SLOTS)

    fun feed(payload14: ByteArray): Boolean {
        val idx = payload14.u8(0)
        return when (idx) {
            0xFF -> false
            0x00 -> {
                totalPackets = payload14.u8(1)
                intervalMin = payload14.u8(2).let { if (it == 0) DEFAULT_INTERVAL_MIN else it }
                true
            }
            0x01 -> {
                respDayOffset = payload14.u8(1)
                for (i in 2 until Packet16.MAX_PAYLOAD_SIZE) {
                    rawValues += payload14.u8(i)
                }
                totalPackets == 0 || idx != totalPackets - 1
            }
            else -> {
                for (i in 1 until Packet16.MAX_PAYLOAD_SIZE) {
                    rawValues += payload14.u8(i)
                }
                !(totalPackets > 0 && idx == totalPackets - 1)
            }
        }
    }

    fun toStressRecords(deviceMac: String, anchorDate: LocalDate, tzOffsetMin: Int): CollectorResult<ParsedStress30m> {
        val maxSlots = minOf(MAX_SLOTS, maxOf(1, MINUTES_PER_DAY / intervalMin))
        val clipped = rawValues.take(maxSlots)
        val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, respDayOffset)
        val dateIso = targetDate.toString()
        val valid = ArrayList<ParsedStress30m>(clipped.size)
        var skipped = 0
        clipped.forEachIndexed { slot, value ->
            if (value !in 1..MAX_STRESS) {
                skipped++
            } else {
                valid += ParsedStress30m(
                    deviceMac = deviceMac,
                    localDate = dateIso,
                    slotIndex = slot,
                    bucketTsUtc = WatchTimestamps.slotToUtcSeconds(targetDate, slot, intervalMin, tzOffsetMin),
                    tzOffsetMin = tzOffsetMin,
                    stressValue = value
                )
            }
        }
        return CollectorResult(valid, fetchedRaw = clipped.size, skippedInvalid = skipped)
    }

    fun toHrvRecords(deviceMac: String, anchorDate: LocalDate, tzOffsetMin: Int): CollectorResult<ParsedHrv30m> {
        val maxSlots = minOf(MAX_SLOTS, maxOf(1, MINUTES_PER_DAY / intervalMin))
        val clipped = rawValues.take(maxSlots)
        val targetDate = WatchTimestamps.dateForDayOffset(anchorDate, respDayOffset)
        val dateIso = targetDate.toString()
        val valid = ArrayList<ParsedHrv30m>(clipped.size)
        var skipped = 0
        clipped.forEachIndexed { slot, value ->
            if (value !in 1..MAX_HRV_MS) {
                skipped++
            } else {
                valid += ParsedHrv30m(
                    deviceMac = deviceMac,
                    localDate = dateIso,
                    slotIndex = slot,
                    bucketTsUtc = WatchTimestamps.slotToUtcSeconds(targetDate, slot, intervalMin, tzOffsetMin),
                    tzOffsetMin = tzOffsetMin,
                    hrvMs = value
                )
            }
        }
        return CollectorResult(valid, fetchedRaw = clipped.size, skippedInvalid = skipped)
    }

    companion object {
        private const val DEFAULT_INTERVAL_MIN = 30
        private const val MAX_SLOTS = 48
        private const val MINUTES_PER_DAY = 1440
        private const val MAX_STRESS = 100
        private const val MAX_HRV_MS = 255

        fun buildHistoryPayload(dayOffset: Int): ByteArray = byteArrayOf((dayOffset and 0xFF).toByte())
    }
}
