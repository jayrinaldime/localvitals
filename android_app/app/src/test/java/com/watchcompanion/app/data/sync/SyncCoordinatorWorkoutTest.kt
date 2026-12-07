package com.watchcompanion.app.data.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutHrSampleEntity
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncCoordinatorWorkoutTest {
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
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        database.close()
    }

    @Test
    fun `syncNow pushes dirty workout records and merges pulled server workout data`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val now = 1_765_000_000L
        val coordinator = buildCoordinator(dispatcher, now)
        seedPendingWorkoutRecords(now)
        enqueueSyncResponses()

        val outcome = coordinator.syncNow()
        assertTrue("Expected Success but got $outcome", outcome is SyncOutcome.Success)

        server.takeRequest()
        server.takeRequest()
        val pushBody = server.takeRequest().body.readUtf8()
        assertTrue(pushBody.contains("w-ex-local"))
        assertTrue(pushBody.contains("w-plan-local"))
        assertTrue(pushBody.contains("w-sess-local"))
        assertTrue(pushBody.contains("w-si-local"))
        assertTrue(pushBody.contains("w-set-local"))

        val dao = database.workoutDao()
        assertEquals(0, dao.getPendingExercises(1L).size)
        assertEquals(0, dao.getPendingSessions(1L).size)
        assertEquals(0, dao.getPendingSets(1L).size)
        assertEquals(0, dao.getPendingHrSamples(1L).size)

        // Verify pulled server plan and schedule merged cleanly
        val plans = dao.observePlans(1L).first()
        assertTrue(plans.any { it.clientUuid == "w-plan-server" && it.name == "Server Push Day" })
        val scheds = dao.observeSchedule(1L).first()
        assertTrue(scheds.any { it.clientUuid == "w-sched-server" && it.planClientUuid == "w-plan-server" })
    }

    private suspend fun buildCoordinator(dispatcher: TestDispatcher, now: Long): SyncCoordinator {
        val dispatchers = TestCoroutineDispatchers(dispatcher)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.newFolder(), "prefs.preferences_pb") }
            )
        )
        prefs.setServerUrls(server.url("/").toString().removeSuffix("/"), "")
        prefs.setActiveProfile(1L, "alice")

        val tokenProvider = object : BearerTokenProvider {
            override fun currentToken(): String? = null
            override suspend fun refreshFromStore(): String? = null
            override fun updateCachedToken(token: String?) = Unit
        }
        val apiFactory = WatchApiClientFactory(tokenProvider, enableDebugLogging = false)
        val endpointResolver = ServerEndpointResolver(prefs, tokenProvider, apiFactory, dispatchers)
        val wifiProvider = object : WifiSsidProvider {
            override val currentSsid: StateFlow<String?> = MutableStateFlow(null)
            override fun start() = Unit
            override fun stop() = Unit
            override fun refresh() = Unit
        }
        return SyncCoordinator(
            SyncCoordinatorDependencies(
                database = database,
                preferencesRepository = prefs,
                endpointResolver = endpointResolver,
                apiClientFactory = apiFactory,
                avatarStorage = AvatarStorage(File(tempFolder.root, "avatars"), dispatchers),
                retentionPruner = RetentionPruner(
                    retentionDao = database.retentionDao(),
                    clock = FakeClock(now),
                    dispatchers = dispatchers,
                    databaseFileProvider = { null },
                    zoneIdProvider = { ZoneOffset.UTC }
                ),
                bleHandoffController = BleHandoffController(prefs, endpointResolver, wifiProvider),
                applicationScope = scope,
                clock = FakeClock(now),
                dispatchers = dispatchers
            )
        )
    }

    private suspend fun seedPendingWorkoutRecords(now: Long) {
        seedProfileAndCatalog(now)
        seedPendingSessionAndSets(now)
    }

    private suspend fun seedProfileAndCatalog(now: Long) {
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alice",
                displayName = "Alice",
                createdUtc = now,
                updatedUtc = now
            )
        )
        val dao = database.workoutDao()
        dao.upsertExercise(
            WorkoutExerciseEntity(
                userId = 1L,
                clientUuid = "w-ex-local",
                name = "Lat Pulldown",
                muscleGroup = "back",
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
        dao.upsertPlan(
            WorkoutPlanEntity(
                userId = 1L,
                clientUuid = "w-plan-local",
                name = "Pull Day",
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
    }

    private suspend fun seedPendingSessionAndSets(now: Long) {
        val dao = database.workoutDao()
        dao.upsertSession(
            WorkoutSessionEntity(
                userId = 1L,
                clientUuid = "w-sess-local",
                planClientUuid = "w-plan-local",
                localDate = "2026-12-07",
                startTsUtc = now - 600,
                endTsUtc = now,
                activeDurationSec = 600,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
        dao.upsertSessionItems(
            listOf(
                WorkoutSessionItemEntity(
                    userId = 1L,
                    clientUuid = "w-si-local",
                    sessionClientUuid = "w-sess-local",
                    exerciseClientUuid = "w-ex-local",
                    status = "completed",
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        dao.upsertSets(
            listOf(
                WorkoutSetEntity(
                    userId = 1L,
                    clientUuid = "w-set-local",
                    sessionClientUuid = "w-sess-local",
                    sessionItemClientUuid = "w-si-local",
                    exerciseClientUuid = "w-ex-local",
                    setNumber = 1,
                    weightKg = 45.0,
                    reps = 10,
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        dao.insertHrSamplesIgnore(
            listOf(
                WorkoutHrSampleEntity(
                    userId = 1L,
                    sessionClientUuid = "w-sess-local",
                    measuredTsUtc = now - 300,
                    bpm = 128,
                    hrZone = 2,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
    }

    private fun enqueueSyncResponses() {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"sync_version":"v1","server_utc":1765000100}""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"sync_version":"v1","server_utc":1765000100}""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"schema_version":1,"server_utc":1765000100,"sync_version":"v2",""" +
                    """"accepted_counts":{"workout_exercises":1,"workout_plans":1,"workout_sessions":1,""" +
                    """"workout_session_items":1,"workout_sets":1,"workout_hr_samples":1},""" +
                    """"conflicts_resolved":0,"energy_dates_recomputed":[]}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "schema_version": 1,
                  "server_utc": 1765000100,
                  "sync_version": "v2",
                  "retention_days": 30,
                  "since_utc": 0,
                  "has_more": false,
                  "profile": {
                    "user_id": 1,
                    "slug": "alice",
                    "display_name": "Alice",
                    "timezone": "UTC",
                    "unit_system": "metric",
                    "assigned_watches": []
                  },
                  "workout_plans": [
                    {
                      "client_uuid": "w-plan-server",
                      "name": "Server Push Day",
                      "workout_type": "strength",
                      "goal": "hypertrophy",
                      "created_utc": 1765000050,
                      "updated_utc": 1765000050
                    }
                  ],
                  "workout_schedule": [
                    {
                      "client_uuid": "w-sched-server",
                      "schedule_type": "weekly",
                      "day_of_week": 2,
                      "plan_client_uuid": "w-plan-server",
                      "created_utc": 1765000050,
                      "updated_utc": 1765000050
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"user_id":1,"slug":"alice","display_name":"Alice",""" +
                    """"timezone":"UTC","unit_system":"metric","is_default":true,"updated_utc":1765000000}]"""
            )
        )
    }
}
