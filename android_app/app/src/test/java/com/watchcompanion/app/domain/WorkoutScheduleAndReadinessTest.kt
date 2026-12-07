package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.DailyRollupEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutScheduleEntity
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WorkoutScheduleAndReadinessTest {
    private val pushPlan = WorkoutPlanEntity(
        userId = 1L,
        clientUuid = "plan-push",
        name = "Push Day",
        workoutType = "strength",
        goal = "hypertrophy",
        createdUtc = 100L,
        updatedUtc = 100L
    )
    private val cardioPlan = WorkoutPlanEntity(
        userId = 1L,
        clientUuid = "plan-cardio",
        name = "Zone 2 Run",
        workoutType = "cardio",
        goal = "endurance",
        createdUtc = 100L,
        updatedUtc = 100L
    )
    private val plansByUuid = mapOf(
        pushPlan.clientUuid to pushPlan,
        cardioPlan.clientUuid to cardioPlan
    )

    @Test
    fun `schedule resolver prefers date override and handles explicit null rest day`() {
        // 2026-12-07 is a Monday (dayOfWeek = 0)
        val monday = LocalDate.of(2026, 12, 7)
        val tuesday = LocalDate.of(2026, 12, 8)
        val schedules = listOf(
            WorkoutScheduleEntity(
                userId = 1L,
                clientUuid = "sched-mon",
                scheduleType = WorkoutScheduleResolver.TYPE_WEEKLY,
                dayOfWeek = 0,
                planClientUuid = pushPlan.clientUuid,
                slotOrder = 0,
                createdUtc = 100L,
                updatedUtc = 100L
            ),
            WorkoutScheduleEntity(
                userId = 1L,
                clientUuid = "sched-tue",
                scheduleType = WorkoutScheduleResolver.TYPE_WEEKLY,
                dayOfWeek = 1,
                planClientUuid = pushPlan.clientUuid,
                slotOrder = 0,
                createdUtc = 100L,
                updatedUtc = 100L
            ),
            // Override Monday with explicit NULL Rest Day
            WorkoutScheduleEntity(
                userId = 1L,
                clientUuid = "override-mon",
                scheduleType = WorkoutScheduleResolver.TYPE_DATE_OVERRIDE,
                localDate = monday.toString(),
                planClientUuid = null,
                slotOrder = 0,
                createdUtc = 100L,
                updatedUtc = 100L
            ),
            // Override Tuesday with Cardio
            WorkoutScheduleEntity(
                userId = 1L,
                clientUuid = "override-tue",
                scheduleType = WorkoutScheduleResolver.TYPE_DATE_OVERRIDE,
                localDate = tuesday.toString(),
                planClientUuid = cardioPlan.clientUuid,
                slotOrder = 0,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )

        val resolvedMon = WorkoutScheduleResolver.resolveForDate(monday, schedules, plansByUuid)
        assertTrue(resolvedMon.isDateOverride)
        assertTrue(resolvedMon.isRestDay)
        assertNull(resolvedMon.primaryPlan)

        val resolvedTue = WorkoutScheduleResolver.resolveForDate(tuesday, schedules, plansByUuid)
        assertTrue(resolvedTue.isDateOverride)
        assertFalse(resolvedTue.isRestDay)
        assertEquals(cardioPlan.clientUuid, resolvedTue.primaryPlan?.clientUuid)
    }

    @Test
    fun `readiness nudge triggers on short sleep under 5h or elevated rhr 2 sigma`() {
        val today = LocalDate.of(2026, 12, 7)
        // Baseline 7 days with mean ~58.0, stddev ~1.0
        val baseline = listOf(57.0, 58.0, 59.0, 58.0, 57.0, 59.0, 58.0).mapIndexed { idx, rhr ->
            DailyRollupEntity(
                userId = 1L,
                localDate = today.minusDays((idx + 1).toLong()).toString(),
                restingHr = rhr,
                sleepTotalMin = 450
            )
        }

        // Normal day -> null
        val normalToday = DailyRollupEntity(
            userId = 1L,
            localDate = today.toString(),
            restingHr = 58.5,
            sleepTotalMin = 420
        )
        assertNull(ReadinessNudgeEvaluator.evaluate(today, baseline + normalToday))

        // Short sleep (< 300 min) -> nudge
        val shortSleepToday = normalToday.copy(sleepTotalMin = 280)
        val sleepNudge = ReadinessNudgeEvaluator.evaluate(today, baseline + shortSleepToday)
        assertNotNull(sleepNudge)
        assertEquals(280, sleepNudge?.shortSleepMinutes)
        assertNull(sleepNudge?.elevatedRhrBpm)

        // Elevated RHR (>= +2 sigma: 64 bpm vs ~58 mean, stddev ~0.75) -> nudge
        val highRhrToday = normalToday.copy(restingHr = 64.0)
        val rhrNudge = ReadinessNudgeEvaluator.evaluate(today, baseline + highRhrToday)
        assertNotNull(rhrNudge)
        assertEquals(64.0, rhrNudge?.elevatedRhrBpm)
        assertTrue((rhrNudge?.rhrZScore ?: 0.0) >= 2.0)
    }

    @Test
    fun `demo video url validator enforces https and unit converter rounds cleanly`() {
        assertTrue(WorkoutUrlValidator.isValidDemoVideoUrl(null))
        assertTrue(WorkoutUrlValidator.isValidDemoVideoUrl("   "))
        assertTrue(WorkoutUrlValidator.isValidDemoVideoUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(WorkoutUrlValidator.isValidDemoVideoUrl("http://youtube.com/watch?v=123"))
        assertFalse(WorkoutUrlValidator.isValidDemoVideoUrl("javascript:alert(1)"))
        assertFalse(WorkoutUrlValidator.isValidDemoVideoUrl("https://example.com/has space"))

        val kg = WorkoutUnitConverter.displayToKg(100.0, "imperial")
        assertEquals(45.36, kg)
        assertEquals(100.0, WorkoutUnitConverter.kgToDisplay(45.36, "imperial"))
        assertEquals("lb", WorkoutUnitConverter.weightUnitSuffix("imperial"))
        assertEquals("kg", WorkoutUnitConverter.weightUnitSuffix("metric"))
    }
}
