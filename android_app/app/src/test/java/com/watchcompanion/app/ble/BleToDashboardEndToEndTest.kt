package com.watchcompanion.app.ble

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.ble.transport.ScannedWatch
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
import com.watchcompanion.app.ui.detail.DetailInputs
import com.watchcompanion.app.ui.detail.DetailRange
import com.watchcompanion.app.ui.detail.MetricChartBuilder
import com.watchcompanion.app.ui.detail.MetricType
import com.watchcompanion.app.ui.today.TodayDependencies
import com.watchcompanion.app.ui.today.TodayViewModel
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockWebServer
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
import org.robolectric.annotation.Config

/** Mock BLE (FakeWatchSimulator) → WatchBleManager → Room → TodayViewModel / chart builder. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BleToDashboardEndToEndTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var database: WatchDatabase
    private lateinit var lanServer: MockWebServer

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
        Dispatchers.resetMain()
        database.close()
        lanServer.shutdown()
    }

    private class FakeWifiSsidProvider(initialSsid: String? = null) : WifiSsidProvider {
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

    private data class Harness(
        val manager: WatchBleManager,
        val simulator: FakeWatchSimulator,
        val transports: MutableList<FakeGattTransport>,
        val prefs: PreferencesRepository,
        val ssidProvider: FakeWifiSsidProvider,
        val clock: FakeClock
    )

    private suspend fun TestScope.createHarness(ssid: String? = null, localServerUrl: String = ""): Harness {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = TestCoroutineDispatchers(dispatcher)
        val anchorEpoch = LocalDate.of(2026, 12, 5)
            .atTime(9, 0)
            .toInstant(ZoneOffset.ofHours(9))
            .epochSecond
        val clock = FakeClock(anchorEpoch)
        val prefsFile = File(tempFolder.root, "ble_mgr_${System.nanoTime()}.preferences_pb")
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { prefsFile }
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

        val tokenProvider = NullTokenProvider()
        val apiFactory = WatchApiClientFactory(tokenProvider, enableDebugLogging = false)
        val resolver = ServerEndpointResolver(prefs, tokenProvider, apiFactory, dispatchers)
        val ssidProvider = FakeWifiSsidProvider(ssid)
        val handoff = BleHandoffController(prefs, resolver, ssidProvider)
        val avatarStorage = AvatarStorage(context, dispatchers)
        val retentionPruner = RetentionPruner(context, database.retentionDao(), clock, dispatchers)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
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
        val transports = mutableListOf<FakeGattTransport>()
        val manager = WatchBleManager(
            WatchBleManagerDependencies(
                database = database,
                preferencesRepository = prefs,
                syncCoordinator = syncCoordinator,
                bleHandoffController = handoff,
                transportFactory = GattTransportFactory {
                    FakeGattTransport(simulator).also { transports += it }
                },
                applicationScope = appScope,
                clock = clock,
                dispatchers = dispatchers,
                zoneIdProvider = { ZoneId.ofOffset("UTC", ZoneOffset.ofHours(9)) }
            )
        )
        return Harness(manager, simulator, transports, prefs, ssidProvider, clock)
    }

    @Test
    fun `synthetic HK13 watch data surfaces as matching Today KPIs and chart series`() = runTest {
        val h = createHarness()
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -58, isLikelyWatch = true))
        assertTrue(h.manager.syncWatch() is BleSyncResult.Completed)

        val dao = database.dashboardDao()
        val hrRows = dao.observeHeartRateRange(1L, "2026-01-01", "2026-12-31").first()
        assertTrue(hrRows.isNotEmpty())
        val hrDate = hrRows.first().localDate
        val groundTruthBpm = hrRows.filter { it.localDate == hrDate }.map { it.bpm }

        val vm = TodayViewModel(
            TodayDependencies(
                dashboardDao = dao,
                bodyLogDao = database.bodyLogDao(),
                dailyNoteDao = database.dailyNoteDao(),
                profileDao = database.profileDao(),
                preferencesRepository = h.prefs,
                pendingCountFlow = flowOf(0),
                handoffState = { BleHandoffState.AwayOffline },
                syncServer = {},
                syncWatch = { BleSyncResult.Completed(0L, 0) },
                hasPairedWatch = flowOf(true),
                clock = h.clock,
                zoneId = ZoneOffset.ofHours(9)
            )
        )
        vm.selectDate(LocalDate.parse(hrDate))
        val state = vm.uiState.first { it.loaded && it.selectedDate.toString() == hrDate && it.summary.hrMax != null }
        assertEquals(groundTruthBpm.max(), state.summary.hrMax)
        assertEquals(groundTruthBpm.min(), state.summary.hrMin)
        assertFalse(state.isEmpty)

        // Steps ground truth from FakeWatchSimulator today-totals (6420 steps)
        vm.selectDate(LocalDate.of(2026, 12, 5))
        val stepsState = vm.uiState.first { it.selectedDate == LocalDate.of(2026, 12, 5) && it.summary.steps != null }
        assertEquals(6420, stepsState.summary.steps)
        assertEquals(64, stepsState.summary.stepsGoalPct)

        // Chart series for same date derived from the same Room rows
        val spec = MetricChartBuilder.build(
            MetricType.HEART_RATE,
            DetailRange.D1,
            LocalDate.parse(hrDate),
            DetailInputs(heartRate = hrRows)
        ).panels.single()
        assertEquals(groundTruthBpm.size, spec.points.count { it.value != null })
        assertEquals(groundTruthBpm.max().toDouble(), spec.points.mapNotNull { it.value }.max(), 0.0)

        val stress = dao.observeStress30mRange(1L, "2026-01-01", "2026-12-31").first()
        val hrv = dao.observeHrv30mRange(1L, "2026-01-01", "2026-12-31").first()
        val spo2 = dao.observeSpo2HourlyRange(1L, "2026-01-01", "2026-12-31").first()
        assertEquals(4, stress.size)
        assertEquals(4, hrv.size)
        assertTrue(spo2.isNotEmpty())
        val sleep = dao.observeSleepSessionsRange(1L, "2026-01-01", "2026-12-31").first()
        assertEquals(2, sleep.size)
    }

    private companion object {
        const val MAC = "AA:BB:CC:DD:EE:FF"
    }
}
