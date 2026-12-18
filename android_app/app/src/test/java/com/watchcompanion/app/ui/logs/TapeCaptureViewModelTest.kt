package com.watchcompanion.app.ui.logs

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.protocol.TapeBodyPart
import com.watchcompanion.app.ble.tape.RenphoTapeClient
import com.watchcompanion.app.ble.tape.TapeBleEvent
import com.watchcompanion.app.ble.tape.TapeConnectionState
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.testutil.FakeClock
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TapeCaptureViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var database: WatchDatabase
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var fakeTapeClient: FakeRenphoTapeClient

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .setQueryExecutor(testDispatcher.asExecutor())
            .setTransactionExecutor(testDispatcher.asExecutor())
            .allowMainThreadQueries()
            .build()
        prefsRepo = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                produceFile = { File(tempFolder.newFolder(), "prefs.preferences_pb") }
            )
        )
        fakeTapeClient = FakeRenphoTapeClient()
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `live to manual fallback preserves locked values and dispatches 0x93 jump`() = runTest(testDispatcher) {
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                timezone = "UTC",
                unitSystem = "metric",
                isDefault = true,
                createdUtc = 1_765_000_000L,
                updatedUtc = 1_765_000_000L
            )
        )
        prefsRepo.setActiveProfile(1L, "alex")

        var syncCount = 0
        val vm = TapeCaptureViewModel(
            deps = TapeCaptureDependencies(
                tapeDao = database.tapeDao(),
                profileDao = database.profileDao(),
                preferencesRepository = prefsRepo,
                renphoTapeClient = fakeTapeClient,
                onTriggerForegroundSync = { syncCount++ },
                clock = FakeClock(1_765_000_100L)
            )
        )
        advanceUntilIdle()

        // Connect live tape
        fakeTapeClient.connectionState.value = TapeConnectionState.Connected("R-Y002", "AA:BB:CC:DD:EE:11")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isLiveMode)

        // Tap Abdomen -> sends 0x93 jump
        vm.selectPart("abdomen")
        advanceUntilIdle()
        assertEquals(listOf(TapeBodyPart.ABDOMEN), fakeTapeClient.jumpedParts)

        // Receive SavePart event -> locks abdomen
        fakeTapeClient.events.emit(TapeBleEvent.SavePart(TapeBodyPart.ABDOMEN, 83.2))
        advanceUntilIdle()
        assertEquals(83.2, vm.uiState.value.lockedPartsCm.getValue("abdomen"), 0.001)

        // Tape goes to sleep -> graceful fallback to Manual without losing locked abdomen
        fakeTapeClient.connectionState.value = TapeConnectionState.Sleeping
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLiveMode)
        assertTrue(vm.uiState.value.fellBackToManualOnSleep)
        assertEquals(83.2, vm.uiState.value.lockedPartsCm.getValue("abdomen"), 0.001)

        // Switch preset preserves locked values
        vm.savePreset(null, "Arm Day", listOf("left_arm", "right_arm"))
        advanceUntilIdle()
        assertEquals(83.2, vm.uiState.value.lockedPartsCm.getValue("abdomen"), 0.001)
        assertEquals(listOf("left_arm", "right_arm"), vm.uiState.value.visiblePartKeys)
        assertEquals("left_arm", vm.uiState.value.activePartKey)

        // Custom-ordered preset starting with hip -> waist -> neck starts on hip, not neck
        vm.savePreset(null, "Custom Order", listOf("hip", "waist", "neck"))
        advanceUntilIdle()
        assertEquals(listOf("hip", "waist", "neck"), vm.uiState.value.visiblePartKeys)
        assertEquals("hip", vm.uiState.value.activePartKey)

        // Switching back to All Parts and then selecting Custom Order starts on hip again
        vm.selectPreset(null)
        vm.selectPart("neck")
        val customPresetUuid = vm.uiState.value.presets.first { it.name == "Custom Order" }.clientUuid
        vm.selectPreset(customPresetUuid)
        assertEquals("hip", vm.uiState.value.activePartKey)

        // Save session persists to Room and triggers foreground sync
        vm.saveSession()
        advanceUntilIdle()
        val sessions = database.tapeDao().observeSessions(1L).first()
        assertEquals(1, sessions.size)
        assertTrue(syncCount >= 1)
    }
}

private class FakeRenphoTapeClient : RenphoTapeClient {
    override val connectionState = MutableStateFlow<TapeConnectionState>(TapeConnectionState.Idle)
    override val events = MutableSharedFlow<TapeBleEvent>(extraBufferCapacity = 16)
    val jumpedParts = mutableListOf<TapeBodyPart>()

    override fun startPassiveScan(autoConnect: Boolean) = Unit
    override fun stop() = Unit
    override suspend fun jumpToPart(part: TapeBodyPart) {
        jumpedParts.add(part)
    }
    override suspend fun pullOfflineSessions(count: Int) = Unit
    override suspend fun ackOffline() = Unit
}
