package com.watchcompanion.app.ui.settings

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.watchcompanion.app.ble.BleHandoffController
import com.watchcompanion.app.ble.WifiSsidProvider
import com.watchcompanion.app.data.local.AvatarStorage
import com.watchcompanion.app.data.local.WatchDatabase
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.CipherProvider
import com.watchcompanion.app.data.prefs.EncryptedPayload
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.prefs.SecureTokenStore
import com.watchcompanion.app.data.remote.SecureTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.data.sync.RetentionPruner
import com.watchcompanion.app.data.sync.SyncCoordinator
import com.watchcompanion.app.data.sync.SyncCoordinatorDependencies
import com.watchcompanion.app.testutil.FakeClock
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import com.watchcompanion.app.ui.theme.ThemeMode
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
import org.junit.After
import org.junit.Assert.assertEquals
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
class SettingsViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: WatchDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        database.close()
    }

    private class PassThroughCipher : CipherProvider {
        override fun encrypt(plaintext: ByteArray) = EncryptedPayload(byteArrayOf(1, 2, 3), plaintext)
        override fun decrypt(payload: EncryptedPayload) = payload.ciphertext
    }

    private class StubWifiProvider : WifiSsidProvider {
        val mutableSsid = MutableStateFlow<String?>("HomeWiFi")
        var refreshCalls = 0
            private set

        override val currentSsid: StateFlow<String?> = mutableSsid
        override fun start() = Unit
        override fun stop() = Unit
        override fun refresh() {
            refreshCalls++
            mutableSsid.value = "DetectedHomeWiFi"
        }
    }

    private fun buildSettingsFixture(
        scope: CoroutineScope,
        dispatchers: TestCoroutineDispatchers
    ): Triple<SettingsViewModel, PreferencesRepository, SecureTokenStore> {
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "set_prefs_${System.nanoTime()}.preferences_pb") }
            )
        )
        val tokenStore = SecureTokenStore(
            dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "set_tok_${System.nanoTime()}.preferences_pb") }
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
        val vm = SettingsViewModel(
            SettingsDependencies(
                database = database,
                preferencesRepository = prefs,
                secureTokenStore = tokenStore,
                tokenProvider = tokenProvider,
                endpointResolver = resolver,
                avatarStorage = avatarStorage,
                retentionPruner = pruner,
                syncCoordinator = coordinator,
                bleHandoffController = handoff,
                clock = clock
            )
        )
        return Triple(vm, prefs, tokenStore)
    }

    @Test
    fun settingsViewModel_updatesThemeRetentionProfileAndToken() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, prefs, tokenStore) = buildSettingsFixture(
            CoroutineScope(SupervisorJob() + dispatcher),
            TestCoroutineDispatchers(dispatcher)
        )

        database.profileDao().upsertProfile(
            UserProfileEntity(
                userId = 1L,
                slug = "alex",
                displayName = "Alex",
                unitSystem = "metric",
                isDefault = true,
                createdUtc = 100L,
                updatedUtc = 100L
            )
        )
        prefs.setActiveProfile(1L, "alex")
        vm.uiState.first { it.activeProfile?.userId == 1L }

        vm.setThemeMode(ThemeMode.DARK)
        vm.setRetentionDays(90)
        vm.updateActiveProfileDetails("Alex Updated", "imperial", "Asia/Tokyo")
        vm.saveServerConfig("http://192.0.2.10:8765", "", "my-token-123", clearToken = false)

        val updatedPrefs = prefs.preferencesFlow.first { it.themeMode == ThemeMode.DARK && it.retentionDays == 90 }
        assertEquals(ThemeMode.DARK, updatedPrefs.themeMode)
        assertEquals(90, updatedPrefs.retentionDays)
        tokenStore.hasTokenFlow.first { it }
        assertEquals("my-token-123", tokenStore.getToken())

        val updatedProfile = database.profileDao().observeProfile(1L).first { it?.displayName == "Alex Updated" }
        assertEquals("Alex Updated", updatedProfile?.displayName)
        assertEquals("imperial", updatedProfile?.unitSystem)
        assertEquals(SyncState.PENDING_PUSH, updatedProfile?.profileSyncState)

        vm.removeAvatar()
        vm.saveServerConfig("http://192.0.2.10:8765", "", "", clearToken = true)

        val deletedAvatarProfile = database.profileDao().observeProfile(1L).first {
            it?.avatarSyncState == AvatarSyncState.PENDING_DELETE
        }
        assertEquals(AvatarSyncState.PENDING_DELETE, deletedAvatarProfile?.avatarSyncState)
        tokenStore.hasTokenFlow.first { !it }
        assertNull(tokenStore.getToken())

        vm.refreshCurrentWifiSsid()
        val refreshedState = vm.uiState.first { it.currentWifiSsid == "DetectedHomeWiFi" }
        assertEquals("DetectedHomeWiFi", refreshedState.currentWifiSsid)
    }

    @Test
    fun settingsViewModel_updatesBirthYearSexAndSwitchesProfiles() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, prefs, _) = buildSettingsFixture(
            CoroutineScope(SupervisorJob() + dispatcher),
            TestCoroutineDispatchers(dispatcher)
        )

        val p1 =
            UserProfileEntity(userId = 1L, slug = "alex", displayName = "Alex", createdUtc = 100L, updatedUtc = 100L)
        val p2 = UserProfileEntity(userId = 2L, slug = "sam", displayName = "Sam", createdUtc = 100L, updatedUtc = 100L)
        database.profileDao().upsertProfiles(listOf(p1, p2))
        prefs.setActiveProfile(1L, "alex")
        vm.uiState.first { it.activeProfile?.userId == 1L }

        vm.updateActiveProfileDetails(
            "Alex",
            "metric",
            "UTC",
            birthYear = 1991,
            sex = "male",
            birthDate = "1991-05-06"
        )
        val withBirth = database.profileDao().observeProfile(1L).first { it?.birthDate == "1991-05-06" }
        assertEquals(1991, withBirth?.birthYear)
        assertEquals("1991-05-06", withBirth?.birthDate)
        assertEquals("male", withBirth?.sex)

        vm.updateActiveProfileDetails(
            "Alex",
            "metric",
            "UTC",
            birthYear = null,
            sex = null,
            birthDate = null
        )
        val cleared = database.profileDao().observeProfile(1L).first {
            it?.birthYear == null && it?.birthDate == null && it?.sex == null
        }
        assertNull(cleared?.birthYear)
        assertNull(cleared?.birthDate)
        assertNull(cleared?.sex)

        vm.switchProfile(p2)
        val switchedPrefs = prefs.preferencesFlow.first { it.activeUserId == 2L }
        assertEquals("sam", switchedPrefs.activeUserSlug)
    }

    @Test
    fun settingsViewModel_linksOfflineProfileToServerProfile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, prefs, _) = buildSettingsFixture(
            CoroutineScope(SupervisorJob() + dispatcher),
            TestCoroutineDispatchers(dispatcher)
        )

        val offline = UserProfileEntity(
            userId = OFFLINE_USER_ID,
            slug = "local",
            displayName = "Local",
            createdUtc = 100L,
            updatedUtc = 100L
        )
        val serverProfile = UserProfileEntity(
            userId = 9L,
            slug = "alex",
            displayName = "Alex",
            birthYear = 1993,
            sex = "female",
            createdUtc = 100L,
            updatedUtc = 100L
        )
        database.profileDao().upsertProfiles(listOf(offline, serverProfile))
        prefs.setActiveProfile(OFFLINE_USER_ID, "local")
        vm.uiState.first { it.activeProfile?.userId == OFFLINE_USER_ID }

        val linked = CompletableDeferred<Unit>()
        vm.linkOfflineProfileToServer(serverProfile) { linked.complete(Unit) }
        linked.await()
        val updatedPrefs = prefs.preferencesFlow.first { it.activeUserId == 9L }
        assertEquals("alex", updatedPrefs.activeUserSlug)
        assertNull(database.profileDao().getProfile(OFFLINE_USER_ID))
    }

    @Test
    fun settingsViewModel_openFoodFactsToggle_updatesOnlyActiveProfileAndReflectsSwitch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val (vm, prefs, _) = buildSettingsFixture(
            CoroutineScope(SupervisorJob() + dispatcher),
            TestCoroutineDispatchers(dispatcher)
        )

        val profileA = UserProfileEntity(
            userId = 1L,
            slug = "alex",
            displayName = "Alex",
            isDefault = true,
            createdUtc = 100L,
            updatedUtc = 100L
        )
        val profileB = UserProfileEntity(
            userId = 2L,
            slug = "sam",
            displayName = "Sam",
            createdUtc = 100L,
            updatedUtc = 100L
        )
        database.profileDao().upsertProfiles(listOf(profileA, profileB))
        prefs.setActiveProfile(1L, "alex")
        val initial = vm.uiState.first { it.activeProfile?.userId == 1L }
        assertEquals(true, initial.openFoodFactsEnabled)

        vm.setOpenFoodFactsEnabled(false)
        val afterDisable = vm.uiState.first { it.activeProfile?.userId == 1L && !it.openFoodFactsEnabled }
        assertEquals(false, afterDisable.openFoodFactsEnabled)

        vm.switchProfile(profileB)
        val onProfileB = vm.uiState.first { it.activeProfile?.userId == 2L }
        assertEquals(true, onProfileB.openFoodFactsEnabled)

        vm.switchProfile(profileA)
        val backOnProfileA = vm.uiState.first { it.activeProfile?.userId == 1L }
        assertEquals(false, backOnProfileA.openFoodFactsEnabled)
    }
}
