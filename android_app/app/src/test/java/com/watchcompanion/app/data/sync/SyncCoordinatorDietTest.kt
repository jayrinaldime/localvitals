package com.watchcompanion.app.data.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.data.diet.MealPhotoStorage
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.local.entity.WaterLogEntity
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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncCoordinatorDietTest {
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
    fun `syncNow normalizes legacy smart_picker and combo sources on push`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val now = 1_765_000_000L
        val coordinator = buildCoordinator(dispatcher, now)
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alice",
                displayName = "Alice",
                createdUtc = now,
                updatedUtc = now
            )
        )
        database.dietDao().upsertMealEntries(
            listOf(
                MealEntryEntity(
                    userId = 1L,
                    clientUuid = "m-legacy-smart",
                    localDate = "2026-12-22",
                    loggedTsUtc = now,
                    mealType = "lunch",
                    name = "Chicken Bowl",
                    kcal = 500.0,
                    source = "smart_picker",
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                ),
                MealEntryEntity(
                    userId = 1L,
                    clientUuid = "m-legacy-combo",
                    localDate = "2026-12-22",
                    loggedTsUtc = now,
                    mealType = "breakfast",
                    name = "Oats & Banana",
                    kcal = 350.0,
                    source = "combo",
                    createdUtc = now,
                    updatedUtc = now,
                    syncState = SyncState.PENDING_PUSH
                )
            )
        )
        enqueueSyncResponses()

        val outcome = coordinator.syncNow()
        assertTrue("Expected Success but got $outcome", outcome is SyncOutcome.Success)

        server.takeRequest()
        server.takeRequest()
        val pushBody = server.takeRequest().body.readUtf8()
        assertTrue(pushBody.contains("m-legacy-smart"))
        assertTrue(pushBody.contains("m-legacy-combo"))
        assertTrue(!pushBody.contains("\"smart_picker\""))
        assertTrue(!pushBody.contains("\"combo\""))
        assertEquals(0, database.dietDao().getPendingMealPush(1L).size)
    }

    @Test
    fun `syncNow pushes dirty diet records and pulls server diet plus alcohol tag`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val now = 1_765_000_000L
        val coordinator = buildCoordinator(dispatcher, now)
        seedPendingDietRecords(now)
        enqueueSyncResponses()

        val outcome = coordinator.syncNow()
        assertTrue("Expected Success but got $outcome", outcome is SyncOutcome.Success)

        server.takeRequest()
        server.takeRequest()
        val pushBody = server.takeRequest().body.readUtf8()
        assertTrue(pushBody.contains("f-local-1"))
        assertTrue(pushBody.contains("g-local-1"))
        assertTrue(pushBody.contains("m-local-1"))
        assertTrue(pushBody.contains("w-local-1"))

        val dietDao = database.dietDao()
        assertEquals(0, dietDao.getPendingFoodPush(1L).size)
        assertEquals(0, dietDao.getPendingMealPush(1L).size)
        assertEquals(2, dietDao.getMealEntriesForDate(1L, "2026-12-06").size)
        val note = database.dailyNoteDao().getNoteIncludingDeleted(1L, "2026-12-06")
        assertTrue(note?.tagsJson?.contains("alcohol") == true)
    }

    @Test
    fun `syncNow downloads missing meal photo images from server`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val now = 1_765_000_000L
        val dispatchers = TestCoroutineDispatchers(dispatcher)
        val photoStorage = MealPhotoStorage(File(tempFolder.root, "meal_photos"), dispatchers)
        val cachedBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01)
        val downloadedBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x42)
        photoStorage.saveBytes("photo-cached-2", cachedBytes)

        val coordinator = buildCoordinator(dispatcher, now, mealPhotoStorage = photoStorage)
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alice",
                displayName = "Alice",
                createdUtc = now,
                updatedUtc = now
            )
        )
        enqueueMealPhotoPullResponses(downloadedBytes)

        val outcome = coordinator.syncNow()
        assertTrue("Expected Success but got $outcome", outcome is SyncOutcome.Success)

        val saved = photoStorage.getExistingFile("photo-remote-1")
        assertNotNull(saved)
        assertArrayEquals(downloadedBytes, saved!!.readBytes())
        assertArrayEquals(cachedBytes, photoStorage.getExistingFile("photo-cached-2")!!.readBytes())
        assertNull(photoStorage.getExistingFile("photo-noimg-3"))

        val recordedPaths = buildList {
            repeat(server.requestCount) { add(server.takeRequest().path.orEmpty()) }
        }
        assertTrue(
            recordedPaths.any { it.contains("/api/v1/diet/pending-photos/photo-remote-1/image") }
        )
        assertTrue(
            recordedPaths.none { it.contains("/api/v1/diet/pending-photos/photo-cached-2/image") }
        )
    }

    private fun enqueueMealPhotoPullResponses(downloadedBytes: ByteArray) {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"sync_version":"v1","server_utc":1765000100}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"sync_version":"v1","server_utc":1765000100}"""))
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
                  "pending_meal_photos": [
                    {
                      "client_uuid": "photo-remote-1",
                      "meal_group_uuid": "group-1",
                      "local_date": "2026-12-09",
                      "captured_ts_utc": 1765000050,
                      "meal_type": "lunch",
                      "status": "logged",
                      "meal_entry_client_uuid": "meal-1",
                      "has_image": true,
                      "created_utc": 1765000050,
                      "updated_utc": 1765000050
                    },
                    {
                      "client_uuid": "photo-cached-2",
                      "meal_group_uuid": "group-1",
                      "local_date": "2026-12-09",
                      "captured_ts_utc": 1765000040,
                      "meal_type": "lunch",
                      "status": "pending",
                      "has_image": true,
                      "created_utc": 1765000040,
                      "updated_utc": 1765000040
                    },
                    {
                      "client_uuid": "photo-noimg-3",
                      "meal_group_uuid": "group-2",
                      "local_date": "2026-12-09",
                      "captured_ts_utc": 1765000030,
                      "meal_type": "snack",
                      "status": "pending",
                      "has_image": false,
                      "created_utc": 1765000030,
                      "updated_utc": 1765000030
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(downloadedBytes))
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"user_id":1,"slug":"alice","display_name":"Alice",""" +
                    """"timezone":"UTC","unit_system":"metric","is_default":true,"updated_utc":1765000000}]"""
            )
        )
    }

    private suspend fun buildCoordinator(
        dispatcher: TestDispatcher,
        now: Long,
        mealPhotoStorage: MealPhotoStorage? = null
    ): SyncCoordinator {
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
                mealPhotoStorage = mealPhotoStorage,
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

    private suspend fun seedPendingDietRecords(now: Long) {
        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alice",
                displayName = "Alice",
                createdUtc = now,
                updatedUtc = now
            )
        )
        val dietDao = database.dietDao()
        dietDao.upsertFoodItem(
            FoodItemEntity(
                userId = 1L,
                clientUuid = "f-local-1",
                name = "Matcha Latte",
                kcal = 120.0,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
        dietDao.upsertGoal(
            NutritionGoalEntity(
                userId = 1L,
                clientUuid = "g-local-1",
                goalType = "fat_loss",
                targetKcal = 1850.0,
                targetProteinG = 140.0,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
        dietDao.upsertMealEntry(
            MealEntryEntity(
                userId = 1L,
                clientUuid = "m-local-1",
                localDate = "2026-12-06",
                loggedTsUtc = now,
                mealType = "snack",
                foodClientUuid = "f-local-1",
                name = "Matcha Latte",
                kcal = 120.0,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
            )
        )
        dietDao.upsertWaterLog(
            WaterLogEntity(
                userId = 1L,
                clientUuid = "w-local-1",
                localDate = "2026-12-06",
                loggedTsUtc = now,
                amountMl = 350,
                createdUtc = now,
                updatedUtc = now,
                syncState = SyncState.PENDING_PUSH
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
                    """"accepted_counts":{"food_items":1,"nutrition_goals":1,"meal_entries":1,"water_logs":1},""" +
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
                  "meal_entries": [
                    {
                      "client_uuid": "m-server-alc",
                      "local_date": "2026-12-06",
                      "logged_ts_utc": 1765000050,
                      "meal_type": "dinner",
                      "name": "Red Wine",
                      "quantity_mult": 1.0,
                      "serving_label": "1 glass",
                      "kcal": 125.0,
                      "alcohol_kcal": 125.0,
                      "source": "manual",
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
