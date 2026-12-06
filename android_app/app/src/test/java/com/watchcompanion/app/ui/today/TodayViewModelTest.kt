package com.watchcompanion.app.ui.today

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.BleSyncResult
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.DailyActivitySummaryEntity
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.testutil.FakeClock
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TodayViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: WatchDatabase
    private val clock = FakeClock(1_796_443_200L) // 2026-12-05 04:00 UTC → still 12-05 at UTC

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext<Context>(),
                WatchDatabase::class.java
            )
                .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        database.close()
    }

    private class SyncCalls {
        var server = 0
        var watch = 0
        var watchResult: BleSyncResult = BleSyncResult.Completed(0L, 0)
    }

    private suspend fun TestScope.createVm(
        handoff: BleHandoffState = BleHandoffState.AwayOffline,
        calls: SyncCalls = SyncCalls(),
        pending: Int = 0
    ): TodayViewModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempFolder.root, "today_${System.nanoTime()}.preferences_pb") }
            )
        )
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                isDefault = true,
                heightCm = 175.0,
                createdUtc = 1L,
                updatedUtc = 1L
            )
        )
        prefs.setActiveProfile(1L, "alex")
        return TodayViewModel(
            TodayDependencies(
                dashboardDao = database.dashboardDao(),
                bodyLogDao = database.bodyLogDao(),
                dailyNoteDao = database.dailyNoteDao(),
                profileDao = database.profileDao(),
                preferencesRepository = prefs,
                pendingCountFlow = flowOf(pending),
                handoffState = { handoff },
                syncServer = { calls.server++ },
                syncWatch = {
                    calls.watch++
                    calls.watchResult
                },
                hasPairedWatch = flowOf(false),
                clock = clock,
                zoneId = ZoneOffset.UTC
            )
        )
    }

    @Test
    fun emptyProfile_isEmptyStateWithoutFabricatedMetrics() = runTest {
        val vm = createVm()
        val state = vm.uiState.first { it.loaded && it.profileName == "Alex" }
        assertTrue(state.isEmpty)
        assertNull(state.summary.restingHr)
        assertNull(state.summary.energyCurrent)
        assertNull(state.summary.steps)
        assertNull(state.body)
        assertEquals(LocalDate.of(2026, 12, 5), state.selectedDate)
        assertTrue(state.isToday)
    }

    @Test
    fun populatedDay_overlaysSummaryStepsAndSleepNoteOverride() = runTest {
        database.telemetryDao().upsertDailyActivitySummaries(
            listOf(DailyActivitySummaryEntity(1L, "AA:BB:CC:DD:EE:FF", "2026-12-05", 6420, 0, 0, 0, 0, 0L))
        )
        database.telemetryDao().upsertSleepSession(
            SleepSessionEntity(
                sessionKey = "k", userId = 1L, sourceDeviceMac = "AA:BB:CC:DD:EE:FF", localDate = "2026-12-05",
                isNap = false, startTsUtc = 1_796_400_000L, endTsUtc = 1_796_424_000L, tzOffsetMin = 0,
                totalMin = 400, deepMin = 80, lightMin = 200, remMin = 90, awakeMin = 30
            )
        )
        database.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-05",
                actualSleepStart = "23:00",
                actualSleepEnd = "07:00",
                actualSleepQuality = 5,
                notes = "slept great",
                tagsJson = "[\"late-coffee\"]",
                createdUtc = 1L,
                updatedUtc = 1L
            )
        )
        database.bodyLogDao().upsertWeight(
            BodyWeightEntity("w1", 1L, "2026-12-05", 1L, 70.0, createdUtc = 1L, updatedUtc = 1L)
        )
        val vm = createVm()
        val state = vm.uiState.first { it.loaded && !it.isEmpty && it.body != null && it.summary.sleep != null }
        assertEquals(6420, state.summary.steps)
        assertEquals(480, state.summary.sleep!!.totalMin)
        assertTrue(state.summary.sleep!!.isGroundTruth)
        assertEquals(5, state.summary.sleep!!.quality)
        assertEquals(80, state.summary.sleep!!.deepMin)
        assertEquals("slept great", state.notePreview!!.snippet)
        assertEquals(listOf("late-coffee"), state.notePreview!!.tags)
        assertEquals(22.9, state.body!!.bmi!!, 0.05)
    }

    @Test
    fun dateStepper_cannotPassTodayAndSwitchesDatesFromRoom() = runTest {
        val vm = createVm()
        vm.uiState.first { it.loaded }
        vm.stepDate(1)
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 12, 5), vm.uiState.value.selectedDate)
        vm.stepDate(-1)
        val prev = vm.uiState.first { it.selectedDate == LocalDate.of(2026, 12, 4) }
        assertFalse(prev.isToday)
    }

    @Test
    fun offlineStrip_showsOnlyWhenPendingAndOffline() = runTest {
        val vm = createVm(handoff = BleHandoffState.AwayOffline, pending = 3)
        val state = vm.uiState.first { it.loaded && it.profileName == "Alex" && it.pendingChanges == 3 }
        assertTrue(state.showOfflineStrip)
        val home = createVm(handoff = BleHandoffState.AtHome(), pending = 3)
        assertFalse(home.uiState.first { it.loaded && it.pendingChanges == 3 }.showOfflineStrip)
    }

    @Test
    fun refresh_atHome_runsWatchBleFirstAndFallsBackToServerIfUnpaired() = runTest {
        val calls = SyncCalls()
        val vm = createVm(handoff = BleHandoffState.AtHome(), calls = calls)
        vm.uiState.first { it.loaded }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, calls.watch)
        assertEquals(0, calls.server)
        assertFalse(vm.uiState.value.isRefreshing)

        val fallbackCalls = SyncCalls().apply { watchResult = BleSyncResult.NoWatchPaired }
        val fallbackVm = createVm(handoff = BleHandoffState.AtHome(), calls = fallbackCalls)
        fallbackVm.uiState.first { it.loaded }
        fallbackVm.refresh()
        advanceUntilIdle()
        assertEquals(1, fallbackCalls.watch)
        assertEquals(1, fallbackCalls.server)
    }

    @Test
    fun refresh_away_runsPhoneBleThenDoesNotDoubleSyncServer() = runTest {
        val calls = SyncCalls()
        val vm = createVm(handoff = BleHandoffState.AwayOnline("https://example.invalid"), calls = calls)
        vm.uiState.first { it.loaded }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, calls.watch)
        assertEquals(0, calls.server) // WatchBleManager already pushes via SyncCoordinator
    }

    @Test
    fun refresh_awayWithoutPairedWatch_fallsBackToServerSync() = runTest {
        val calls = SyncCalls().apply { watchResult = BleSyncResult.NoWatchPaired }
        val vm = createVm(handoff = BleHandoffState.AwayOnline("https://example.invalid"), calls = calls)
        vm.uiState.first { it.loaded }
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, calls.watch)
        assertEquals(1, calls.server)
        assertNotNull(vm.uiState.value)
    }
}
