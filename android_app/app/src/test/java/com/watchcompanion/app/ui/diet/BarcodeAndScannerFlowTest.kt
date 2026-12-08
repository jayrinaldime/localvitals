package com.watchcompanion.app.ui.diet

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.diet.BarcodeLookupRepository
import com.watchcompanion.app.data.diet.BarcodeLookupResult
import com.watchcompanion.app.data.diet.OpenFoodFactsClient
import com.watchcompanion.app.data.diet.OpenFoodFactsLookupResult
import com.watchcompanion.app.data.diet.PhotoEstimateRepository
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BarcodeAndScannerFlowTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: WatchDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var clock: FakeClock
    private lateinit var mockWebServer: MockWebServer
    private lateinit var resolver: ServerEndpointResolver
    private lateinit var apiFactory: WatchApiClientFactory
    private var uuidSeq = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1796644800L)
        mockWebServer = MockWebServer()
        mockWebServer.start()
        uuidSeq = 0
    }

    private fun TestScope.initEnv() {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val dsFile = File(tempFolder.newFolder(), "scanner_${++uuidSeq}.preferences_pb")
        prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { dsFile }
            )
        )
        val tokenProvider = object : BearerTokenProvider {
            override fun currentToken(): String? = null
            override suspend fun refreshFromStore(): String? = null
            override fun updateCachedToken(token: String?) = Unit
        }
        apiFactory = WatchApiClientFactory(tokenProvider = tokenProvider, enableDebugLogging = false)
        resolver = ServerEndpointResolver(
            preferencesRepository = prefs,
            tokenProvider = tokenProvider,
            apiClientFactory = apiFactory,
            dispatchers = TestCoroutineDispatchers(dispatcher)
        )
    }

    @After
    fun tearDown() {
        db.close()
        mockWebServer.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun `tiered barcode lookup hits local cache without network and caches remote hits`() = runTest {
        initEnv()
        seedActiveUser()

        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        // Reachability probe + barcode fetch
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "food_id": 99,
                  "user_id": 1,
                  "client_uuid": "off-uuid-1",
                  "name": "Matcha Latte",
                  "brand": "Boss",
                  "barcode": "4901777123456",
                  "serving_size_label": "250ml",
                  "kcal": 110.0,
                  "protein_g": 2.5,
                  "carbs_g": 18.0,
                  "fat_g": 3.0,
                  "source": "open_food_facts",
                  "created_utc": 1796644800,
                  "updated_utc": 1796644800
                }
                """.trimIndent()
            )
        )

        val repo = BarcodeLookupRepository(
            dietDao = db.dietDao(),
            endpointResolver = resolver,
            apiClientFactory = apiFactory,
            clock = clock,
            uuidGenerator = { "gen-${++uuidSeq}" }
        )

        val remoteResult = repo.lookup(1L, "alice", "4901777123456")
        assertTrue(remoteResult is BarcodeLookupResult.RemoteHit)
        assertEquals(2, mockWebServer.requestCount)

        // Second scan must hit local Room cache with zero extra network calls
        val localResult = repo.lookup(1L, "alice", "4901777123456")
        assertTrue(localResult is BarcodeLookupResult.LocalHit)
        assertEquals("Matcha Latte", (localResult as BarcodeLookupResult.LocalHit).foodItem.name)
        assertEquals(2, mockWebServer.requestCount)
    }

    @Test
    fun `unknown barcode hands off to Label OCR attaching barcode and saving entry`() = runTest {
        initEnv()
        seedActiveUser()

        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(MockResponse().setResponseCode(404).setBody("""{"detail":"Not found"}"""))

        val vm = createViewModel()
        vm.uiState.first { it.activeUserId == 1L }

        vm.onBarcodeDetected("4909999888877")
        val miss = vm.uiState.first { it.status is ScannerStatus.BarcodeMiss }.status
        assertTrue(miss is ScannerStatus.BarcodeMiss)
        assertEquals(BarcodeMissReason.NOT_FOUND, (miss as ScannerStatus.BarcodeMiss).reason)

        vm.switchToLabelOcrWithBarcode("4909999888877")
        assertEquals(ScannerMode.LABEL_OCR, vm.uiState.value.activeMode)
        assertEquals("4909999888877", vm.uiState.value.pendingBarcode)

        vm.onLabelOcrTextExtracted(
            """
            栄養成分表示 1個当たり
            エネルギー 185kcal
            たんぱく質 6.2g
            脂質 8.4g
            炭水化物 21.0g
            """.trimIndent()
        )
        val draft = vm.uiState.value.confirmationDraft
        assertNotNull(draft)
        assertEquals("4909999888877", draft!!.barcode)
        assertEquals("185", draft.kcal)

        vm.updateConfirmationDraft { it.copy(name = "Cream Bun") }
        val logged = CompletableDeferred<Unit>()
        vm.confirmAndLog { logged.complete(Unit) }
        logged.await()

        assertTrue(logged.isCompleted)
        val cachedFood = db.dietDao().getFoodByBarcode(1L, "4909999888877")
        assertNotNull(cachedFood)
        assertEquals("Cream Bun", cachedFood!!.name)
        assertEquals("ocr", cachedFood.source)
        val entries = db.dietDao().getMealEntriesForDate(1L, "2026-12-07")
        assertEquals(1, entries.size)
        assertEquals("Cream Bun", entries.first().name)
    }

    @Test
    fun `photo VLM fallback populates confirmation card from server and handles 503`() = runTest {
        initEnv()
        seedActiveUser()

        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        // Reachability + VLM success
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "name": "Chicken Katsu Curry",
                  "serving_size_label": "1 plate",
                  "kcal": 780.0,
                  "protein_g": 32.0,
                  "carbs_g": 88.0,
                  "fat_g": 28.0,
                  "source": "vision_ai",
                  "confidence_note": "Medium confidence"
                }
                """.trimIndent()
            )
        )

        val vm = createViewModel(ScannerMode.PHOTO_VLM)
        vm.uiState.first { it.activeUserId == 1L }

        vm.onPhotoCaptured(ocrText = "", imageBase64 = "ZmFrZV9iYXNlNjRfaW1hZ2VfZGF0YQ==")
        vm.uiState.first { it.status == ScannerStatus.ReadyToConfirm }

        assertEquals(ScannerStatus.ReadyToConfirm, vm.uiState.value.status)
        val draft = vm.uiState.value.confirmationDraft!!
        assertEquals("Chicken Katsu Curry", draft.name)
        assertEquals("780", draft.kcal)
        assertEquals("Medium confidence", draft.confidenceNote)

        // Now simulate VLM 503 unavailable
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(MockResponse().setResponseCode(503).setBody("""{"detail":"No VLM"}"""))
        vm.resetScanner()
        vm.onPhotoCaptured(ocrText = "", imageBase64 = "ZmFrZV9iYXNlNjRfaW1hZ2VfZGF0YQ==")
        val unavail = vm.uiState.first { it.status is ScannerStatus.VlmUnavailable }.status

        assertTrue(unavail is ScannerStatus.VlmUnavailable)
        assertEquals(VlmFailureReason.PROVIDER_UNAVAILABLE, (unavail as ScannerStatus.VlmUnavailable).reason)
    }

    @Test
    fun `opted-out profile returns OffDisabled with zero network calls`() = runTest {
        initEnv()
        seedActiveUser()
        prefs.setOpenFoodFactsEnabled(userId = 1L, enabled = false)
        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")

        var offCalls = 0
        val fakeOff = object : OpenFoodFactsClient {
            override suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult {
                offCalls += 1
                return OpenFoodFactsLookupResult.NotFound(barcode)
            }
        }
        val repo = BarcodeLookupRepository(
            dietDao = db.dietDao(),
            endpointResolver = resolver,
            apiClientFactory = apiFactory,
            clock = clock,
            preferencesRepository = prefs,
            openFoodFactsClient = fakeOff,
            isServerEligible = { true }
        )

        val result = repo.lookup(1L, "alice", "4901777123456")
        assertTrue(result is BarcodeLookupResult.OffDisabled)
        assertEquals(0, mockWebServer.requestCount)
        assertEquals(0, offCalls)
    }

    @Test
    fun `away without VPN skips Tier 2 and caches Tier 3 hit as PENDING_PUSH`() = runTest {
        initEnv()
        seedActiveUser()
        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")

        var offCalls = 0
        val fakeOff = object : OpenFoodFactsClient {
            override suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult {
                offCalls += 1
                return OpenFoodFactsLookupResult.Found(
                    barcode = barcode,
                    name = "Mobile OFF Granola",
                    brand = "Calbee",
                    servingSizeLabel = "50 g",
                    servingGrams = 50.0,
                    kcal = 220.0,
                    proteinG = 4.5,
                    carbsG = 35.0,
                    fatG = 6.5,
                    fiberG = 3.0,
                    sugarG = 9.0,
                    sodiumMg = 120.0
                )
            }
        }
        val repo = BarcodeLookupRepository(
            dietDao = db.dietDao(),
            endpointResolver = resolver,
            apiClientFactory = apiFactory,
            clock = clock,
            preferencesRepository = prefs,
            openFoodFactsClient = fakeOff,
            isServerEligible = { false },
            uuidGenerator = { "off-gen-${++uuidSeq}" }
        )

        val result = repo.lookup(1L, "alice", "4901330740672")
        assertTrue(result is BarcodeLookupResult.RemoteHit)
        val hit = (result as BarcodeLookupResult.RemoteHit).foodItem
        assertEquals("Mobile OFF Granola", hit.name)
        assertEquals("open_food_facts", hit.source)
        assertEquals(SyncState.PENDING_PUSH, hit.syncState)
        assertEquals(0, mockWebServer.requestCount)
        assertEquals(1, offCalls)

        // Second scan hits Tier 1 local cache with zero extra calls
        val second = repo.lookup(1L, "alice", "4901330740672")
        assertTrue(second is BarcodeLookupResult.LocalHit)
        assertEquals(0, mockWebServer.requestCount)
        assertEquals(1, offCalls)
    }

    @Test
    fun `on LAN or VPN Tier 2 always wins over instant Tier 3 and cancels Tier 3`() = runTest {
        initEnv()
        seedActiveUser()
        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBodyDelay(150, java.util.concurrent.TimeUnit.MILLISECONDS)
                .setBody(
                    """
                    {
                      "food_id": 101,
                      "user_id": 1,
                      "client_uuid": "server-uuid-101",
                      "name": "Server Cached Soy Milk",
                      "brand": "Kikkoman",
                      "barcode": "4901515123456",
                      "serving_size_label": "200ml",
                      "kcal": 102.0,
                      "protein_g": 7.2,
                      "carbs_g": 4.8,
                      "fat_g": 5.8,
                      "source": "open_food_facts",
                      "created_utc": 1796644800,
                      "updated_utc": 1796644800
                    }
                    """.trimIndent()
                )
        )

        val fakeOff = object : OpenFoodFactsClient {
            override suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult =
                OpenFoodFactsLookupResult.Found(
                    barcode = barcode,
                    name = "Direct OFF Soy Milk",
                    brand = "Other",
                    servingSizeLabel = "100ml",
                    servingGrams = 100.0,
                    kcal = 50.0,
                    proteinG = 3.0,
                    carbsG = 2.0,
                    fatG = 2.5,
                    fiberG = null,
                    sugarG = null,
                    sodiumMg = null
                )
        }
        val repo = BarcodeLookupRepository(
            dietDao = db.dietDao(),
            endpointResolver = resolver,
            apiClientFactory = apiFactory,
            clock = clock,
            preferencesRepository = prefs,
            openFoodFactsClient = fakeOff,
            isServerEligible = { true }
        )

        val result = repo.lookup(1L, "alice", "4901515123456")
        assertTrue(result is BarcodeLookupResult.RemoteHit)
        val hit = (result as BarcodeLookupResult.RemoteHit).foodItem
        assertEquals("Server Cached Soy Milk", hit.name)
        assertEquals(SyncState.SYNCED, hit.syncState)
    }

    @Test
    fun `on LAN or VPN when Tier 2 returns 503 or 404 Tier 3 wins and caches PENDING_PUSH`() = runTest {
        initEnv()
        seedActiveUser()
        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        // Reachability + 503 from server (server OFF disabled)
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(MockResponse().setResponseCode(503).setBody("""{"detail":"OFF disabled"}"""))

        val fakeOff = object : OpenFoodFactsClient {
            override suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult =
                OpenFoodFactsLookupResult.Found(
                    barcode = barcode,
                    name = "Fallback Protein Bar",
                    brand = "Quest",
                    servingSizeLabel = "60 g",
                    servingGrams = 60.0,
                    kcal = 190.0,
                    proteinG = 21.0,
                    carbsG = 22.0,
                    fatG = 7.0,
                    fiberG = 14.0,
                    sugarG = 1.0,
                    sodiumMg = 210.0
                )
        }
        val repo = BarcodeLookupRepository(
            dietDao = db.dietDao(),
            endpointResolver = resolver,
            apiClientFactory = apiFactory,
            clock = clock,
            preferencesRepository = prefs,
            openFoodFactsClient = fakeOff,
            isServerEligible = { true },
            uuidGenerator = { "off-fallback-${++uuidSeq}" }
        )

        val result = repo.lookup(1L, "alice", "8888490000123")
        assertTrue(result is BarcodeLookupResult.RemoteHit)
        val hit = (result as BarcodeLookupResult.RemoteHit).foodItem
        assertEquals("Fallback Protein Bar", hit.name)
        assertEquals(SyncState.PENDING_PUSH, hit.syncState)
    }

    @Test
    fun `when both Tier 2 and Tier 3 miss lookup returns NotFound`() = runTest {
        initEnv()
        seedActiveUser()
        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        mockWebServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"sync_version":"1","schema_version":2,"retention_days":365,"server_utc":1796644800}""")
        )
        mockWebServer.enqueue(MockResponse().setResponseCode(404))

        val fakeOff = object : OpenFoodFactsClient {
            override suspend fun lookupProduct(barcode: String): OpenFoodFactsLookupResult =
                OpenFoodFactsLookupResult.NotFound(barcode)
        }
        val repo = BarcodeLookupRepository(
            dietDao = db.dietDao(),
            endpointResolver = resolver,
            apiClientFactory = apiFactory,
            clock = clock,
            preferencesRepository = prefs,
            openFoodFactsClient = fakeOff,
            isServerEligible = { true }
        )

        val result = repo.lookup(1L, "alice", "0000000000999")
        assertEquals(BarcodeLookupResult.NotFound("0000000000999"), result)
    }

    private fun TestScope.createViewModel(mode: ScannerMode = ScannerMode.BARCODE): DietScannerViewModel =
        DietScannerViewModel(
            deps = DietScannerDependencies(
                dietDao = db.dietDao(),
                dailyNoteDao = db.dailyNoteDao(),
                profileDao = db.profileDao(),
                preferencesRepository = prefs,
                barcodeLookupRepository = BarcodeLookupRepository(
                    dietDao = db.dietDao(),
                    endpointResolver = resolver,
                    apiClientFactory = apiFactory,
                    clock = clock,
                    uuidGenerator = { "food-${++uuidSeq}" }
                ),
                photoEstimateRepository = PhotoEstimateRepository(
                    endpointResolver = resolver,
                    apiClientFactory = apiFactory
                ),
                onTriggerForegroundSync = {},
                clock = clock,
                uuidGenerator = { "uuid-${++uuidSeq}" }
            ),
            initialDate = LocalDate.of(2026, 12, 7),
            initialSlot = MealSlot.LUNCH,
            initialMode = mode
        )

    private suspend fun seedActiveUser() {
        db.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alice",
                displayName = "Alice",
                isDefault = true,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        prefs.setActiveProfile(1L, "alice")
    }
}
