package com.watchcompanion.app.ui.diet

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.AlertPolarity
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.testutil.FakeClock
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DietTodayViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: WatchDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var clock: FakeClock
    private var uuidSeq = 0
    private var syncTriggeredCount = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        // 2026-12-07T12:00:00Z
        clock = FakeClock(1796644800L)
        uuidSeq = 0
        syncTriggeredCount = 0
    }

    private fun initPrefs(scope: CoroutineScope) {
        val dsFile = File(tempFolder.root, "diet_vm_${++uuidSeq}.preferences_pb")
        prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        )
    }

    private fun TestScope.setupTestEnv(): DietTodayViewModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        initPrefs(scope)
        return createVm()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun createVm(): DietTodayViewModel = DietTodayViewModel(
        DietTodayDependencies(
            dietDao = db.dietDao(),
            bodyLogDao = db.bodyLogDao(),
            dashboardDao = db.dashboardDao(),
            dailyNoteDao = db.dailyNoteDao(),
            profileDao = db.profileDao(),
            preferencesRepository = prefs,
            onTriggerForegroundSync = { syncTriggeredCount += 1 },
            clock = clock,
            zoneId = ZoneOffset.UTC,
            uuidGenerator = { "uuid-${++uuidSeq}" }
        )
    )

    private suspend fun seedUser(userId: Long = 1L) {
        db.profileDao().upsertProfile(
            UserProfileEntity(
                userId = userId,
                slug = "tester",
                displayName = "Tester",
                unitSystem = "metric",
                isDefault = true,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        prefs.setActiveProfile(userId, "tester")
    }

    @Test
    fun addWaterAndToggleEatback_persistImmediatelyWithPendingPush() = runTest {
        val vm = setupTestEnv()
        seedUser()
        vm.uiState.first { it.activeUserId == 1L }

        vm.addWater(250)
        vm.toggleWorkoutEatback()
        vm.uiState.first { it.totals.waterMl == 250 && it.goal.workoutEatbackPct == 50 }

        val state = vm.uiState.value
        assertEquals(250, state.totals.waterMl)
        assertEquals(50, state.goal.workoutEatbackPct)
        assertTrue(syncTriggeredCount >= 2)
        val pendingWater = db.dietDao().getPendingWaterPush(1L)
        assertEquals(1, pendingWater.size)
        assertEquals(SyncState.PENDING_PUSH, pendingWater.first().syncState)
    }

    @Test
    fun copyYesterdayMeal_clonesEntriesAndAutoTagsAlcohol() = runTest {
        val vm = setupTestEnv()
        seedUser()
        val yesterday = LocalDate.of(2026, 12, 6).toString()
        val today = LocalDate.of(2026, 12, 7).toString()
        db.dietDao().upsertMealEntry(
            MealEntryEntity(
                userId = 1L,
                clientUuid = "y-1",
                localDate = yesterday,
                loggedTsUtc = 1796550000L,
                mealType = MealSlot.DINNER.wireValue,
                name = "Craft IPA",
                kcal = 210.0,
                alcoholKcal = 140.0,
                source = "manual",
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        vm.uiState.first { it.activeUserId == 1L && it.yesterdayHasMealsBySlot[MealSlot.DINNER] == true }

        vm.copyYesterdayMeal(MealSlot.DINNER)
        vm.uiState.first { it.hasAlcoholTag }

        val todayEntries = db.dietDao().getMealEntriesForDate(1L, today)
        assertEquals(1, todayEntries.size)
        assertEquals("Craft IPA", todayEntries.first().name)
        assertTrue(vm.uiState.value.hasAlcoholTag)
        val note = db.dailyNoteDao().observeNote(1L, today).first()
        assertTrue(note?.tagsJson?.contains("alcohol") == true)
    }

    @Test
    fun goalPolarity_switchesAcrossAllFiveGoalTypes() = runTest {
        val vm = setupTestEnv()
        seedUser()
        val today = LocalDate.of(2026, 12, 7).toString()
        db.dietDao().upsertMealEntry(
            MealEntryEntity(
                userId = 1L,
                clientUuid = "m-1",
                localDate = today,
                loggedTsUtc = clock.nowEpochSeconds(),
                mealType = MealSlot.LUNCH.wireValue,
                name = "Bowl",
                kcal = 2300.0,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        vm.uiState.first { it.activeUserId == 1L && it.totals.kcal == 2300.0 }

        vm.saveNutritionGoal(
            goalType = GoalType.FAT_LOSS,
            targetRateKgPerWeek = -0.5,
            targetBodyFatPct = 14.0,
            targetKcal = 2000.0,
            targetProteinG = 160.0,
            targetCarbsG = 180.0,
            targetFatG = 65.0,
            workoutEatbackPct = 0,
            waterGoalMl = 2500,
            autoTagAlcohol = true
        )
        vm.uiState.first { it.goalType == GoalType.FAT_LOSS }
        assertEquals(AlertPolarity.OVER_CUT, vm.uiState.value.alertPolarity)

        vm.saveNutritionGoal(
            goalType = GoalType.LEAN_BULK,
            targetRateKgPerWeek = 0.25,
            targetBodyFatPct = null,
            targetKcal = 2800.0,
            targetProteinG = 160.0,
            targetCarbsG = 340.0,
            targetFatG = 80.0,
            workoutEatbackPct = 0,
            waterGoalMl = 2500,
            autoTagAlcohol = true
        )
        vm.uiState.first { it.goalType == GoalType.LEAN_BULK }
        assertEquals(AlertPolarity.UNDER_BULK, vm.uiState.value.alertPolarity)

        vm.saveNutritionGoal(
            goalType = GoalType.MAINTENANCE,
            targetRateKgPerWeek = 0.0,
            targetBodyFatPct = null,
            targetKcal = 2300.0,
            targetProteinG = 150.0,
            targetCarbsG = 250.0,
            targetFatG = 70.0,
            workoutEatbackPct = 0,
            waterGoalMl = 2500,
            autoTagAlcohol = true
        )
        vm.uiState.first { it.goalType == GoalType.MAINTENANCE && it.goal.targetKcal == 2300.0 }
        assertEquals(AlertPolarity.ON_TRACK, vm.uiState.value.alertPolarity)
    }

    @Test
    fun saveMealAsCombo_createsComboAndItems() = runTest {
        val vm = setupTestEnv()
        seedUser()
        val today = LocalDate.of(2026, 12, 7).toString()
        db.dietDao().upsertMealEntry(
            MealEntryEntity(
                userId = 1L,
                clientUuid = "b-1",
                localDate = today,
                loggedTsUtc = clock.nowEpochSeconds(),
                mealType = MealSlot.BREAKFAST.wireValue,
                name = "Greek Yogurt",
                kcal = 180.0,
                proteinG = 18.0,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        vm.uiState.first { it.activeUserId == 1L && it.entriesBySlot[MealSlot.BREAKFAST]?.isNotEmpty() == true }

        vm.saveMealAsCombo(MealSlot.BREAKFAST, "Morning Yogurt")
        val combos = db.dietDao().observeMealCombos(1L).first { it.isNotEmpty() }
        assertEquals(1, combos.size)
        assertEquals("Morning Yogurt", combos.first().name)
        val comboItems = db.dietDao().observeAllComboItems(1L).first { it.isNotEmpty() }
        assertEquals(1, comboItems.size)
    }
}
