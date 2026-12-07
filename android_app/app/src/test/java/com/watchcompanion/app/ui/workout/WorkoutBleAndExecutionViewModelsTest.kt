package com.watchcompanion.app.ui.workout

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.ble.WorkoutBleConnectionState
import com.watchcompanion.app.ble.WorkoutBleSessionController
import com.watchcompanion.app.ble.WorkoutBleSessionDependencies
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.Packet16
import com.watchcompanion.app.ble.protocol.WorkoutSportType
import com.watchcompanion.app.ble.transport.GattNotification
import com.watchcompanion.app.ble.transport.GattTransport
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.ble.transport.GattWriteType
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.DeviceAssignmentEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.FakeGattTransport
import com.watchcompanion.app.testutil.FakeWatchSimulator
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
class WorkoutBleAndExecutionViewModelsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: WatchDatabase
    private lateinit var clock: FakeClock

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1_765_000_000L)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private suspend fun seedUserAndWatch(userId: Long = 1L) {
        db.profileDao().upsertProfile(
            UserProfileEntity(
                userId = userId,
                slug = "tester",
                displayName = "Tester",
                unitSystem = "metric",
                birthYear = 1996,
                isDefault = true,
                createdUtc = clock.epochSeconds,
                updatedUtc = clock.epochSeconds
            )
        )
        db.profileDao().upsertDevice(
            DeviceEntity(
                deviceMac = "AA:BB:CC:DD:EE:FF",
                name = "HK13_XXXX",
                firstSeenUtc = clock.epochSeconds,
                lastSeenUtc = clock.epochSeconds
            )
        )
        db.profileDao().upsertDeviceAssignment(
            DeviceAssignmentEntity(
                userId = userId,
                deviceMac = "AA:BB:CC:DD:EE:FF",
                assignedAtUtc = clock.epochSeconds,
                isActive = true
            )
        )
    }

    private fun buildHandoffController(scope: TestScope): BleHandoffController {
        val dsFile = File(tempFolder.root, "prefs_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { dsFile }
        val prefsRepo = PreferencesRepository(dataStore)
        val tokenProvider = object : BearerTokenProvider {
            override fun currentToken(): String? = null
            override suspend fun refreshFromStore(): String? = null
            override fun updateCachedToken(token: String?) = Unit
        }
        val apiFactory = WatchApiClientFactory(tokenProvider)
        val resolver = ServerEndpointResolver(
            preferencesRepository = prefsRepo,
            tokenProvider = tokenProvider,
            apiClientFactory = apiFactory,
            dispatchers = TestCoroutineDispatchers(StandardTestDispatcher(scope.testScheduler))
        )
        val ssidProvider = object : WifiSsidProvider {
            override val currentSsid: StateFlow<String?> = MutableStateFlow("HomeWifi")
            override fun start() = Unit
            override fun stop() = Unit
        }
        return BleHandoffController(prefsRepo, resolver, ssidProvider)
    }

    private suspend fun seedStrengthFixtures() {
        db.workoutDao().upsertExercise(
            WorkoutExerciseEntity(
                userId = 1L,
                clientUuid = "ex-bench",
                name = "Chest Press",
                muscleGroup = "chest",
                weightBasis = "total",
                formCues = "Keep shoulder blades pinched.",
                demoVideoUrl = "https://youtube.com/watch?v=abc123",
                createdUtc = clock.epochSeconds,
                updatedUtc = clock.epochSeconds
            )
        )
        db.workoutDao().upsertPlanItems(
            listOf(
                WorkoutPlanItemEntity(
                    userId = 1L,
                    clientUuid = "pi-bench",
                    planClientUuid = "plan-1",
                    exerciseClientUuid = "ex-bench",
                    targetSets = 3,
                    targetRepsMin = 5,
                    targetRepsMax = 8,
                    targetWeightKg = 60.0,
                    restSec = 60,
                    createdUtc = clock.epochSeconds,
                    updatedUtc = clock.epochSeconds
                )
            )
        )
        db.workoutDao().upsertSessionItems(
            listOf(
                WorkoutSessionItemEntity(
                    userId = 1L,
                    clientUuid = "si-bench",
                    sessionClientUuid = "sess-1",
                    exerciseClientUuid = "ex-bench",
                    planItemClientUuid = "pi-bench",
                    itemType = "strength",
                    status = "in_progress",
                    plannedOrder = 0,
                    createdUtc = clock.epochSeconds,
                    updatedUtc = clock.epochSeconds
                )
            )
        )
    }

    private suspend fun seedCardioFixtures(sessionUuid: String = "sess-cardio", itemUuid: String = "si-cardio") {
        db.workoutDao().upsertExercise(
            WorkoutExerciseEntity(
                userId = 1L,
                clientUuid = "ex-treadmill",
                name = "Treadmill Run",
                muscleGroup = "cardio",
                equipmentType = "cardio",
                createdUtc = clock.epochSeconds,
                updatedUtc = clock.epochSeconds
            )
        )
        db.workoutDao().upsertSession(
            WorkoutSessionEntity(
                userId = 1L,
                clientUuid = sessionUuid,
                localDate = "2026-12-07",
                workoutType = "cardio",
                startTsUtc = clock.epochSeconds,
                createdUtc = clock.epochSeconds,
                updatedUtc = clock.epochSeconds
            )
        )
        db.workoutDao().upsertSessionItems(
            listOf(
                WorkoutSessionItemEntity(
                    userId = 1L,
                    clientUuid = itemUuid,
                    sessionClientUuid = sessionUuid,
                    exerciseClientUuid = "ex-treadmill",
                    itemType = "cardio",
                    status = "in_progress",
                    plannedOrder = 0,
                    createdUtc = clock.epochSeconds,
                    updatedUtc = clock.epochSeconds
                )
            )
        )
    }

    @Test
    fun `WorkoutBleSessionController streams 0x77 0x78, downsamples 5s HR, and releases handoff`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        seedUserAndWatch()
        seedCardioFixtures(sessionUuid = "sess-ble-1", itemUuid = "si-ble-1")

        val fakeTransport = RecordingGattTransport(FakeGattTransport(FakeWatchSimulator()))
        val handoff = buildHandoffController(this)
        val handoffField = BleHandoffController::class.java.getDeclaredField("_handoffState").apply {
            isAccessible =
                true
        }
        @Suppress("UNCHECKED_CAST")
        (handoffField.get(handoff) as MutableStateFlow<BleHandoffState>).value = BleHandoffState.AtHome("HomeWifi")
        assertTrue(handoff.isPhoneBlePausedByHomeServer())

        var serviceActive = false
        val controller = WorkoutBleSessionController(
            WorkoutBleSessionDependencies(
                profileDao = db.profileDao(),
                bleSyncQueryDao = db.bleSyncQueryDao(),
                workoutDao = db.workoutDao(),
                bleHandoffController = handoff,
                transportFactory = GattTransportFactory { fakeTransport },
                clock = clock,
                dispatchers = TestCoroutineDispatchers(dispatcher),
                scope = backgroundScope,
                onServiceStateChange = { serviceActive = it }
            )
        )

        controller.startSession(1L, "sess-ble-1", WorkoutSportType.RUNNING, birthYear = 1996)
        advanceTimeBy(100L)
        runCurrent()
        assertTrue(serviceActive)
        assertFalse(handoff.isPhoneBlePausedByHomeServer())
        assertEquals(WorkoutBleConnectionState.CONNECTED, controller.state.value.connectionState)

        clock.epochSeconds += 2L
        fakeTransport.emitNotification(
            GattNotification(BleConstants.UART_NOTIFY_UUID, buildWorkoutTelemetry(145, 120, 18))
        )
        runCurrent()
        assertEquals(1, db.workoutDao().getHrSamplesForSession(1L, "sess-ble-1").size)

        clock.epochSeconds += 4L
        fakeTransport.emitNotification(
            GattNotification(BleConstants.UART_NOTIFY_UUID, buildWorkoutTelemetry(152, 140, 22))
        )
        runCurrent()
        assertEquals(2, db.workoutDao().getHrSamplesForSession(1L, "sess-ble-1").size)

        controller.pauseSession()
        advanceTimeBy(100L)
        controller.resumeSession()
        advanceTimeBy(100L)
        controller.stopSession()
        advanceTimeBy(100L)
        runCurrent()

        assertFalse(serviceActive)
        assertTrue(handoff.isPhoneBlePausedByHomeServer())
        val sentActions = fakeTransport.writtenPackets
            .mapNotNull { runCatching { Packet16.parseFrame(it) }.getOrNull() }
            .filter { it.cmdId == BleConstants.CMD_WORKOUT_CONTROL }
            .map { it.payload14[0].toInt() and 0xFF }
        assertEquals(listOf(1, 2, 3, 4), sentActions)
    }

    @Test
    fun `StrengthExecutionViewModel edits 5-4-3 sets, starts rest timer, and finishes item`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        seedUserAndWatch()
        seedStrengthFixtures()

        val vm = StrengthExecutionViewModel(
            deps = StrengthExecutionDependencies(
                profileDao = db.profileDao(),
                workoutDao = db.workoutDao(),
                clock = clock,
                dispatchers = TestCoroutineDispatchers(dispatcher)
            ),
            sessionClientUuid = "sess-1",
            sessionItemClientUuid = "si-bench"
        )
        runCurrent()

        val initialSets = vm.uiState.value.sets
        assertEquals(3, initialSets.size)
        assertEquals("https://youtube.com/watch?v=abc123", vm.uiState.value.validDemoUrl)

        vm.updateSetReps(initialSets[1].clientUuid, 4)
        vm.updateSetReps(initialSets[2].clientUuid, 3)
        runCurrent()
        initialSets.forEach { vm.toggleSetCompleted(it.clientUuid) }
        runCurrent()

        assertTrue(vm.uiState.value.restTimer.isRunning)
        assertEquals(720.0, vm.uiState.value.liveVolumeKg, 0.01)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(59, vm.uiState.value.restTimer.remainingSec)

        var finishedCalled = false
        vm.markExerciseFinished { finishedCalled = true }
        runCurrent()
        assertTrue(finishedCalled)
        assertEquals("completed", db.workoutDao().getSessionItemByUuid(1L, "si-bench")?.status)
    }

    @Test
    fun `CardioExecutionViewModel overrides calories from treadmill and saves session`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        seedUserAndWatch()
        seedCardioFixtures()

        val fakeTransport = RecordingGattTransport(FakeGattTransport(FakeWatchSimulator()))
        val bleController = WorkoutBleSessionController(
            WorkoutBleSessionDependencies(
                profileDao = db.profileDao(),
                bleSyncQueryDao = db.bleSyncQueryDao(),
                workoutDao = db.workoutDao(),
                bleHandoffController = buildHandoffController(this),
                transportFactory = GattTransportFactory { fakeTransport },
                clock = clock,
                dispatchers = TestCoroutineDispatchers(dispatcher),
                scope = backgroundScope
            )
        )

        val vm = CardioExecutionViewModel(
            deps = CardioExecutionDependencies(
                profileDao = db.profileDao(),
                workoutDao = db.workoutDao(),
                bleController = bleController,
                clock = clock,
                dispatchers = TestCoroutineDispatchers(dispatcher)
            ),
            sessionClientUuid = "sess-cardio",
            sessionItemClientUuid = "si-cardio"
        )
        runCurrent()

        vm.startLiveHr()
        advanceTimeBy(100L)
        runCurrent()
        assertTrue(vm.uiState.value.liveState.isActive)

        vm.selectCaloriesSource(CardioExecutionViewModel.SOURCE_TREADMILL)
        vm.updateCaloriesInput("345")
        vm.updateDistanceInput("4200")
        runCurrent()

        var finished = false
        vm.finishAndSave { finished = true }
        advanceTimeBy(1_000L)
        runCurrent()

        assertTrue(finished)
        assertFalse(bleController.state.value.isActive)
        val savedItem = db.workoutDao().getSessionItemByUuid(1L, "si-cardio")
        assertEquals("completed", savedItem?.status)
        assertEquals(345.0, savedItem?.caloriesBurned ?: 0.0, 0.01)
        assertEquals(4200, savedItem?.distanceM)
        assertEquals("treadmill", db.workoutDao().getSessionByUuid(1L, "sess-cardio")?.caloriesSource)
    }

    private class RecordingGattTransport(private val delegate: FakeGattTransport) : GattTransport by delegate {
        val writtenPackets = mutableListOf<ByteArray>()

        override val notifications: SharedFlow<GattNotification>
            get() = delegate.notifications

        suspend fun emitNotification(note: GattNotification) {
            val field = FakeGattTransport::class.java.getDeclaredField("_notifications").apply {
                isAccessible = true
            }
            @Suppress("UNCHECKED_CAST")
            (field.get(delegate) as MutableSharedFlow<GattNotification>).emit(note)
        }

        override suspend fun writeCharacteristic(
            serviceUuid: UUID,
            characteristicUuid: UUID,
            value: ByteArray,
            writeType: GattWriteType
        ) {
            writtenPackets += value.copyOf()
            delegate.writeCharacteristic(serviceUuid, characteristicUuid, value, writeType)
        }
    }

    private fun buildWorkoutTelemetry(hrBpm: Int, steps: Int, kcal: Int): ByteArray {
        val p = ByteArray(Packet16.MAX_PAYLOAD_SIZE)
        p[0] = WorkoutSportType.RUNNING.toByte()
        p[1] = 1
        p[2] = 0
        p[3] = 30
        p[4] = hrBpm.toByte()
        p[5] = ((steps ushr 16) and 0xFF).toByte()
        p[6] = ((steps ushr 8) and 0xFF).toByte()
        p[7] = (steps and 0xFF).toByte()
        val cal = kcal * 1000
        p[11] = ((cal ushr 16) and 0xFF).toByte()
        p[12] = ((cal ushr 8) and 0xFF).toByte()
        p[13] = (cal and 0xFF).toByte()
        return Packet16.buildFrame(BleConstants.CMD_WORKOUT_TELEMETRY, p)
    }
}
