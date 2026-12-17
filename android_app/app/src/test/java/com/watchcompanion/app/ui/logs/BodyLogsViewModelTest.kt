package com.watchcompanion.app.ui.logs

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.BmiCategory
import com.watchcompanion.app.domain.UnitSystem
import com.watchcompanion.app.testutil.FakeClock
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class BodyLogsViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: WatchDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        database.close()
    }

    @Test
    fun saveWeightInImperial_storesCanonicalMetricWithGeneratedUuid() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)
        var syncCalls = 0

        val vm = createViewModel(
            scope = scope,
            clock = clock,
            unitSystem = "imperial",
            uuidGenerator = { "uuid-weight-001" },
            onSync = { syncCalls++ }
        )
        vm.uiState.first { it.activeUserId == 1L && it.unitSystem == UnitSystem.IMPERIAL }
        assertEquals(UnitSystem.IMPERIAL, vm.uiState.value.unitSystem)

        // 159.6 lb -> ~72.39 kg canonical
        val error = vm.saveWeight(
            existingClientUuid = null,
            localDate = "2026-12-05",
            weightInputInUnit = 159.6,
            bodyFatPct = 16.2,
            notes = "Morning fasted"
        )
        assertNull(error)

        val saved = database.bodyLogDao().observeWeightLogs(1L).first { it.isNotEmpty() }
        assertEquals(1, saved.size)
        assertEquals("uuid-weight-001", saved.first().clientUuid)
        assertEquals(72.39, saved.first().weightKg, 0.01)
        assertEquals(16.2, saved.first().bodyFatPct)
        assertEquals(SyncState.PENDING_PUSH, saved.first().syncState)
        assertEquals(1, syncCalls)
    }

    @Test
    fun saveHeight_updatesUserProfileHeightAndRecomputesBmi() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)

        var nextId = 0
        val vm = createViewModel(
            scope = scope,
            clock = clock,
            unitSystem = "metric",
            uuidGenerator = { "uuid-gen-${++nextId}" }
        )
        vm.uiState.first { it.activeUserId == 1L }

        assertNull(vm.saveWeight(null, "2026-12-05", 72.4, null, ""))
        assertNull(vm.saveHeightMetric(null, "2026-12-05", 180.0, "Measured barefoot"))
        vm.uiState.first { it.bmi != null && it.effectiveHeightCm == 180.0 }

        val updatedProfile = database.profileDao().observeProfile(1L).first { it?.heightCm == 180.0 }
        assertNotNull(updatedProfile)
        assertEquals(180.0, updatedProfile?.heightCm)
        assertEquals(22.3, vm.uiState.value.bmi)
        assertEquals(BmiCategory.NORMAL, vm.uiState.value.bmiCategory)

        // Edit existing weight preserves clientUuid & createdUtc
        clock.epochSeconds = 1_796_444_000L
        assertNull(vm.saveWeight("uuid-gen-1", "2026-12-05", 73.0, null, "Updated"))

        val weights = database.bodyLogDao().observeWeightLogs(1L).first {
            it.firstOrNull()?.notes == "Updated"
        }
        assertEquals(1, weights.size)
        assertEquals("uuid-gen-1", weights.first().clientUuid)
        assertEquals(73.0, weights.first().weightKg, 0.01)
        assertEquals(1_796_443_200L, weights.first().createdUtc)
        assertEquals(1_796_444_000L, weights.first().updatedUtc)
    }

    @Test
    fun softDeleteWeightAndHeight_setsDeletedUtcAndHidesFromUiQueries() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)

        var nextId = 0
        val vm = createViewModel(
            scope = scope,
            clock = clock,
            unitSystem = "metric",
            uuidGenerator = { "uuid-del-${++nextId}" }
        )
        vm.uiState.first { it.activeUserId == 1L }

        vm.saveWeight(null, "2026-12-05", 72.4, null, "")
        vm.saveHeightMetric(null, "2026-12-05", 178.0, "")
        vm.uiState.first { it.weightLogs.isNotEmpty() && it.heightLogs.isNotEmpty() }

        clock.epochSeconds = 1_796_445_000L
        vm.deleteWeight("uuid-del-1")
        vm.deleteHeight("uuid-del-2")
        vm.uiState.first { it.weightLogs.isEmpty() && it.heightLogs.isEmpty() }

        assertTrue(database.bodyLogDao().observeWeightLogs(1L).first().isEmpty())
        assertTrue(database.bodyLogDao().observeHeightLogs(1L).first().isEmpty())
        val pendingWeights = database.bodyLogDao().getPendingWeightPush(1L)
        val pendingHeights = database.bodyLogDao().getPendingHeightPush(1L)
        assertEquals(1_796_445_000L, pendingWeights.first().deletedUtc)
        assertEquals(1_796_445_000L, pendingHeights.first().deletedUtc)
        assertNull(database.profileDao().observeProfile(1L).first { it?.heightCm == null }?.heightCm)
    }

    @Test
    fun validation_rejectsOutOfRangeWeightBodyFatAndHeight() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)

        val vm = createViewModel(scope = scope, clock = clock, unitSystem = "metric")
        vm.uiState.first { it.activeUserId == 1L }

        assertEquals(
            BodyValidationError.INVALID_WEIGHT,
            vm.saveWeight(null, "2026-12-05", 0.0, null, "")
        )
        assertEquals(
            BodyValidationError.INVALID_WEIGHT,
            vm.saveWeight(null, "2026-12-05", 550.0, null, "")
        )
        assertEquals(
            BodyValidationError.INVALID_BODY_FAT,
            vm.saveWeight(null, "2026-12-05", 70.0, 100.0, "")
        )
        assertEquals(
            BodyValidationError.INVALID_HEIGHT,
            vm.saveHeightMetric(null, "2026-12-05", 0.0, "")
        )
        assertEquals(
            BodyValidationError.INVALID_FEET_INCHES,
            vm.saveHeightImperial(null, "2026-12-05", 5, 12.0, "")
        )
    }

    @Test
    fun `mixed scale and manual weigh-ins preserve latestScaleEntry and independent units`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(1_796_500_000L)
        val vm = createViewModel(scope, clock, unitSystem = "metric")
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                isDefault = true,
                unitSystem = "metric",
                weightUnit = "lb",
                heightUnit = "cm",
                tapeUnit = "in",
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        database.bodyLogDao().upsertWeight(
            BodyWeightEntity(
                clientUuid = "scale-1",
                userId = 1L,
                localDate = "2026-12-01",
                measuredTsUtc = 1_796_100_000L,
                weightKg = 72.5,
                bmi = 23.1,
                bodyFatPct = 18.4,
                source = "ble_scale",
                skeletalMusclePct = 38.2,
                visceralFatLevel = 6.5,
                bmrKcal = 1650,
                ratingsJson = """{"bmi_rating":"normal","body_fat_rating":"high"}""",
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        database.bodyLogDao().upsertWeight(
            BodyWeightEntity(
                clientUuid = "manual-1",
                userId = 1L,
                localDate = "2026-12-05",
                measuredTsUtc = 1_796_400_000L,
                weightKg = 72.0,
                source = "manual",
                createdUtc = 200L,
                updatedUtc = 200L
            )
        )

        val state = vm.uiState.first {
            it.latestWeight?.clientUuid == "manual-1" &&
                it.latestScaleEntry?.clientUuid == "scale-1" &&
                it.weightUnit == com.watchcompanion.app.domain.WeightUnit.LB
        }
        assertEquals(com.watchcompanion.app.domain.WeightUnit.LB, state.weightUnit)
        assertEquals(com.watchcompanion.app.domain.HeightUnit.CM, state.heightUnit)
        assertEquals(com.watchcompanion.app.domain.TapeUnit.IN, state.tapeUnit)
        assertEquals("manual-1", state.latestWeight?.clientUuid)
        assertEquals("scale-1", state.latestScaleEntry?.clientUuid)

        val ratings = com.watchcompanion.app.domain.OmronRatings.fromJson(state.latestScaleEntry?.ratingsJson)
        assertEquals(com.watchcompanion.app.domain.OmronRating.NORMAL, ratings.bmi)
        assertEquals(com.watchcompanion.app.domain.OmronRating.HIGH, ratings.bodyFat)

        vm.updateScaleNotes("scale-1", "Morning fasted")
        val updated = vm.uiState.first { it.latestScaleEntry?.notes == "Morning fasted" }
        assertEquals("Morning fasted", updated.latestScaleEntry?.notes)
    }

    private suspend fun createViewModel(
        scope: CoroutineScope,
        clock: FakeClock,
        unitSystem: String,
        uuidGenerator: () -> String = { "uuid-default" },
        onSync: () -> Unit = {}
    ): BodyLogsViewModel {
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "body_prefs_${System.nanoTime()}.preferences_pb") }
            )
        )
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                isDefault = true,
                unitSystem = unitSystem,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        prefs.setActiveProfile(1L, "alex")
        return BodyLogsViewModel(
            BodyLogsDependencies(
                bodyLogDao = database.bodyLogDao(),
                profileDao = database.profileDao(),
                preferencesRepository = prefs,
                onTriggerForegroundSync = onSync,
                clock = clock,
                zoneId = ZoneOffset.UTC,
                uuidGenerator = uuidGenerator
            )
        )
    }
}
