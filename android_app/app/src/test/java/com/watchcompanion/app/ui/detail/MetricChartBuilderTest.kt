package com.watchcompanion.app.ui.detail

import com.watchcompanion.app.data.local.dao.SleepSessionWithSegments
import com.watchcompanion.app.data.local.entity.Activity15mEntity
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.EnergyScore5mEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.SleepSegmentEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.Spo2HourlyEntity
import com.watchcompanion.app.domain.UnitSystem
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricChartBuilderTest {
    private val end = LocalDate.of(2026, 12, 5)

    private fun rollup(date: String, steps: Int? = null, hrAvg: Double? = null, peak: Int? = null) = DailyRollupEntity(
        userId = 1L,
        localDate = date,
        steps = steps,
        hrAvg = hrAvg,
        hrMin = 50,
        hrMax = 120,
        energyPeak = peak,
        energyEnd = peak
    )

    @Test
    fun emptyRange_hasNoDataAndNoFabricatedValues() {
        MetricType.entries.forEach { metric ->
            val content = MetricChartBuilder.build(metric, metric.ranges.first(), end, DetailInputs())
            assertFalse("$metric should be empty", content.hasData)
            assertTrue(content.stats.all { it.value == null })
        }
    }

    @Test
    fun ranges_perMetric() {
        assertEquals(listOf(DetailRange.D1, DetailRange.D7, DetailRange.D30), MetricType.HEART_RATE.ranges)
        assertEquals(listOf(DetailRange.D30, DetailRange.D90, DetailRange.Y1), MetricType.BODY_WEIGHT.ranges)
    }

    @Test
    fun steps7d_usesSummaryThenRollup_withGapsAndGoalLine() {
        val inputs = DetailInputs(
            rollups = listOf(rollup("2026-12-04", steps = 9000), rollup("2026-12-03", steps = 4000)),
            activitySummaries = listOf(DailyActivitySummaryEntity(1L, "M", "2026-12-05", 6420, 0, 0, 0, 0, 0L)),
            stepsGoal = 8000
        )
        val spec = MetricChartBuilder.build(MetricType.STEPS, DetailRange.D7, end, inputs).panels.single()
        assertEquals(7, spec.points.size)
        assertEquals(8000.0, spec.reference!!, 0.0)
        assertEquals(6420.0, spec.points.last().value!!, 0.0)
        assertEquals(9000.0, spec.points[5].value!!, 0.0)
        assertNull(spec.points[0].value) // gap, never zero
    }

    @Test
    fun steps1d_hourlyBucketsFromActivity15m() {
        val a = listOf(
            Activity15mEntity(1L, "M", "2026-12-05", 0, 0L, 0, 100, 0, 0),
            Activity15mEntity(1L, "M", "2026-12-05", 3, 0L, 0, 50, 0, 0),
            Activity15mEntity(1L, "M", "2026-12-05", 4, 0L, 0, 20, 0, 0)
        )
        val spec = MetricChartBuilder.build(
            MetricType.STEPS,
            DetailRange.D1,
            end,
            DetailInputs(activity15m = a)
        ).panels.single()
        assertEquals(24, spec.points.size)
        assertEquals(150.0, spec.points[0].value!!, 0.0)
        assertEquals(20.0, spec.points[1].value!!, 0.0)
        assertNull(spec.points[2].value)
    }

    @Test
    fun energy30d_fallsBackToPeakAndEndWhenIntradayAbsent_andAveragesWhenPresent() {
        val intraday = listOf(
            EnergyScore5mEntity(1L, "2026-12-05", 0, 40, 0.0, "x", 0L),
            EnergyScore5mEntity(1L, "2026-12-05", 1, 80, 0.0, "x", 0L)
        )
        val inputs = DetailInputs(rollups = listOf(rollup("2026-12-04", peak = 90)), energy = intraday)
        val spec = MetricChartBuilder.build(MetricType.ENERGY, DetailRange.D30, end, inputs).panels.single()
        assertEquals(30, spec.points.size)
        assertEquals(80.0, spec.points.last().value!!, 0.0)
        assertEquals(60.0, spec.points.last().secondary!!, 0.0)
        assertEquals(90.0, spec.points[28].value!!, 0.0)
        assertEquals(90.0, spec.points[28].secondary!!, 0.0)
    }

    @Test
    fun heartRate1d_hasRestingReferenceAndMissingSlotsAreNull() {
        val rows = listOf(50, 52, 54, 100).mapIndexed { i, b -> HeartRate5mEntity(1L, "M", "2026-12-05", i, 0L, 0, b) }
        val spec = MetricChartBuilder.build(
            MetricType.HEART_RATE,
            DetailRange.D1,
            end,
            DetailInputs(heartRate = rows)
        ).panels.single()
        assertEquals(288, spec.points.size)
        assertEquals(52.0, spec.reference!!, 0.0)
        assertNull(spec.points[10].value)
    }

    @Test
    fun spo2_7d_prefersIntradayMidpointsThenRollup() {
        val inputs = DetailInputs(
            rollups = listOf(DailyRollupEntity(userId = 1L, localDate = "2026-12-04", spo2Min = 90, spo2Max = 98)),
            spo2 = listOf(
                Spo2HourlyEntity(1L, "M", "2026-12-05", 0, 0L, 0, 94, 98),
                Spo2HourlyEntity(1L, "M", "2026-12-05", 1, 0L, 0, 92, 96)
            )
        )
        val spec = MetricChartBuilder.build(MetricType.SPO2, DetailRange.D7, end, inputs).panels.single()
        assertEquals(95.0, spec.points.last().value!!, 0.0)
        assertEquals(92.0, spec.points.last().low!!, 0.0)
        assertEquals(94.0, spec.points[5].value!!, 0.0)
        assertEquals(90.0, spec.reference!!, 0.0)
    }

    @Test
    fun sleep1d_buildsHypnogramProjectedAcrossMidnight() {
        val start = 1_796_400_000L
        val session = SleepSessionEntity(
            sessionKey = "k", userId = 1L, sourceDeviceMac = "M", localDate = "2026-12-05", isNap = false,
            startTsUtc = start, endTsUtc = start + 180 * 60, tzOffsetMin = 0, totalMin = 180,
            deepMin = 60, lightMin = 60, remMin = 30, awakeMin = 30
        )
        val segments = listOf(
            SleepSegmentEntity("k", 0, "light", 2, start, 60),
            SleepSegmentEntity("k", 1, "deep", 1, start + 3600, 60),
            SleepSegmentEntity("k", 2, "rem", 3, start + 7200, 60)
        )
        val content = MetricChartBuilder.build(
            MetricType.SLEEP,
            DetailRange.D1,
            end,
            DetailInputs(sleep = listOf(SleepSessionWithSegments(session, segments)))
        )
        val hyp = content.hypnogram!!
        assertEquals(3, hyp.blocks.size)
        assertEquals(180, hyp.totalSpanMin)
        assertEquals(HypStage.DEEP, hyp.blocks[1].stage)
        assertEquals(60, hyp.blocks[1].startMin)
        assertEquals("3h 00m", content.stats.first { it.key == StatKey.SLEEP_TOTAL }.value)
    }

    @Test
    fun sleep7d_stacksStagesFromRollup() {
        val r = DailyRollupEntity(
            userId = 1L,
            localDate = "2026-12-05",
            sleepTotalMin = 420,
            sleepDeepMin = 80,
            sleepRemMin = 90,
            sleepLightMin = 220,
            sleepAwakeMin = 30
        )
        val spec = MetricChartBuilder.build(
            MetricType.SLEEP,
            DetailRange.D7,
            end,
            DetailInputs(rollups = listOf(r))
        ).panels.single()
        assertEquals(listOf(80.0, 90.0, 220.0, 30.0), spec.points.last().stack)
        assertEquals("7h 00m", spec.points.last().readout)
        assertNull(spec.points.first().stack)
    }

    @Test
    fun stressHrv_producesTwoStackedPanels() {
        val r =
            DailyRollupEntity(
                userId = 1L,
                localDate = "2026-12-05",
                stressAvg = 70.0,
                hrvAvg = 45.0,
                stressRelaxedPct = 20.0
            )
        val content = MetricChartBuilder.build(
            MetricType.STRESS_HRV,
            DetailRange.D7,
            end,
            DetailInputs(rollups = listOf(r))
        )
        assertEquals(listOf(PanelTitle.STRESS, PanelTitle.HRV), content.panels.map { it.title })
        assertEquals(ChartAccent.STRESS_MEDIUM, content.panels[0].points.last().accent)
    }

    @Test
    fun bodyWeight_isUnitAwareAndCarriesBmiPanelOnlyWithHeight() {
        val w = BodyWeightEntity("u1", 1L, "2026-12-05", 0L, 70.0, createdUtc = 0L, updatedUtc = 0L)
        val metric = MetricChartBuilder.build(
            MetricType.BODY_WEIGHT,
            DetailRange.D30,
            end,
            DetailInputs(weightsDesc = listOf(w), heightCm = 175.0)
        )
        assertEquals(2, metric.panels.size)
        assertEquals("70.0", metric.panels[0].points.last().readout)
        assertEquals(ValueUnit.KG, metric.panels[0].unit)
        val imperial = MetricChartBuilder.build(
            MetricType.BODY_WEIGHT,
            DetailRange.D90,
            end,
            DetailInputs(weightsDesc = listOf(w), unitSystem = UnitSystem.IMPERIAL)
        )
        assertEquals(1, imperial.panels.size)
        assertEquals(ValueUnit.LB, imperial.panels[0].unit)
        assertEquals(90, imperial.panels[0].points.size)
        assertEquals("154.3", imperial.panels[0].points.last().readout)
        assertNotNull(imperial.stats.first { it.key == StatKey.WEIGHT_LATEST }.value)
        assertEquals(
            365,
            MetricChartBuilder.build(MetricType.BODY_WEIGHT, DetailRange.Y1, end, DetailInputs()).panels[0].points.size
        )
    }

    @Test
    fun scrubIndex_mapsTouchXToNearestPointAndClamps() {
        assertEquals(0, scrubIndexForX(-5f, 100f, 10))
        assertEquals(5, scrubIndexForX(55f, 100f, 10))
        assertEquals(9, scrubIndexForX(500f, 100f, 10))
        assertEquals(0, scrubIndexForX(10f, 100f, 0))
    }

    @Test
    fun battery_mapsSeriesChargingMarkersThresholdAndStats() {
        val readings = listOf(
            BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 1_796_436_000L, 20, false, "poll"),
            BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 1_796_439_600L, 55, true, "poll"),
            BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 1_796_443_200L, 84, false, "poll")
        )
        val content = MetricChartBuilder.build(
            MetricType.BATTERY,
            DetailRange.D1,
            end,
            DetailInputs(
                batteryReadings = readings,
                lowBatteryThresholdPct = 15,
                zoneId = ZoneOffset.UTC
            )
        )
        val spec = content.panels.single()
        assertEquals(PanelTitle.BATTERY, spec.title)
        assertEquals(ValueUnit.PERCENT, spec.unit)
        assertEquals(15.0, spec.reference!!, 0.0)
        assertEquals(3, spec.points.size)
        assertEquals(ChartAccent.BATTERY, spec.points[0].accent)
        assertEquals(ChartAccent.BATTERY_CHARGING, spec.points[1].accent)
        assertTrue(spec.points[1].label.contains("Charging"))
        assertEquals("84", content.stats.first { it.key == StatKey.CURRENT }.value)
        assertEquals("20", content.stats.first { it.key == StatKey.LOWEST }.value)
        assertEquals("84", content.stats.first { it.key == StatKey.PEAK }.value)
        assertNotNull(content.stats.first { it.key == StatKey.LAST_CHARGED }.value)
    }

    @Test
    fun sleepDetail_appliesManualDailyNoteOverrideFor1dAnd7d() {
        val watchStartUtc = 1_796_425_200L // 2026-12-04 23:00:00 UTC -> 06:00 UTC (420m)
        val session = SleepSessionWithSegments(
            SleepSessionEntity(
                sessionKey = "s1",
                userId = 1L,
                sourceDeviceMac = "AA:BB:CC:DD:EE:FF",
                localDate = "2026-12-05",
                isNap = false,
                startTsUtc = watchStartUtc,
                endTsUtc = watchStartUtc + 420 * 60L,
                tzOffsetMin = 0,
                totalMin = 420,
                deepMin = 90,
                lightMin = 210,
                remMin = 90,
                awakeMin = 30
            ),
            listOf(
                SleepSegmentEntity("s1", 0, "deep", 1, watchStartUtc, 90),
                SleepSegmentEntity("s1", 1, "light", 2, watchStartUtc + 90 * 60L, 330)
            )
        )
        // Partial override: wake time 07:30 -> 23:00..07:30 = 510m (8h 30m)
        val note = DailyNoteEntity(
            userId = 1L,
            localDate = "2026-12-05",
            actualSleepEnd = "07:30",
            createdUtc = 0L,
            updatedUtc = 0L
        )
        val inputs = DetailInputs(sleep = listOf(session), notes = listOf(note))

        val dayContent = MetricChartBuilder.build(MetricType.SLEEP, DetailRange.D1, end, inputs)
        assertEquals("8h 30m", dayContent.stats.first { it.key == StatKey.SLEEP_TOTAL }.value)
        assertEquals("1h 30m", dayContent.stats.first { it.key == StatKey.SLEEP_DEEP }.value)

        val weekContent = MetricChartBuilder.build(MetricType.SLEEP, DetailRange.D7, end, inputs)
        assertEquals("8h 30m", weekContent.panels.single().points.last().readout)
        assertEquals("8h 30m", weekContent.stats.first { it.key == StatKey.SLEEP_TOTAL }.value)
    }
}
