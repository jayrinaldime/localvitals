package com.watchcompanion.app.ui.logs

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.SleepSessionEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.domain.DailyNoteCodec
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
class DailyNotesViewModelTest {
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
    fun saveNote_writesPendingPushOffline_andSupportsPartialSleepOverrides() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L) // 2026-12-05T04:00:00Z
        var syncTriggeredCount = 0

        val (vm, _) = createViewModel(scope, clock) { syncTriggeredCount++ }
        vm.uiState.first { it.activeUserId == 1L }

        // Partial sleep override: bedtime only, wake time omitted
        vm.setBedtime("23:15")
        vm.toggleSleepQuality(4)
        vm.setHadNap(true)
        vm.toggleTag("workout")
        vm.addCustomTag("Sauna Session")
        vm.updateNotesText("  Felt rested after morning session.  ")
        vm.saveNote()

        val saved = database.dailyNoteDao().observeNote(1L, "2026-12-05").first { it != null }
        vm.uiState.first { it.hasPersistedNote && it.syncIndicator == NoteSyncIndicator.PENDING_PUSH }
        assertNotNull(saved)
        assertEquals("23:15", saved?.actualSleepStart)
        assertNull(saved?.actualSleepEnd)
        assertEquals(4, saved?.actualSleepQuality)
        assertEquals(SyncState.PENDING_PUSH, saved?.syncState)
        assertEquals(clock.epochSeconds, saved?.updatedUtc)
        assertEquals("Felt rested after morning session.", saved?.notes)
        assertEquals(listOf("workout", "sauna-session"), DailyNoteCodec.parseTags(saved?.tagsJson))
        assertEquals(1, DailyNoteCodec.parseNapWindows(saved?.napWindowsJson).size)
        assertEquals(1, syncTriggeredCount)
        assertEquals(NoteSyncIndicator.PENDING_PUSH, vm.uiState.value.syncIndicator)
    }

    @Test
    fun deleteNote_setsDeletedUtcTombstoneAndHidesFromUiQueries() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)

        database.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-05",
                actualSleepStart = "23:00",
                actualSleepEnd = "07:00",
                notes = "To delete",
                createdUtc = 100L,
                updatedUtc = 200L,
                syncState = SyncState.SYNCED
            )
        )

        val (vm, _) = createViewModel(scope, clock) {}
        vm.uiState.first { it.hasPersistedNote }

        clock.epochSeconds = 1_796_444_000L
        vm.deleteNote()

        val pending = database.dailyNoteDao().getPendingPush(1L).ifEmpty {
            vm.uiState.first { !it.hasPersistedNote }
            database.dailyNoteDao().getPendingPush(1L)
        }
        assertNull(database.dailyNoteDao().observeNote(1L, "2026-12-05").first())
        assertEquals(1, pending.size)
        assertEquals(1_796_444_000L, pending.first().deletedUtc)
        assertEquals(SyncState.PENDING_PUSH, pending.first().syncState)
        assertFalse(vm.uiState.value.hasPersistedNote)
    }

    @Test
    fun draftProtection_preventsRoomSyncEmissionFromClobberingUnsavedEdits() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)

        database.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-05",
                actualSleepStart = "23:00",
                notes = "Original synced note",
                createdUtc = 100L,
                updatedUtc = 200L,
                syncState = SyncState.SYNCED
            )
        )

        val (vm, _) = createViewModel(scope, clock) {}
        vm.uiState.first { it.hasPersistedNote && it.notesText == "Original synced note" }

        // User starts editing locally without tapping Save yet
        vm.updateNotesText("Unfinished draft in progress")
        assertTrue(vm.uiState.value.hasUnsavedChanges)

        // Concurrent sync pull updates the same date in Room
        database.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-05",
                actualSleepStart = "22:45",
                actualSleepEnd = "06:50",
                notes = "Server updated note",
                createdUtc = 100L,
                updatedUtc = 500L,
                syncState = SyncState.SYNCED
            )
        )
        vm.uiState.first { it.hasPendingRemoteUpdate }

        // Unsaved draft MUST remain intact while flagging remote update
        assertEquals("Unfinished draft in progress", vm.uiState.value.notesText)
        assertTrue(vm.uiState.value.hasUnsavedChanges)
        assertTrue(vm.uiState.value.hasPendingRemoteUpdate)

        // Explicit reload discards local draft and adopts server state
        vm.reloadFromPersisted()
        assertEquals("Server updated note", vm.uiState.value.notesText)
        assertEquals("22:45", vm.uiState.value.actualSleepStart)
        assertFalse(vm.uiState.value.hasUnsavedChanges)
        assertFalse(vm.uiState.value.hasPendingRemoteUpdate)
    }

    @Test
    fun dateStepper_navigatesAcrossDatesAndHydratesPerDate() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L)

        database.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-04",
                notes = "Yesterday note",
                createdUtc = 100L,
                updatedUtc = 200L,
                syncState = SyncState.SYNCED
            )
        )

        val (vm, _) = createViewModel(scope, clock) {}
        vm.uiState.first { it.activeUserId == 1L }
        assertEquals(LocalDate.of(2026, 12, 5), vm.uiState.value.selectedDate)
        assertEquals("", vm.uiState.value.notesText)

        vm.stepDate(-1L)
        vm.uiState.first { it.selectedDate == LocalDate.of(2026, 12, 4) && it.hasPersistedNote }
        assertEquals(LocalDate.of(2026, 12, 4), vm.uiState.value.selectedDate)
        assertEquals("Yesterday note", vm.uiState.value.notesText)
        assertEquals(NoteSyncIndicator.SYNCED, vm.uiState.value.syncIndicator)
    }

    @Test
    fun manualSleepTimes_updateLiveDurationAndWatchDiffImmediately() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(epochSeconds = 1_796_443_200L) // 2026-12-05T04:00:00Z

        // Watch session: 23:00 -> 06:00 UTC (420m)
        val watchStartUtc = 1_796_425_200L
        database.telemetryDao().upsertSleepSession(
            SleepSessionEntity(
                sessionKey = "watch-1",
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
            )
        )

        val (vm, _) = createViewModel(scope, clock) {}
        vm.uiState.first { it.activeUserId == 1L && it.watchSleepTotalMin == 420 }
        assertEquals("23:00", vm.uiState.value.watchSleepStart)
        assertEquals("06:00", vm.uiState.value.watchSleepEnd)
        assertNull(vm.uiState.value.effectiveSleepDurationMin)

        // Partial override: set wake time only -> pairs with watch 23:00 => 510m (+90m vs watch)
        vm.setWakeTime("07:30")
        assertEquals(510, vm.uiState.value.effectiveSleepDurationMin)
        assertEquals(90, vm.uiState.value.watchSleepDiffMin)

        // Full override: 22:30 -> 07:30 => 540m (+120m vs watch)
        vm.setBedtime("22:30")
        assertEquals(540, vm.uiState.value.effectiveSleepDurationMin)
        assertEquals(120, vm.uiState.value.watchSleepDiffMin)

        // Clearing resets live duration counter
        vm.clearSleepTimes()
        assertNull(vm.uiState.value.effectiveSleepDurationMin)
        assertNull(vm.uiState.value.watchSleepDiffMin)
    }

    private suspend fun createViewModel(
        scope: CoroutineScope,
        clock: FakeClock,
        onSync: () -> Unit
    ): Pair<DailyNotesViewModel, PreferencesRepository> {
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "notes_prefs_${System.nanoTime()}.preferences_pb") }
            )
        )
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                isDefault = true,
                unitSystem = "metric",
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        prefs.setActiveProfile(1L, "alex")
        val vm = DailyNotesViewModel(
            DailyNotesDependencies(
                dailyNoteDao = database.dailyNoteDao(),
                profileDao = database.profileDao(),
                preferencesRepository = prefs,
                onTriggerForegroundSync = onSync,
                clock = clock,
                zoneId = ZoneOffset.UTC,
                dashboardDao = database.dashboardDao()
            )
        )
        return vm to prefs
    }
}
