package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BodyMetricsCalculatorTest {
    @Test
    fun unitFormatter_kgAndLbRoundTripWithinTolerance() {
        val kg = 72.4
        val lb = UnitFormatter.kgToLb(kg)
        assertEquals(159.61, lb, 0.05)
        assertEquals(kg, UnitFormatter.lbToKg(lb), 0.001)
        assertEquals("72.4 kg", UnitFormatter.formatWeight(kg, UnitSystem.METRIC))
        assertEquals("159.6 lb", UnitFormatter.formatWeight(kg, UnitSystem.IMPERIAL))
    }

    @Test
    fun unitFormatter_cmAndFeetInchesHandlesCarryOverCleanly() {
        val exactSixFeetCm = UnitFormatter.feetInchesToCm(6, 0.0)
        assertEquals(182.88, exactSixFeetCm, 0.001)
        val fi60 = UnitFormatter.cmToFeetInches(182.88)
        assertEquals(FeetInches(6, 0.0), fi60)
        assertEquals("6'0\"", UnitFormatter.formatHeight(182.88, UnitSystem.IMPERIAL))

        val fi510 = UnitFormatter.cmToFeetInches(177.8)
        assertEquals(FeetInches(5, 10.0), fi510)
        assertEquals("5'10\"", UnitFormatter.formatHeight(177.8, UnitSystem.IMPERIAL))
        assertEquals("177.8 cm", UnitFormatter.formatHeight(177.8, UnitSystem.METRIC))

        // 182.80 cm -> 71.97 in -> rounds to 72.0 in -> must carry into 6'0", never 5'12.0"
        val carryOver = UnitFormatter.cmToFeetInches(182.80)
        assertEquals(FeetInches(6, 0.0), carryOver)
    }

    @Test
    fun bmiCalculator_respectsWhoBoundariesAndInvalidInputs() {
        assertNull(BodyMetricsCalculator.computeBmi(null, 175.0))
        assertNull(BodyMetricsCalculator.computeBmi(70.0, null))
        assertNull(BodyMetricsCalculator.computeBmi(0.0, 175.0))
        assertNull(BodyMetricsCalculator.computeBmi(70.0, 0.0))
        assertNull(BodyMetricsCalculator.classifyBmi(null))

        assertEquals(22.9, BodyMetricsCalculator.computeBmi(70.0, 175.0))
        assertEquals(BmiCategory.UNDERWEIGHT, BodyMetricsCalculator.classifyBmi(18.4))
        assertEquals(BmiCategory.NORMAL, BodyMetricsCalculator.classifyBmi(18.5))
        assertEquals(BmiCategory.NORMAL, BodyMetricsCalculator.classifyBmi(24.9))
        assertEquals(BmiCategory.OVERWEIGHT, BodyMetricsCalculator.classifyBmi(25.0))
        assertEquals(BmiCategory.OVERWEIGHT, BodyMetricsCalculator.classifyBmi(29.9))
        assertEquals(BmiCategory.OBESE, BodyMetricsCalculator.classifyBmi(30.0))
    }

    @Test
    fun weightDelta30d_computesWithOlderAnchorAndSparseFallback() {
        assertNull(BodyMetricsCalculator.computeWeightDelta30dKg(emptyList()))
        assertNull(
            BodyMetricsCalculator.computeWeightDelta30dKg(
                listOf(weight("w1", "2026-12-05", 72.4, 1_000L))
            )
        )

        // Anchor on/before latest - 30d exists (2026-11-04 <= 2026-11-05)
        val withAnchor = listOf(
            weight("w3", "2026-12-05", 72.4, 3_000L),
            weight("w2", "2026-11-20", 72.8, 2_000L),
            weight("w1", "2026-11-04", 73.0, 1_000L),
            weight("w0", "2026-10-15", 74.0, 500L)
        )
        assertEquals(-0.6, BodyMetricsCalculator.computeWeightDelta30dKg(withAnchor))

        // No reading <= 30d ago: falls back to earliest reading within window
        val sparse = listOf(
            weight("w2", "2026-12-05", 72.4, 2_000L),
            weight("w1", "2026-11-25", 73.1, 1_000L)
        )
        assertEquals(-0.7, BodyMetricsCalculator.computeWeightDelta30dKg(sparse))
    }

    @Test
    fun buildWeightTrend_collapsesSameDayAndComputes7DayRollingAverage() {
        // Ordered DESC by date/measured_ts_utc, matching BodyLogDao.observeWeightLogs
        val entriesDesc = listOf(
            weight("d4-pm", "2026-12-05", 72.0, 400L),
            weight("d4-am", "2026-12-05", 72.4, 350L),
            weight("d3", "2026-12-03", 73.0, 300L),
            weight("d1", "2026-11-26", 74.0, 100L)
        )

        val trend = BodyMetricsCalculator.buildWeightTrend(entriesDesc)
        assertEquals(3, trend.size)
        // Ascending dates
        assertEquals("2026-11-26", trend[0].localDate)
        assertEquals(74.0, trend[0].rolling7dAvgKg)

        // 2026-12-03 is 7 days after 2026-11-26 -> window [Nov 27..Dec 3] only includes Dec 3
        assertEquals("2026-12-03", trend[1].localDate)
        assertEquals(73.0, trend[1].rolling7dAvgKg)

        // 2026-12-05 collapses to latest reading (72.0) and averages [Nov 29..Dec 5] = (73.0 + 72.0)/2
        assertEquals("2026-12-05", trend[2].localDate)
        assertEquals(72.0, trend[2].weightKg)
        assertEquals(72.5, trend[2].rolling7dAvgKg)
    }

    @Test
    fun dailyNoteCodec_roundTripsNapsAndTagsAndSurvivesMalformedJson() {
        val naps = listOf(NapWindow(start = "14:00", end = "14:30", note = "Power nap"))
        val encodedNaps = DailyNoteCodec.encodeNapWindows(naps)
        assertEquals(naps, DailyNoteCodec.parseNapWindows(encodedNaps))
        assertTrue(DailyNoteCodec.parseNapWindows("{not-json").isEmpty())

        val tags = listOf("workout", "  Morning Run  ", "workout")
        val normalized = tags.map(DailyNoteCodec::normalizeTag)
        val encodedTags = DailyNoteCodec.encodeTags(normalized)
        assertEquals(listOf("workout", "morning-run"), DailyNoteCodec.parseTags(encodedTags))
        assertTrue(DailyNoteCodec.parseTags("123").isEmpty())
        assertNull(DailyNoteCodec.encodeTags(emptyList()))
        assertTrue(DailyNoteCodec.isValidHhmm("23:15"))
        assertFalse(DailyNoteCodec.isValidHhmm("24:00"))
    }

    private fun weight(uuid: String, localDate: String, kg: Double, ts: Long): BodyWeightEntity = BodyWeightEntity(
        clientUuid = uuid,
        userId = 1L,
        localDate = localDate,
        measuredTsUtc = ts,
        weightKg = kg,
        createdUtc = ts,
        updatedUtc = ts
    )
}
