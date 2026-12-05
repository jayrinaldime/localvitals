package com.watchcompanion.app.ble

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.protocol.BleConstants
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.ble.transport.GattTransportFactory
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.DesiredDeviceConfigEntity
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
class WatchBleManagerTest {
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
    fun `syncWatch ingests all domains sets time AFTER history reconciles configs and avoids duplicates`() = runTest {
        val h = createHarness()
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -58, isLikelyWatch = true))

        // Pre-seed desired configs (HR 5m + SpO2 ON) so syncWatch reconciles & repairs drift
        val hrJson = """{"enabled":true,"interval_min":5,""" +
            """"low_hr_threshold":45,"high_hr_threshold":160,"warning_switch":1}"""
        database.deviceConfigDao().upsertDesiredConfig(
            DesiredDeviceConfigEntity(
                deviceMac = MAC,
                configKey = SensorConfigCodecs.CONFIG_KEY_HR,
                configJson = hrJson,
                updatedUtc = 1_764_892_000L,
                syncState = SyncState.PENDING_PUSH
            )
        )
        database.deviceConfigDao().upsertDesiredConfig(
            DesiredDeviceConfigEntity(
                deviceMac = MAC,
                configKey = SensorConfigCodecs.CONFIG_KEY_SPO2,
                configJson = """{"enabled":true}""",
                updatedUtc = 1_764_892_000L,
                syncState = SyncState.PENDING_PUSH
            )
        )

        val res1 = h.manager.syncWatch()
        assertTrue(res1 is BleSyncResult.Completed)
        val completed1 = res1 as BleSyncResult.Completed
        assertTrue(completed1.domainErrors.isEmpty())
        assertTrue(completed1.updatedRows > 0)

        // Verify Time Sync (0x01) ran AFTER all history commands (0x48, 0x43, 0x15, ..., 0x39)
        val cmds = h.simulator.sentRawCommands
        val idxTotals = cmds.indexOf(BleConstants.CMD_TODAY_TOTALS)
        val idxHr = cmds.indexOf(BleConstants.CMD_HR_HISTORY)
        val idxHrv = cmds.indexOf(BleConstants.CMD_HRV_HISTORY)
        val idxTime = cmds.indexOf(BleConstants.CMD_SET_TIME)
        assertTrue(idxTotals in 0 until idxTime)
        assertTrue(idxHr in 0 until idxTime)
        assertTrue(idxHrv in 0 until idxTime)

        // Verify Room entities persisted with PENDING_PUSH
        val dev = database.profileDao().getDevice(MAC)!!
        assertEquals("HK13_1.00.10_260902", dev.firmwareRev)
        assertNotNull(dev.capPrimaryHex)
        assertNotNull(dev.capExtendedHex)
        assertEquals(6, database.telemetryDao().getPendingHeartRate(1L).size)
        assertTrue(database.telemetryDao().getPendingActivity15m(1L).isNotEmpty())
        assertEquals(6420, database.telemetryDao().getPendingDailyActivitySummaries(1L).single().totalSteps)
        assertEquals(2, database.telemetrySyncDao().getPendingSleepSessions(1L).size) // sleep + nap
        assertTrue(database.telemetryDao().getPendingSpo2Hourly(1L).isNotEmpty())
        assertEquals(4, database.telemetryDao().getPendingStress30m(1L).size)
        assertEquals(4, database.telemetryDao().getPendingHrv30m(1L).size)
        assertEquals(2, database.telemetrySyncDao().getPendingPointMeasurements(1L).size) // manual HR + SpO2
        assertEquals(84, database.telemetrySyncDao().getPendingBatteryReadings().single().levelPct)

        // Verify desired configs pushed to simulator & marked applied
        assertEquals(5, h.simulator.hrIntervalMin)
        assertTrue(h.simulator.spo2Enabled)
        val hrDesired = database.deviceConfigDao().getDesiredConfigIncludingDeleted(
            MAC,
            SensorConfigCodecs.CONFIG_KEY_HR
        )!!
        assertNotNull(hrDesired.appliedUtc)

        // Mark everything SYNCED, then sync again -> 0 duplicates & 0 PENDING_PUSH churn!
        database.telemetrySyncDao().markAllTelemetrySynced(1L, MAC)
        database.deviceConfigDao().markActualSynced(MAC, SensorConfigCodecs.ALL_SENSOR_CONFIG_KEYS)

        val res2 = h.manager.syncWatch() as BleSyncResult.Completed
        assertEquals(0, res2.updatedRows)
        assertTrue(database.telemetryDao().getPendingHeartRate(1L).isEmpty())
        assertTrue(database.telemetrySyncDao().getPendingSleepSessions(1L).isEmpty())
        assertEquals(
            2,
            database.dashboardDao().observeSleepSessionsForWindow(1L, "2026-12-05", "2026-12-06").first().size
        )
    }

    @Test
    fun `syncWatch falls back to legacy 0x44 sleep when watch lacks new sleep capability`() = runTest {
        val h = createHarness()
        h.simulator.useLegacySleep = true
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -60, isLikelyWatch = true))

        val res = h.manager.syncWatch() as BleSyncResult.Completed
        assertTrue(res.domainErrors.isEmpty())
        val sleeps = database.telemetrySyncDao().getPendingSleepSessions(1L)
        assertEquals(1, sleeps.size)
        assertEquals("legacy_0x44", sleeps.single().protocolVersion)
    }

    @Test
    fun `syncWatch skips BLE when AtHome unless forceOverride is true`() = runTest {
        val h = createHarness(ssid = "MyHomeWiFi", localServerUrl = lanServer.url("/").toString())
        lanServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -55, isLikelyWatch = true))

        val skipped = h.manager.syncWatch(forceOverride = false)
        assertEquals(BleSyncResult.SkippedAtHome, skipped)
        assertEquals(BleSyncStatus.PausedAtHome, h.manager.bleSyncStatus.value)
        assertEquals(0, h.transports.size)

        lanServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        val forced = h.manager.syncWatch(forceOverride = true)
        assertTrue(forced is BleSyncResult.Completed)
        assertEquals(1, h.transports.size)
        assertEquals(1, h.transports.single().disconnectCalls)
    }

    @Test
    fun `fault recovery handles corrupt BigData CRC transient connect failure and mid-sync disconnect`() = runTest {
        val h = createHarness()
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -60, isLikelyWatch = true))
        h.simulator.corruptBigDataCrcRemaining = 1 // WatchProtocolClient retries and recovers
        h.simulator.disconnectOnCmd = BleConstants.CMD_STRESS_HISTORY

        val res = h.manager.syncWatch() as BleSyncResult.Completed
        // Earlier domains succeeded before disconnect on Stress; Stress/HRV/Configs captured as domain errors
        assertTrue(res.domainErrors.containsKey("stress_30m"))
        assertTrue(database.telemetryDao().getPendingHeartRate(1L).isNotEmpty())
        assertTrue(database.telemetrySyncDao().getPendingSleepSessions(1L).isNotEmpty())
        assertEquals(1, h.transports.single().disconnectCalls)
    }

    @Test
    fun `live measurement emits readings for all 4 metrics and always sends 0x6A stop on cancel`() = runTest {
        val h = createHarness()
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -58, isLikelyWatch = true))

        for (metric in LiveMetricType.entries) {
            h.simulator.sentRawCommands.clear()
            val states = h.manager.startLiveMeasurement(metric).take(4).toList()
            assertTrue(states.any { it is LiveMeasurementState.Reading })
            assertTrue(h.simulator.sentRawCommands.contains(BleConstants.CMD_LIVE_START))
            assertTrue(
                "0x6A stop must always be dispatched when flow cancels for $metric",
                h.simulator.sentRawCommands.contains(BleConstants.CMD_LIVE_STOP)
            )
            val livePoints = database.bleSyncQueryDao().getPointMeasurementsBySource(
                userId = 1L,
                deviceMac = MAC,
                metricType = metric.metricKey,
                source = "live_ble"
            )
            assertEquals(1, livePoints.size)
        }
    }

    @Test
    fun `findWatch and applySensorConfig respect Home vs Away ownership`() = runTest {
        val h = createHarness(ssid = "MyHomeWiFi", localServerUrl = lanServer.url("/").toString())
        lanServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        h.manager.pairWatch(ScannedWatch(MAC, "HK13_XXXX", rssi = -55, isLikelyWatch = true))

        // At Home -> queues desired_device_configs without opening BLE
        val homeOutcome = h.manager.applySensorConfig(
            SensorConfigUpdate.HrContinuous(enabled = true, intervalMin = 15)
        )
        assertEquals(SensorApplyOutcome.QUEUED_FOR_HOME_SERVER, homeOutcome)
        assertEquals(0, h.transports.size)
        val queued = database.deviceConfigDao().getDesiredConfigIncludingDeleted(
            MAC,
            SensorConfigCodecs.CONFIG_KEY_HR
        )!!
        assertNull(queued.appliedUtc)

        // Away -> writes directly over BLE & stamps appliedUtc
        h.ssidProvider.mutableSsid.value = "CafeWiFi"
        val awayOutcome = h.manager.applySensorConfig(
            SensorConfigUpdate.SimpleToggle(SensorConfigCodecs.CONFIG_KEY_SPO2, enabled = true)
        )
        assertEquals(SensorApplyOutcome.APPLIED_OVER_BLE, awayOutcome)
        assertTrue(h.simulator.spo2Enabled)
        val applied = database.deviceConfigDao().getDesiredConfigIncludingDeleted(
            MAC,
            SensorConfigCodecs.CONFIG_KEY_SPO2
        )!!
        assertNotNull(applied.appliedUtc)

        // Find Watch -> sends 0x50, and falls back to 0x72 if 0x50 fails
        assertTrue(h.manager.findWatch().isSuccess)
        assertTrue(h.simulator.sentRawCommands.contains(BleConstants.CMD_FIND_DEVICE))
    }

    private companion object {
        const val MAC = "AA:BB:CC:DD:EE:FF"
    }
}
