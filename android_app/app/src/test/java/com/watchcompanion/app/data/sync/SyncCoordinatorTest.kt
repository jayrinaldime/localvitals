package com.watchcompanion.app.data.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.DailyNoteEntity
import com.watchcompanion.app.data.local.entity.HeartRate5mEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncCoordinatorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: WatchDatabase
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        database.close()
        server.shutdown()
    }

    private class NullTokenProvider : BearerTokenProvider {
        override fun currentToken(): String? = null
        override suspend fun refreshFromStore(): String? = null
        override fun updateCachedToken(token: String?) = Unit
    }

    private class StubWifiProvider : WifiSsidProvider {
        override val currentSsid: StateFlow<String?> = MutableStateFlow(null)
        override fun start() = Unit
        override fun stop() = Unit
    }

    private fun buildCoordinator(
        scope: CoroutineScope,
        dispatchers: TestCoroutineDispatchers,
        clock: FakeClock
    ): Pair<SyncCoordinator, PreferencesRepository> {
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "sync_prefs_${System.nanoTime()}.preferences_pb") }
            )
        )
        val tokenProvider = NullTokenProvider()
        val apiFactory = WatchApiClientFactory(tokenProvider, enableDebugLogging = false)
        val resolver = ServerEndpointResolver(prefs, tokenProvider, apiFactory, dispatchers)
        val handoff = BleHandoffController(prefs, resolver, StubWifiProvider())
        val avatarStorage = AvatarStorage(File(tempFolder.root, "avatars"), dispatchers)
        val pruner = RetentionPruner(
            retentionDao = database.retentionDao(),
            clock = clock,
            dispatchers = dispatchers,
            databaseFileProvider = { null },
            zoneIdProvider = { ZoneOffset.UTC }
        )
        val coordinator = SyncCoordinator(
            SyncCoordinatorDependencies(
                database = database,
                preferencesRepository = prefs,
                endpointResolver = resolver,
                apiClientFactory = apiFactory,
                avatarStorage = avatarStorage,
                retentionPruner = pruner,
                bleHandoffController = handoff,
                applicationScope = scope,
                clock = clock,
                dispatchers = dispatchers
            )
        )
        return coordinator to prefs
    }

    @Test
    fun syncCoordinator_queuesOfflineAndPushesOnReconnect() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = TestCoroutineDispatchers(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(LocalDate.of(2026, 12, 5).atStartOfDay().toEpochSecond(ZoneOffset.UTC))
        val (coordinator, prefs) = buildCoordinator(scope, dispatchers, clock)

        prefs.setServerUrls(server.url("/").toString(), "")
        prefs.setActiveProfile(1L, "alex")
        database.profileDao().upsertProfile(
            UserProfileEntity(userId = 1L, slug = "alex", displayName = "Alex", createdUtc = 100L, updatedUtc = 100L)
        )
        database.dailyNoteDao().upsert(
            DailyNoteEntity(
                userId = 1L,
                localDate = "2026-12-05",
                notes = "Logged offline",
                createdUtc = 100L,
                updatedUtc = 200L,
                syncState = SyncState.PENDING_PUSH
            )
        )

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertTrue(coordinator.syncNow() is SyncOutcome.Offline)
        assertEquals(1, database.dailyNoteDao().getPendingPush(1L).size)

        enqueueReconnectResponses()
        assertTrue(coordinator.syncNow() is SyncOutcome.Success)
        assertEquals(0, database.dailyNoteDao().getPendingPush(1L).size)
        assertEquals(510L, database.profileDao().getSyncCursor(1L)?.sinceUtc)
        val updatedProfile = database.profileDao().getProfile(1L)
        assertEquals(400L, updatedProfile?.avatarUpdatedUtc)
        assertEquals(AvatarSyncState.SYNCED, updatedProfile?.avatarSyncState)
        assertNotNull(updatedProfile?.localAvatarPath)
    }

    private fun enqueueReconnectResponses() {
        server.enqueue(MockResponse().setBody("""{"sync_version":"v2-1","server_utc":500}"""))
        server.enqueue(MockResponse().setBody("""{"sync_version":"v2-1","server_utc":500}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"schema_version":1,"server_utc":500,"sync_version":"v2-2","accepted_counts":{"daily_notes":1}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "schema_version": 1,
                  "server_utc": 510,
                  "sync_version": "v2-2",
                  "retention_days": 30,
                  "since_utc": 0,
                  "has_more": false,
                  "profile": {
                    "user_id": 1,
                    "slug": "alex",
                    "display_name": "Alex",
                    "timezone": "UTC",
                    "unit_system": "metric",
                    "avatar_updated_utc": 400,
                    "assigned_watches": []
                  }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x10, 0x00, 0x00, 0x00)))
        )
    }

    @Test
    fun syncCoordinator_prunesOldSyncedTelemetryButKeepsPending() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = TestCoroutineDispatchers(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val clock = FakeClock(LocalDate.of(2026, 12, 5).atStartOfDay().toEpochSecond(ZoneOffset.UTC))
        val (coordinator, prefs) = buildCoordinator(scope, dispatchers, clock)

        prefs.setServerUrls(server.url("/").toString(), "")
        prefs.setActiveProfile(1L, "alex")
        prefs.setRetentionDays(30)
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )

        // Old SYNCED telemetry row (should be pruned after pull)
        database.telemetryDao().upsertHeartRate(
            listOf(
                HeartRate5mEntity(
                    userId = 1L,
                    sourceDeviceMac = "AA:BB:CC:DD:EE:FF",
                    localDate = "2026-09-01",
                    slotIndex = 0,
                    bucketTsUtc = 1000L,
                    tzOffsetMin = 0,
                    bpm = 65,
                    syncState = SyncState.SYNCED
                ),
                HeartRate5mEntity(
                    userId = 1L,
                    sourceDeviceMac = "AA:BB:CC:DD:EE:FF",
                    localDate = "2026-12-04",
                    slotIndex = 0,
                    bucketTsUtc = 2000L,
                    tzOffsetMin = 0,
                    bpm = 70,
                    syncState = SyncState.SYNCED
                )
            )
        )

        // Two version probes (resolver + handoff) + pull
        server.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":600}"""))
        server.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":600}"""))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "schema_version": 1,
                  "server_utc": 600,
                  "sync_version": "v2",
                  "retention_days": 30,
                  "since_utc": 0,
                  "has_more": false,
                  "profile": {
                    "user_id": 1,
                    "slug": "alex",
                    "display_name": "Alex",
                    "timezone": "UTC",
                    "unit_system": "metric",
                    "assigned_watches": []
                  }
                }
                """.trimIndent()
            )
        )

        val result = coordinator.syncNow()
        assertTrue(result is SyncOutcome.Success)
        assertTrue(database.dashboardDao().observeHeartRate(1L, "2026-09-01").first().isEmpty())
        assertEquals(1, database.dashboardDao().observeHeartRate(1L, "2026-12-04").first().size)
    }
}
