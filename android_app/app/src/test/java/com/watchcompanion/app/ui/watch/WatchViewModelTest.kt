package com.watchcompanion.app.ui.watch

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.LiveMeasurementState
import com.watchcompanion.app.ble.WatchBleManager
import com.watchcompanion.app.ble.WatchBleManagerDependencies
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.ConfigSyncStatus
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.ble.transport.WatchScanner
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.sync.RetentionPruner
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.data.sync.SyncCoordinatorDependencies
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.FakeGattTransport
import com.watchcompanion.app.testutil.FakeWatchSimulator
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var database: WatchDatabase
    private lateinit var lanServer: MockWebServer
    private val activeScopes = mutableListOf<CoroutineScope>()
    private val activeViewModelStores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        lanServer = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        activeViewModelStores.forEach { it.clear() }
        activeViewModelStores.clear()
        activeScopes.forEach { it.cancel() }
        activeScopes.clear()
        shadowOf(Looper.getMainLooper()).idle()
        database.close()
        Dispatchers.resetMain()
        lanServer.shutdown()
    }

    private class FakeWifiProvider(initialSsid: String?) : WifiSsidProvider {
        val mutableSsid = MutableStateFlow(initialSsid)
        override val currentSsid: StateFlow<String?> = mutableSsid
        override fun start() = Unit
        override fun stop() = Unit
    }

    private class NullTokenProvider : BearerTokenProvider {
        override fun currentToken(): String? = null
        override suspend fun refreshFromStore(): String? = null
        override fun updateCachedToken(token: String?) = Unit
    }

    private class FakeWatchScanner(private val devices: List<ScannedWatch>) : WatchScanner {
        override fun scan(): Flow<ScannedWatch> = flow {
            devices.forEach { emit(it) }
        }
    }

    private data class VmHarness(
        val vm: WatchViewModel,
        val simulator: FakeWatchSimulator,
        val handoff: BleHandoffController,
        val wifiProvider: FakeWifiProvider,
        val bleManager: WatchBleManager
    )

    private suspend fun seedPrefsAndDefaultProfile(
        dispatcher: kotlinx.coroutines.test.TestDispatcher,
        localServerUrl: String
    ): PreferencesRepository {
        val prefsScope = CoroutineScope(SupervisorJob() + dispatcher).also(activeScopes::add)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.root, "watch_vm_${System.nanoTime()}.preferences_pb") }
            )
        )
        prefs.setServerUrls(localServerUrl = localServerUrl, remoteServerUrl = "")
        prefs.setHomeWifiSsids(setOf("MyHomeWiFi"))
        prefs.setActiveProfile(1L, "alex")
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                timezone = "Asia/Tokyo",
                unitSystem = "metric",
                isDefault = true,
                createdUtc = 1_700_000_000L,
                updatedUtc = 1_700_000_000L,
                profileSyncState = SyncState.SYNCED
            )
        )
        return prefs
    }

    private suspend fun TestScope.createVm(ssid: String? = null, localServerUrl: String = ""): VmHarness {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val dispatchers = TestCoroutineDispatchers(dispatcher)
        val anchorEpoch = LocalDate.of(2026, 12, 5)
            .atTime(9, 0)
            .toInstant(ZoneOffset.ofHours(9))
            .epochSecond
        val clock = FakeClock(anchorEpoch)
        val prefs = seedPrefsAndDefaultProfile(dispatcher, localServerUrl)

        val tokenProvider = NullTokenProvider()
        val apiFactory = WatchApiClientFactory(tokenProvider, enableDebugLogging = false)
        val resolver = ServerEndpointResolver(prefs, tokenProvider, apiFactory, dispatchers)
        val wifi = FakeWifiProvider(ssid)
        val handoff = BleHandoffController(prefs, resolver, wifi)
        val avatarStorage = AvatarStorage(context, dispatchers)
        val retentionPruner = RetentionPruner(context, database.retentionDao(), clock, dispatchers)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher).also(activeScopes::add)
        val syncCoordinator = SyncCoordinator(
            SyncCoordinatorDependencies(
                database = database,
                preferencesRepository = prefs,
                endpointResolver = resolver,
                apiClientFactory = apiFactory,
                avatarStorage = avatarStorage,
                retentionPruner = retentionPruner,
                bleHandoffController = handoff,
                applicationScope = appScope,
                clock = clock,
                dispatchers = dispatchers
            )
        )
        val simulator = FakeWatchSimulator()
        val bleManager = WatchBleManager(
            WatchBleManagerDependencies(
                database = database,
                preferencesRepository = prefs,
                syncCoordinator = syncCoordinator,
                bleHandoffController = handoff,
                transportFactory = GattTransportFactory { FakeGattTransport(simulator) },
                applicationScope = appScope,
                clock = clock,
                dispatchers = dispatchers,
                zoneIdProvider = { ZoneId.ofOffset("UTC", ZoneOffset.ofHours(9)) }
            )
        )
        val scanner = FakeWatchScanner(
            listOf(ScannedWatch(MAC, "HK13_XXXX", rssi = -54, isLikelyWatch = true))
        )
        val vm = WatchViewModel(
            WatchDependencies(
                profileDao = database.profileDao(),
                dashboardDao = database.dashboardDao(),
                deviceConfigDao = database.deviceConfigDao(),
                preferencesRepository = prefs,
                bleHandoffController = handoff,
                watchBleManager = bleManager,
                watchScanner = scanner,
                clock = clock
            )
        )
        ViewModelStore().also {
            it.put("watch", vm)
            activeViewModelStores.add(it)
        }
        return VmHarness(vm, simulator, handoff, wifi, bleManager)
    }

    @Test
    fun `unpaired scan and pair saves DeviceEntity and PENDING_PUSH assignment`() = runTest {
        val h = createVm()
        advanceUntilIdle()
        assertFalse(h.vm.uiState.value.isWatchPaired)

        h.vm.openPairingSheet()
        h.vm.startBleScan()
        val scannedState = h.vm.uiState.first { it.scanResults.isNotEmpty() }
        assertEquals(1, scannedState.scanResults.size)

        h.vm.pairScannedWatch(scannedState.scanResults.single())
        val pairedState = h.vm.uiState.firstPaired()
        assertTrue(pairedState.isWatchPaired)
        assertEquals(MAC, pairedState.pairedWatch?.deviceMac)
        val assignments = database.profileDao().getPendingAssignments(1L)
        assertEquals(1, assignments.size)
        assertEquals(SyncState.PENDING_PUSH, assignments.single().syncState)
    }

    @Test
    fun `at home sensor update queues desired config while away writes BLE and syncs`() = runTest {
        val h = createVm(ssid = "MyHomeWiFi", localServerUrl = lanServer.url("/").toString())
        lanServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        h.handoff.evaluateHandoff()
        advanceUntilIdle()

        h.vm.openPairingSheet()
        h.vm.startBleScan()
        val scanned = h.vm.uiState.first { it.scanResults.isNotEmpty() }.scanResults.single()
        h.vm.pairScannedWatch(scanned)
        h.vm.uiState.firstPaired()

        // At Home -> queues desired_device_configs without touching watch simulator
        lanServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        h.vm.updateHrConfig(enabled = true, intervalMin = 15)
        val queuedState = h.vm.uiState.first {
            it.feedback == WatchFeedback.ConfigQueuedHome &&
                it.sensorSettings.hrContinuous.status == ConfigSyncStatus.PENDING
        }
        assertEquals(WatchFeedback.ConfigQueuedHome, queuedState.feedback)
        assertEquals(ConfigSyncStatus.PENDING, queuedState.sensorSettings.hrContinuous.status)
        assertEquals(10, h.simulator.hrIntervalMin)

        // Transition Away -> direct BLE write & synced badge
        h.wifiProvider.mutableSsid.value = "CoffeeShop"
        h.handoff.evaluateHandoff()
        h.vm.updateSimpleSensorConfig(SensorConfigCodecs.CONFIG_KEY_SPO2, enabled = true)
        val syncedConfigState = h.vm.uiState.first {
            it.feedback == WatchFeedback.ConfigAppliedBle &&
                it.sensorSettings.spo2Timed.status == ConfigSyncStatus.SYNCED
        }
        assertEquals(WatchFeedback.ConfigAppliedBle, syncedConfigState.feedback)
        assertTrue(h.simulator.spo2Enabled)
        assertEquals(ConfigSyncStatus.SYNCED, syncedConfigState.sensorSettings.spo2Timed.status)

        // BLE Sync & Find Watch
        h.bleManager.syncWatch(forceOverride = true)
        val syncedBatteryState = h.vm.uiState.first { it.latestBattery != null }
        assertNotNull(syncedBatteryState.latestBattery)
        assertEquals(84, syncedBatteryState.latestBattery?.levelPct)

        h.vm.findWatch()
        val findState = h.vm.uiState.first { it.feedback == WatchFeedback.FindWatchSent }
        assertEquals(WatchFeedback.FindWatchSent, findState.feedback)
    }

    @Test
    fun `live measurement starts stream and stopLiveMeasurement always dispatches 0x6A`() = runTest {
        val h = createVm()
        advanceUntilIdle()
        h.vm.openPairingSheet()
        h.vm.startBleScan()
        val scanned = h.vm.uiState.first { it.scanResults.isNotEmpty() }.scanResults.single()
        h.vm.pairScannedWatch(scanned)
        h.vm.uiState.firstPaired()

        h.vm.startLiveMeasurement(LiveMetricType.HR)
        h.vm.uiState.first { it.liveMeasurementState is LiveMeasurementState.Reading }
        assertTrue(h.simulator.sentRawCommands.contains(BleConstants.CMD_LIVE_START))

        h.vm.stopLiveMeasurement()
        val stoppedState = h.vm.uiState.first { it.activeLiveMetric == null }
        assertNull(stoppedState.activeLiveMetric)
        assertTrue(h.simulator.sentRawCommands.contains(BleConstants.CMD_LIVE_STOP))
    }

    private suspend fun StateFlow<WatchUiState>.firstPaired(): WatchUiState =
        first { it.isWatchPaired && !it.showPairingSheet }

    private companion object {
        const val MAC = "AA:BB:CC:DD:EE:FF"
    }
}
