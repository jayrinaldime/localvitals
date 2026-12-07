package com.watchcompanion.app.domain

import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StrengthProgressionAndRestTimerTest {
    private fun makeSet(
        setNumber: Int,
        weightKg: Double = 60.0,
        reps: Int? = 5,
        durationSec: Int? = null,
        setType: String = "working",
        completedTsUtc: Long? = 1_000L,
        sessionUuid: String = "prev-session"
    ) = WorkoutSetEntity(
        userId = 1L,
        clientUuid = "set-$sessionUuid-$setNumber",
        sessionClientUuid = sessionUuid,
        sessionItemClientUuid = "item-$sessionUuid",
        exerciseClientUuid = "ex-1",
        setNumber = setNumber,
        setType = setType,
        weightKg = weightKg,
        reps = reps,
        durationSec = durationSec,
        completedTsUtc = completedTsUtc,
        createdUtc = 1_000L,
        updatedUtc = 1_000L
    )

    @Test
    fun `computeSetVolumeKg multiplies per_hand by 2 and zeroes bodyweight`() {
        assertEquals(300.0, StrengthProgressionHelper.computeSetVolumeKg(60.0, 5, "total"), 0.01)
        assertEquals(360.0, StrengthProgressionHelper.computeSetVolumeKg(15.0, 12, "per_hand"), 0.01)
        assertEquals(0.0, StrengthProgressionHelper.computeSetVolumeKg(0.0, 10, "bodyweight"), 0.01)
        assertEquals(0.0, StrengthProgressionHelper.computeSetVolumeKg(20.0, null, "total"), 0.01)
    }

    @Test
    fun `buildLastTimeSummary formats variable reps 5-4-3 and timed holds`() {
        val completedSession = WorkoutSessionEntity(
            userId = 1L,
            clientUuid = "prev-session",
            localDate = "2026-12-06",
            startTsUtc = 1_000L,
            endTsUtc = 2_000L,
            createdUtc = 1_000L,
            updatedUtc = 2_000L
        )
        val variableSets = listOf(
            makeSet(1, weightKg = 60.0, reps = 5),
            makeSet(2, weightKg = 60.0, reps = 4),
            makeSet(3, weightKg = 60.0, reps = 3)
        )
        val summary = StrengthProgressionHelper.buildLastTimeSummary(
            completedSessions = listOf(completedSession),
            exerciseSets = variableSets,
            currentSessionUuid = "current-session",
            weightBasis = "total",
            unitSystem = "metric",
            targetSets = 3,
            targetRepsMax = 8
        )
        assertNotNull(summary)
        assertEquals("60 kg · 5 / 4 / 3 reps", summary!!.formattedSummary)
        assertNull(summary.progressionHint)

        val timedSets = listOf(
            makeSet(1, weightKg = 0.0, reps = null, durationSec = 45),
            makeSet(2, weightKg = 0.0, reps = null, durationSec = 45)
        )
        assertEquals(
            "BW · 0:45 / 0:45",
            StrengthProgressionHelper.formatLastTimeSummary(timedSets, "bodyweight", "metric")
        )
    }

    @Test
    fun `double progression hint triggers only when all working sets hit targetRepsMax`() {
        val hitAll = listOf(
            makeSet(1, weightKg = 50.0, reps = 12),
            makeSet(2, weightKg = 50.0, reps = 12),
            makeSet(3, weightKg = 50.0, reps = 12)
        )
        val hintMetric = StrengthProgressionHelper.computeDoubleProgressionHint(hitAll, 3, 12, "metric")
        assertNotNull(hintMetric)
        assertEquals("2.5", hintMetric!!.suggestedIncrementDisplay)
        assertEquals("kg", hintMetric.unitSuffix)

        val hintImperial = StrengthProgressionHelper.computeDoubleProgressionHint(hitAll, 3, 12, "imperial")
        assertEquals("5", hintImperial!!.suggestedIncrementDisplay)
        assertEquals("lb", hintImperial.unitSuffix)

        val missedLast = listOf(
            makeSet(1, weightKg = 50.0, reps = 12),
            makeSet(2, weightKg = 50.0, reps = 12),
            makeSet(3, weightKg = 50.0, reps = 11)
        )
        assertNull(StrengthProgressionHelper.computeDoubleProgressionHint(missedLast, 3, 12, "metric"))
    }

    @Test
    fun `https demo video url guard rejects http and whitespace`() {
        assertTrue(WorkoutUrlValidator.isValidDemoVideoUrl("https://youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(WorkoutUrlValidator.isValidDemoVideoUrl("http://youtube.com/watch?v=123"))
        assertFalse(WorkoutUrlValidator.isValidDemoVideoUrl("https://youtube.com/watch?v=1 2"))
    }

    @Test
    fun `rest timer counts down, supports +30s and skip, and fires onComplete at zero`() = runTest {
        var completions = 0
        val timer = RestTimerController(scope = backgroundScope, onComplete = { completions++ })

        timer.start(durationSec = 3)
        runCurrent()
        assertTrue(timer.state.value.isRunning)
        assertEquals(3, timer.state.value.remainingSec)

        timer.addSeconds(30)
        assertEquals(33, timer.state.value.remainingSec)

        advanceTimeBy(3_000L)
        runCurrent()
        assertEquals(30, timer.state.value.remainingSec)

        timer.skip()
        assertFalse(timer.state.value.isRunning)
        assertEquals(0, timer.state.value.remainingSec)
        assertEquals(0, completions)

        timer.start(durationSec = 2)
        advanceTimeBy(2_000L)
        runCurrent()
        assertFalse(timer.state.value.isRunning)
        assertEquals(1, completions)
    }
}
