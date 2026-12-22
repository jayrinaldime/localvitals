package com.watchcompanion.app.ui.diet

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.MealComboEntity
import com.watchcompanion.app.data.local.entity.MealComboItemEntity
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class FoodPickerViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: WatchDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var clock: FakeClock
    private lateinit var mockWebServer: MockWebServer
    private var uuidSeq = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FakeClock(1796644800L)
        mockWebServer = MockWebServer().apply { start() }
        uuidSeq = 0
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
        db.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.setupTestEnv(withServer: Boolean = false): FoodPickerViewModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(scope = scope) {
                File(tempFolder.root, "picker_${++uuidSeq}.preferences_pb")
            }
        )
        val tokenProvider = object : BearerTokenProvider {
            override fun currentToken(): String? = null
            override suspend fun refreshFromStore(): String? = null
            override fun updateCachedToken(token: String?) { /* no-op */ }
        }
        val factory = WatchApiClientFactory(tokenProvider = tokenProvider, enableDebugLogging = false)
        val resolver = if (withServer) {
            ServerEndpointResolver(
                preferencesRepository = prefs,
                tokenProvider = tokenProvider,
                apiClientFactory = factory,
                dispatchers = TestCoroutineDispatchers(dispatcher)
            )
        } else {
            null
        }
        return FoodPickerViewModel(
            deps = FoodPickerDependencies(
                dietDao = db.dietDao(),
                dailyNoteDao = db.dailyNoteDao(),
                profileDao = db.profileDao(),
                preferencesRepository = prefs,
                endpointResolver = resolver,
                apiClientFactory = if (withServer) factory else null,
                onTriggerForegroundSync = {},
                clock = clock,
                uuidGenerator = { "pick-${++uuidSeq}" }
            ),
            initialDate = LocalDate.of(2026, 12, 7),
            initialSlot = MealSlot.LUNCH,
            initialTab = FoodPickerTab.SMART
        )
    }

    private suspend fun seedUserAndFoods() {
        db.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "tester",
                displayName = "Tester",
                isDefault = true,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        prefs.setActiveProfile(1L, "tester")
        db.dietDao().upsertFoodItems(
            listOf(
                FoodItemEntity(
                    userId = 1L,
                    clientUuid = "f-oats",
                    name = "Rolled Oats",
                    brand = "Quaker",
                    servingSizeLabel = "100g",
                    servingGrams = 100.0,
                    kcal = 380.0,
                    proteinG = 13.0,
                    carbsG = 67.0,
                    fatG = 7.0,
                    isFavorite = true,
                    createdUtc = 100L,
                    updatedUtc = 100L
                ),
                FoodItemEntity(
                    userId = 1L,
                    clientUuid = "f-banana",
                    name = "Banana",
                    servingSizeLabel = "1 medium",
                    servingGrams = 120.0,
                    kcal = 105.0,
                    proteinG = 1.3,
                    carbsG = 27.0,
                    fatG = 0.4,
                    isFavorite = false,
                    createdUtc = 100L,
                    updatedUtc = 100L
                )
            )
        )
    }

    @Test
    fun searchFavoritesAndMultiplierScaling_workOffline() = runTest {
        val vm = setupTestEnv()
        seedUserAndFoods()
        vm.uiState.first { it.rankedFoods.size == 2 }

        assertEquals(2, vm.uiState.value.rankedFoods.size)

        vm.toggleFavoritesOnly()
        vm.uiState.first { it.rankedFoods.size == 1 }
        assertEquals("Rolled Oats", vm.uiState.value.rankedFoods.first().item.name)

        vm.toggleFavoritesOnly()
        vm.setSearchQuery("ban")
        vm.uiState.first { it.rankedFoods.size == 1 && it.rankedFoods.first().item.clientUuid == "f-banana" }
        val banana = vm.uiState.value.rankedFoods.first().item
        vm.setFoodMultiplier(banana.clientUuid, 1.5)
        vm.logFoodItem(banana)
        advanceUntilIdle()

        val logged = db.dietDao().observeMealEntriesForDate(1L, "2026-12-07").first { it.size == 1 }
        assertEquals(1, logged.size)
        assertEquals(157.5, logged.first().kcal, 0.1)
    }

    @Test
    fun logCombo_expandsItemsIntoMealEntries() = runTest {
        val vm = setupTestEnv()
        seedUserAndFoods()
        db.dietDao().upsertMealCombo(
            MealComboEntity(
                userId = 1L,
                clientUuid = "c-1",
                name = "Oats & Banana",
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        db.dietDao().upsertComboItems(
            listOf(
                MealComboItemEntity(
                    userId = 1L,
                    clientUuid = "ci-1",
                    comboClientUuid = "c-1",
                    foodClientUuid = "f-oats",
                    quantityMult = 0.5,
                    sortOrder = 0,
                    createdUtc = 100L,
                    updatedUtc = 100L
                ),
                MealComboItemEntity(
                    userId = 1L,
                    clientUuid = "ci-2",
                    comboClientUuid = "c-1",
                    foodClientUuid = "f-banana",
                    quantityMult = 1.0,
                    sortOrder = 1,
                    createdUtc = 100L,
                    updatedUtc = 100L
                )
            )
        )
        vm.uiState.first { it.combos.any { c -> c.items.size == 2 } }

        val combo = vm.uiState.value.combos.first()
        assertEquals(295.0, combo.totalKcal, 0.1)
        vm.logCombo(combo)
        advanceUntilIdle()

        val logged = db.dietDao().observeMealEntriesForDate(1L, "2026-12-07").first { it.size == 2 }
        assertEquals(2, logged.size)
        assertEquals("manual", logged.first().source)
    }

    @Test
    fun manualEntry_autoSavesToFoodItemsWhenChecked() = runTest {
        val vm = setupTestEnv()
        seedUserAndFoods()
        vm.uiState.first { it.allFoods.size == 2 }

        vm.logManualEntry(
            name = "Chicken Breast",
            servingLabel = "200g",
            servingGrams = 200.0,
            kcal = 330.0,
            proteinG = 62.0,
            carbsG = 0.0,
            fatG = 7.2,
            fiberG = null,
            sugarG = null,
            sodiumMg = null,
            alcoholKcal = null,
            saveToPersonalFoods = true
        )
        vm.uiState.first { it.allFoods.size == 3 }
        advanceUntilIdle()

        assertEquals(3, vm.uiState.value.allFoods.size)
        val entries = db.dietDao().observeMealEntriesForDate(1L, "2026-12-07").first { it.size == 1 }
        assertEquals(1, entries.size)
        assertNotNull(entries.first().foodClientUuid)
    }

    @Test
    fun aiTextEstimate_parsesSuccessAndHandles503() = runTest {
        val vm = setupTestEnv(withServer = true)
        seedUserAndFoods()
        val serverUrl = mockWebServer.url("/").toString().trimEnd('/')
        prefs.setServerUrls(localServerUrl = serverUrl, remoteServerUrl = "")
        mockWebServer.enqueue(MockResponse().setBody("""{"sync_version":"1","server_utc":100}"""))
        mockWebServer.enqueue(
            MockResponse().setBody(
                """{"name":"Salmon Rice Bowl","serving_size_label":"1 bowl",""" +
                    """"kcal":620,"protein_g":42,"carbs_g":65,"fat_g":18,"source":"vision_ai"}"""
            )
        )
        vm.uiState.first { it.activeUserId == 1L }

        vm.setAiInputText("grilled salmon with 200g rice")
        vm.estimateWithAi()
        vm.uiState.first { it.aiEstimate != null }

        val est = vm.uiState.value.aiEstimate
        assertNotNull(est)
        assertEquals("Salmon Rice Bowl", est?.name)
        assertNull(vm.uiState.value.aiError)

        mockWebServer.enqueue(MockResponse().setBody("""{"sync_version":"1","server_utc":100}"""))
        mockWebServer.enqueue(MockResponse().setResponseCode(503))
        vm.estimateWithAi()
        vm.uiState.first { it.aiError != null }
        assertEquals(AiEstimateError.PROVIDER_UNAVAILABLE, vm.uiState.value.aiError)
    }
}
