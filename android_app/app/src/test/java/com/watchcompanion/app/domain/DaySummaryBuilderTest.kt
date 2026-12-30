package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.dao.SleepSessionWithSegments
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.data.local.entity.Stress30mEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DaySummaryBuilderTest {
    private val date = "2026-12-05"

    private fun hr(slot: Int, bpm: Int) = HeartRate5mEntity(1L, MAC, date, slot, 0L, 0, bpm)

    private fun session(total: Int, deep: Int, rem: Int, light: Int, awake: Int) = SleepSessionWithSegments(
        SleepSessionEntity(
            sessionKey = "k", userId = 1L, sourceDeviceMac = MAC, localDate = date, isNap = false,
            startTsUtc = 1_796_400_000L, endTsUtc = 1_796_400_000L + total * 60L, tzOffsetMin = 0,
            totalMin = total, deepMin = deep, lightMin = light, remMin = rem, awakeMin = awake
        ),
        emptyList()
    )

    @Test
    fun emptyInputs_yieldNoTelemetryAndNoFabricatedZeros() {
        val s = DaySummaryBuilder.build(DayInputs(localDate = date))
        assertFalse(s.hasTelemetry)
        assertNull(s.energyCurrent)
        assertNull(s.restingHr)
        assertNull(s.steps)
        assertNull(s.stepsGoalPct)
        assertNull(s.spo2Avg)
        assertNull(s.hrv)
        assertNull(s.stress)
        assertNull(s.sleep)
    }

    @Test
    fun intradayOverlay_computesKpisFromRawRows() {
        val inputs = DayInputs(
            localDate = date,
            heartRate = listOf(hr(0, 50), hr(1, 52), hr(2, 54), hr(3, 90), hr(4, 130)),
            energy = listOf(
                EnergyScore5mEntity(1L, date, 0, 40, 0.0, "x", 0L),
                EnergyScore5mEntity(1L, date, 1, 82, 0.0, "x", 0L),
                EnergyScore5mEntity(1L, date, 2, 70, 0.0, "x", 0L)
            ),
            spo2 = listOf(
                Spo2HourlyEntity(1L, MAC, date, 0, 0L, 0, 94, 98),
                Spo2HourlyEntity(1L, MAC, date, 1, 0L, 0, 92, 96)
            ),
            stress = listOf(Stress30mEntity(1L, MAC, date, 0, 0L, 0, 20), Stress30mEntity(1L, MAC, date, 1, 0L, 0, 65)),
            stepsGoal = 10_000,
            activitySummaries = listOf(DailyActivitySummaryEntity(1L, MAC, date, 6420, 0, 0, 0, 0, 0L))
        )
        val s = DaySummaryBuilder.build(inputs)
        assertEquals(52, s.restingHr) // mean of lowest 3 (50,52,54)
        assertEquals(50, s.hrMin)
        assertEquals(130, s.hrMax)
        assertEquals(70, s.energyCurrent)
        assertEquals(82, s.energyPeak)
        assertEquals(RecoveryLabel.STEADY, s.recovery)
        assertEquals(95, s.spo2Avg) // midpoints 96 & 94
        assertEquals(92, s.spo2Min)
        assertEquals(65, s.stress)
        assertEquals(StressZone.MEDIUM, s.stressZone)
        assertEquals(6420, s.steps)
        assertEquals(64, s.stepsGoalPct)
    }

    @Test
    fun stepsPriority_summaryThenRollupThenActivity15m() {
        val rollup = DailyRollupEntity(userId = 1L, localDate = date, steps = 8000)
        val act = listOf(Activity15mEntity(1L, MAC, date, 0, 0L, 0, 300, 0, 0))
        val summary = listOf(DailyActivitySummaryEntity(1L, MAC, date, 5000, 0, 0, 0, 0, 0L))
        assertEquals(
            5000,
            DaySummaryBuilder.build(
                DayInputs(date, rollup = rollup, activity15m = act, activitySummaries = summary)
            ).steps
        )
        assertEquals(8000, DaySummaryBuilder.build(DayInputs(date, rollup = rollup, activity15m = act)).steps)
        assertEquals(300, DaySummaryBuilder.build(DayInputs(date, activity15m = act)).steps)
    }

    @Test
    fun rollupFallback_whenIntradayPruned() {
        val rollup = DailyRollupEntity(
            userId = 1L, localDate = date, restingHr = 58.4, hrMin = 50, hrMax = 140, spo2Min = 90, spo2Max = 98,
            hrvAvg = 41.0, stressAvg = 25.0, energyPeak = 90, energyEnd = 60
        )
        val s = DaySummaryBuilder.build(DayInputs(date, rollup = rollup))
        assertEquals(58, s.restingHr)
        assertEquals(94, s.spo2Avg)
        assertEquals(41, s.hrv)
        assertEquals(StressZone.RELAXED, s.stressZone)
        assertEquals(60, s.energyCurrent)
        assertEquals(90, s.energyPeak)
    }

    @Test
    fun dailyNoteSleepOverridesWatchTotalButKeepsStages() {
        val note = DailyNoteEntity(
            userId = 1L,
            localDate = date,
            actualSleepStart = "23:30",
            actualSleepEnd = "07:00",
            actualSleepQuality = 4,
            createdUtc = 0L,
            updatedUtc = 0L
        )
        val s = DaySummaryBuilder.build(
            DayInputs(
                date,
                sleep = listOf(session(total = 400, deep = 80, rem = 90, light = 200, awake = 30)),
                note = note
            )
        ).sleep!!
        assertEquals(450, s.totalMin)
        assertEquals("23:30", s.bedtime)
        assertEquals("07:00", s.wakeTime)
        assertEquals(80, s.deepMin)
        assertTrue(s.isGroundTruth)
        assertEquals(4, s.quality)
    }

    @Test
    fun partialDailyNoteSleepOverride_combinesWithWatchBoundary() {
        // Watch session: 2026-12-04T23:00:00Z -> 2026-12-05T06:00:00Z (420m)
        val watchStartUtc = 1_796_425_200L // 2026-12-04 23:00:00 UTC
        val watchSession = SleepSessionWithSegments(
            SleepSessionEntity(
                sessionKey = "k-partial",
                userId = 1L,
                sourceDeviceMac = MAC,
                localDate = date,
                isNap = false,
                startTsUtc = watchStartUtc,
                endTsUtc = watchStartUtc + 420 * 60L,
                tzOffsetMin = 0,
                totalMin = 420,
                deepMin = 80,
                lightMin = 220,
                remMin = 90,
                awakeMin = 30
            ),
            emptyList()
        )
        // Only wake time overridden to 07:30 -> 23:00..07:30 = 510m
        val wakeOnlyNote = DailyNoteEntity(
            userId = 1L,
            localDate = date,
            actualSleepEnd = "07:30",
            createdUtc = 0L,
            updatedUtc = 0L
        )
        val wakeResolved = DaySummaryBuilder.build(
            DayInputs(date, sleep = listOf(watchSession), note = wakeOnlyNote)
        ).sleep!!
        assertEquals(510, wakeResolved.totalMin)
        assertEquals("23:00", wakeResolved.bedtime)
        assertEquals("07:30", wakeResolved.wakeTime)
        assertEquals(80, wakeResolved.deepMin)
        assertTrue(wakeResolved.isGroundTruth)

        // Only bedtime overridden to 22:15 -> 22:15..06:00 = 465m
        val bedOnlyNote = DailyNoteEntity(
            userId = 1L,
            localDate = date,
            actualSleepStart = "22:15",
            createdUtc = 0L,
            updatedUtc = 0L
        )
        val bedResolved = DaySummaryBuilder.build(
            DayInputs(date, sleep = listOf(watchSession), note = bedOnlyNote)
        ).sleep!!
        assertEquals(465, bedResolved.totalMin)
        assertEquals("22:15", bedResolved.bedtime)
        assertEquals("06:00", bedResolved.wakeTime)
        assertTrue(bedResolved.isGroundTruth)
    }

    @Test
    fun watchSleepWithoutNote_isNotGroundTruth() {
        val s = DaySummaryBuilder.build(DayInputs(date, sleep = listOf(session(400, 80, 90, 200, 30)))).sleep!!
        assertEquals(400, s.totalMin)
        assertFalse(s.isGroundTruth)
    }

    @Test
    fun overlappingSleepSessions_areDeduplicatedUsingMaxDuration() {
        val startA = 1_796_436_180L // 02:03 UTC
        val sessionA = SleepSessionWithSegments(
            SleepSessionEntity(
                sessionKey = "k-a", userId = 1L, sourceDeviceMac = "AA:BB:CC:DD:EE:01", localDate = date,
                isNap = false, startTsUtc = startA, endTsUtc = startA + 610 * 60L, tzOffsetMin = 0,
                totalMin = 610, deepMin = 70, lightMin = 380, remMin = 136, awakeMin = 24
            ),
            emptyList()
        )
        val sessionB = SleepSessionWithSegments(
            SleepSessionEntity(
                sessionKey = "k-b", userId = 1L, sourceDeviceMac = "AA:BB:CC:DD:EE:02", localDate = date,
                isNap = false, startTsUtc = startA + 120L, endTsUtc = startA + 615 * 60L, tzOffsetMin = 0,
                totalMin = 611, deepMin = 71, lightMin = 380, remMin = 138, awakeMin = 22
            ),
            emptyList()
        )
        val s = DaySummaryBuilder.build(DayInputs(date, sleep = listOf(sessionA, sessionB))).sleep!!
        assertEquals(611, s.totalMin)
        assertEquals(71, s.deepMin)
        assertEquals(138, s.remMin)
        assertEquals(380, s.lightMin)
        assertEquals(22, s.awakeMin)
    }

    @Test
    fun nonOverlappingSleepSessions_areSummed() {
        val startA = 1_796_425_200L // 23:00 UTC
        val sessionA = SleepSessionWithSegments(
            SleepSessionEntity(
                sessionKey = "k-1", userId = 1L, sourceDeviceMac = MAC, localDate = date,
                isNap = false, startTsUtc = startA, endTsUtc = startA + 200 * 60L, tzOffsetMin = 0,
                totalMin = 200, deepMin = 50, lightMin = 110, remMin = 30, awakeMin = 10
            ),
            emptyList()
        )
        val startB = startA + 260 * 60L // 60m awake gap
        val sessionB = SleepSessionWithSegments(
            SleepSessionEntity(
                sessionKey = "k-2", userId = 1L, sourceDeviceMac = MAC, localDate = date,
                isNap = false, startTsUtc = startB, endTsUtc = startB + 180 * 60L, tzOffsetMin = 0,
                totalMin = 180, deepMin = 30, lightMin = 90, remMin = 50, awakeMin = 10
            ),
            emptyList()
        )
        val s = DaySummaryBuilder.build(DayInputs(date, sleep = listOf(sessionA, sessionB))).sleep!!
        assertEquals(380, s.totalMin)
        assertEquals(80, s.deepMin)
        assertEquals(80, s.remMin)
    }

    @Test
    fun stressZonesMatchCoreThresholds() {
        assertEquals(StressZone.RELAXED, StressZone.forValue(29))
        assertEquals(StressZone.NORMAL, StressZone.forValue(30))
        assertEquals(StressZone.MEDIUM, StressZone.forValue(60))
        assertEquals(StressZone.HIGH, StressZone.forValue(80))
    }

    private companion object {
        const val MAC = "AA:BB:CC:DD:EE:FF"
    }
}
