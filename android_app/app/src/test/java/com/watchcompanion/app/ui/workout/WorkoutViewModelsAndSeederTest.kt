package com.watchcompanion.app.ui.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.workout.BeginnerExerciseSeeder
import com.watchcompanion.app.domain.WorkoutGoal
import com.watchcompanion.app.domain.WorkoutType
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WorkoutViewModelsAndSeederTest {
    private lateinit var db: WatchDatabase
    private lateinit var clock: FakeClock
    private lateinit var seeder: BeginnerExerciseSeeder
    private var syncTriggers = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_765_000_000L)
        syncTriggers = 0

        val assetJson = File("src/main/assets/beginner_exercises.json").let { f ->
            if (f.exists()) f.readText() else File("app/src/main/assets/beginner_exercises.json").readText()
        }
        seeder = BeginnerExerciseSeeder(
            workoutDao = db.workoutDao(),
            clock = clock,
            jsonLoader = { assetJson }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedTestProfile() {
        db.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "tester",
                displayName = "Tester",
                unitSystem = "imperial",
                timezone = "UTC",
                isDefault = true,
                createdUtc = 100L,
                updatedUtc = 100L,
                profileSyncState = SyncState.SYNCED
            )
        )
    }

    @Test
    fun beginnerSeeder_isIdempotentAcrossRepeatedCalls() = runTest {
        seedTestProfile()
        val first = seeder.seedForUser(1L, onlyWhenEmpty = false)
        assertEquals(27, first)

        val second = seeder.seedForUser(1L, onlyWhenEmpty = false)
        assertEquals(0, second)

        val all = db.workoutDao().getExercises(1L)
        assertEquals(27, all.size)
        assertTrue(all.all { it.syncState == SyncState.PENDING_PUSH })
    }

    @Test
    fun exerciseManager_validatesUrl_savesAndSoftDeletes() = runTest {
        seedTestProfile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val dispatchers = TestCoroutineDispatchers(dispatcher)
            val vm = ExerciseManagerViewModel(
                ExerciseManagerDependencies(
                    profileDao = db.profileDao(),
                    workoutDao = db.workoutDao(),
                    beginnerExerciseSeeder = seeder,
                    clock = clock,
                    dispatchers = dispatchers,
                    onTriggerSync = { syncTriggers++ }
                )
            )
            advanceUntilIdle()

            // Invalid http:// URL rejected
            val invalidSaved = vm.saveExercise(
                ExerciseSaveInput(
                    name = "Custom Row",
                    muscleGroup = "back",
                    targetMuscle = "lats",
                    equipmentType = "machine",
                    weightBasis = "total",
                    formCues = "Pull elbows back",
                    demoVideoUrl = "http://youtube.com/watch?v=1"
                )
            )
            assertFalse(invalidSaved)

            // Valid https:// URL saved
            val validSaved = vm.saveExercise(
                ExerciseSaveInput(
                    name = "Custom Row",
                    muscleGroup = "back",
                    targetMuscle = "lats",
                    equipmentType = "machine",
                    weightBasis = "total",
                    formCues = "Pull elbows back",
                    demoVideoUrl = "https://youtube.com/watch?v=1"
                )
            )
            assertTrue(validSaved)
            advanceUntilIdle()

            val saved = db.workoutDao().getExercises(1L).firstOrNull { it.name == "Custom Row" }
            assertNotNull(saved)
            assertEquals("https://youtube.com/watch?v=1", saved?.demoVideoUrl)
            assertTrue(syncTriggers >= 1)

            vm.deleteExercise(saved!!)
            advanceUntilIdle()
            assertNull(db.workoutDao().getExercises(1L).firstOrNull { it.name == "Custom Row" })
            val tombstone = db.workoutDao().getExerciseByUuid(1L, saved.clientUuid)
            assertNotNull(tombstone?.deletedUtc)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun planBuilder_convertsUnitsAndSavesItems() = runTest {
        seedTestProfile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            seeder.seedForUser(1L)
            val exercises = db.workoutDao().getExercises(1L).take(3)
            val dispatchers = TestCoroutineDispatchers(dispatcher)

            val planVm = WorkoutPlanViewModel(
                deps = WorkoutPlanDependencies(
                    profileDao = db.profileDao(),
                    workoutDao = db.workoutDao(),
                    clock = clock,
                    dispatchers = dispatchers,
                    onTriggerSync = { syncTriggers++ }
                ),
                planClientUuid = null
            )
            advanceUntilIdle()

            planVm.updateName("Push A")
            planVm.updateWorkoutType(WorkoutType.STRENGTH)
            planVm.updateGoal(WorkoutGoal.HYPERTROPHY)
            planVm.updateGoalDescription("Build upper body pressing strength")
            exercises.forEach { planVm.addExercise(it) }
            planVm.updateItem(0) { it.copy(targetWeightDisplay = "100", purpose = "Primary press") }
            var planSaved = false
            planVm.savePlan { planSaved = true }
            advanceUntilIdle()
            assertTrue(planSaved)

            val plan = db.workoutDao().getPlans(1L).single()
            val planItems = db.workoutDao().getPlanItems(1L, plan.clientUuid)
            assertEquals(3, planItems.size)
            // Imperial 100 lb -> ~45.36 kg
            assertEquals(45.36, planItems.first().targetWeightKg!!, 0.05)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private suspend fun TestScope.createSamplePlanAndStartSession(dispatchers: TestCoroutineDispatchers): String {
        seeder.seedForUser(1L)
        val exercises = db.workoutDao().getExercises(1L).take(3)
        val planVm = WorkoutPlanViewModel(
            deps = WorkoutPlanDependencies(
                profileDao = db.profileDao(),
                workoutDao = db.workoutDao(),
                clock = clock,
                dispatchers = dispatchers
            ),
            planClientUuid = null
        )
        advanceUntilIdle()
        planVm.updateName("Push A")
        exercises.forEach { planVm.addExercise(it) }
        planVm.savePlan {}
        advanceUntilIdle()
        val plan = db.workoutDao().getPlans(1L).single()

        val homeVm = WorkoutHomeViewModel(
            WorkoutHomeDependencies(
                profileDao = db.profileDao(),
                workoutDao = db.workoutDao(),
                dashboardDao = db.dashboardDao(),
                dailyNoteDao = db.dailyNoteDao(),
                beginnerExerciseSeeder = seeder,
                clock = clock,
                dispatchers = dispatchers
            )
        )
        advanceUntilIdle()
        var startedSessionUuid: String? = null
        homeVm.startScheduledWorkout(plan.clientUuid) { startedSessionUuid = it }
        advanceUntilIdle()
        return startedSessionUuid!!
    }

    @Test
    fun activeChecklist_supportsNonLinearExecutionAndRestartRecovery() = runTest {
        seedTestProfile()
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val dispatchers = TestCoroutineDispatchers(dispatcher)
            val startedSessionUuid = createSamplePlanAndStartSession(dispatchers)
            advanceUntilIdle()

            val checklistVm = ActiveWorkoutViewModel(
                deps = ActiveWorkoutDependencies(
                    profileDao = db.profileDao(),
                    workoutDao = db.workoutDao(),
                    clock = clock,
                    dispatchers = dispatchers
                ),
                sessionClientUuid = startedSessionUuid
            )
            advanceUntilIdle()
            assertEquals(3, checklistVm.uiState.value.remainingCount)

            // Non-linear execution: select item #3 first, then finish it; skip item #2
            val item3 = checklistVm.uiState.value.remainingItems[2].sessionItem
            val item2 = checklistVm.uiState.value.remainingItems[1].sessionItem
            checklistVm.selectItem(item3)
            advanceUntilIdle()
            checklistVm.markItemCompleted(
                checklistVm.uiState.value.remainingItems.first {
                    it.sessionItem.clientUuid == item3.clientUuid
                }.sessionItem
            )
            checklistVm.skipItem(item2)
            checklistVm.addAdHocExercise(db.workoutDao().getExercises(1L).last())
            advanceUntilIdle()

            // Simulate app kill + restart by creating a brand-new ActiveWorkoutViewModel
            val restoredVm = ActiveWorkoutViewModel(
                deps = ActiveWorkoutDependencies(
                    profileDao = db.profileDao(),
                    workoutDao = db.workoutDao(),
                    clock = clock,
                    dispatchers = dispatchers
                ),
                sessionClientUuid = startedSessionUuid
            )
            advanceUntilIdle()
            assertEquals(2, restoredVm.uiState.value.finishedItems.size)
            assertEquals(2, restoredVm.uiState.value.remainingItems.size)

            val persistedItem3 = db.workoutDao().getSessionItemByUuid(1L, item3.clientUuid)
            assertEquals(1, persistedItem3?.executionOrder)
            assertEquals("completed", persistedItem3?.status)

            db.workoutDao().insertHrSamplesIgnore(
                listOf(
                    WorkoutHrSampleEntity(
                        userId = 1L,
                        sessionClientUuid = startedSessionUuid,
                        measuredTsUtc = clock.nowEpochSeconds() + 30L,
                        bpm = 138,
                        syncState = SyncState.PENDING_PUSH
                    )
                )
            )
            clock.epochSeconds += 600L
            restoredVm.updateCaloriesInput("320")
            var finished = false
            restoredVm.finishSession { finished = true }
            advanceUntilIdle()
            assertTrue(finished)

            val finishedSession = db.workoutDao().getSessionByUuid(1L, startedSessionUuid)
            assertNotNull(finishedSession?.endTsUtc)
            assertEquals(600, finishedSession?.activeDurationSec)
            assertEquals(320.0, finishedSession?.caloriesBurned!!, 0.01)
            assertEquals("manual", finishedSession.caloriesSource)
            assertEquals(138, finishedSession.avgHrBpm)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
