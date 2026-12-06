package com.watchcompanion.app.ui.onboarding

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.prefs.CipherProvider
import com.watchcompanion.app.data.prefs.EncryptedPayload
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.ConnectionTestResult
import com.watchcompanion.app.data.remote.SecureTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.sync.RetentionPruner
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.data.sync.SyncCoordinatorDependencies
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnboardingViewModelTest {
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
        Dispatchers.resetMain()
        database.close()
        server.shutdown()
    }

    private class PassThroughCipher : CipherProvider {
        override fun encrypt(plaintext: ByteArray) = EncryptedPayload(byteArrayOf(1, 2, 3), plaintext)
        override fun decrypt(payload: EncryptedPayload) = payload.ciphertext
    }

    private class StubWifiProvider : WifiSsidProvider {
        override val currentSsid: StateFlow<String?> = MutableStateFlow("HomeSSID")
        override fun start() = Unit
        override fun stop() = Unit
    }

    private fun buildViewModel(
        scope: CoroutineScope,
        dispatchers: TestCoroutineDispatchers
    ): Pair<OnboardingViewModel, PreferencesRepository> {
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "onb_prefs_${System.nanoTime()}.preferences_pb") }
            )
        )
        val tokenStore = SecureTokenStore(
            dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "onb_tok_${System.nanoTime()}.preferences_pb") }
            ),
            cipherProvider = PassThroughCipher()
        )
        val tokenProvider = SecureTokenProvider(tokenStore)
        val apiFactory = WatchApiClientFactory(tokenProvider, enableDebugLogging = false)
        val resolver = ServerEndpointResolver(prefs, tokenProvider, apiFactory, dispatchers)
        val handoff = BleHandoffController(prefs, resolver, StubWifiProvider())
        val avatarStorage = AvatarStorage(File(tempFolder.root, "avatars"), dispatchers)
        val clock = FakeClock(1_733_356_800L)
        val pruner = RetentionPruner(database.retentionDao(), clock, dispatchers, { null })
        val syncCoordinator = SyncCoordinator(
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
        val vm = OnboardingViewModel(
            OnboardingDependencies(
                database = database,
                preferencesRepository = prefs,
                secureTokenStore = tokenStore,
                tokenProvider = tokenProvider,
                endpointResolver = resolver,
                apiClientFactory = apiFactory,
                avatarStorage = avatarStorage,
                syncCoordinator = syncCoordinator,
                bleHandoffController = handoff,
                clock = clock
            )
        )
        return vm to prefs
    }

    @Test
    fun onboardingViewModel_surfacesAuthErrorAndLoadsValidProfiles() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, _) = buildViewModel(CoroutineScope(SupervisorJob() + dispatcher), TestCoroutineDispatchers(dispatcher))

        server.enqueue(MockResponse().setResponseCode(401))
        vm.updateLocalServerUrl(server.url("/").toString())
        vm.updateApiToken("wrong")
        vm.testConnection()
        val authState = vm.uiState.first { it.connectionTestResult != null }
        assertTrue(authState.connectionTestResult is ConnectionTestResult.AuthError)

        server.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        server.enqueue(
            MockResponse().setBody(
                """[{"user_id":7,"slug":"alex","display_name":"Alex","unit_system":"metric","is_default":true}]"""
            )
        )
        vm.updateApiToken("valid")
        vm.testConnection()
        val okState = vm.uiState.first { it.connectionTestResult is ConnectionTestResult.Success }

        assertTrue(okState.canProceedFromServerSetup)
        assertEquals(1, okState.serverProfiles.size)
        assertEquals(7L, okState.selectedProfileId)
    }

    @Test
    fun onboardingViewModel_offlineLocalProfileSavesSentinelUserAndCompletesOnboarding() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, prefs) = buildViewModel(
            CoroutineScope(SupervisorJob() + dispatcher),
            TestCoroutineDispatchers(dispatcher)
        )

        val done = CompletableDeferred<Unit>()
        vm.updateLocalDisplayName("Alex")
        vm.updateLocalUnitSystem("imperial")
        vm.completeOfflineOnboarding { done.complete(Unit) }
        done.await()

        val savedProfile = database.profileDao().getProfile(OFFLINE_USER_ID)
        assertEquals("Alex", savedProfile?.displayName)
        assertEquals("imperial", savedProfile?.unitSystem)
        assertTrue(prefs.preferencesFlow.first().onboardingCompleted)
    }

    @Test
    fun onboardingViewModel_cachesAllServerProfilesOnInitialSync() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, prefs) = buildViewModel(
            CoroutineScope(SupervisorJob() + dispatcher),
            TestCoroutineDispatchers(dispatcher)
        )

        server.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        server.enqueue(
            MockResponse().setBody(
                """
                [
                  {"user_id":1,"slug":"alex","display_name":"Alex","unit_system":"metric","is_default":true,"birth_year":1990,"sex":"male"},
                  {"user_id":2,"slug":"sam","display_name":"Sam","unit_system":"imperial","is_default":false,"birth_year":1994,"sex":"female"}
                ]
                """.trimIndent()
            )
        )
        vm.updateLocalServerUrl(server.url("/").toString())
        vm.testConnection()
        vm.uiState.first { it.serverProfiles.size == 2 }

        // Initial sync: version, version, pull, users
        server.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        server.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "schema_version": 1,
                  "server_utc": 1000,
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
                    "birth_year": 1990,
                    "sex": "male",
                    "assigned_watches": []
                  }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """
                [
                  {"user_id":1,"slug":"alex","display_name":"Alex","unit_system":"metric","is_default":true,"birth_year":1990,"sex":"male"},
                  {"user_id":2,"slug":"sam","display_name":"Sam","unit_system":"imperial","is_default":false,"birth_year":1994,"sex":"female"}
                ]
                """.trimIndent()
            )
        )

        val done = CompletableDeferred<Unit>()
        vm.startInitialServerSync { done.complete(Unit) }
        done.await()

        val allProfiles = database.profileDao().observeProfiles().first()
        assertEquals(2, allProfiles.size)
        assertEquals(1L, prefs.preferencesFlow.first().activeUserId)
        assertEquals(1994, database.profileDao().getProfile(2L)?.birthYear)
    }
}
