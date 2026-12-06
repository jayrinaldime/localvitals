package com.watchcompanion.app.ble

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.BearerTokenProvider
import com.watchcompanion.app.data.remote.ServerEndpointResolver
import com.watchcompanion.app.data.remote.WatchApiClientFactory
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BleHandoffControllerTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var lanServer: MockWebServer
    private lateinit var vpnServer: MockWebServer

    @BeforeEach
    fun setUp() {
        lanServer = MockWebServer().apply { start() }
        vpnServer = MockWebServer().apply { start() }
    }

    @AfterEach
    fun tearDown() {
        lanServer.shutdown()
        vpnServer.shutdown()
    }

    private class FakeWifiSsidProvider(initialSsid: String? = null) : WifiSsidProvider {
        val mutableSsid = MutableStateFlow(initialSsid)
        var refreshCalls = 0
            private set
        var refreshedSsid: String? = null

        override val currentSsid: StateFlow<String?> = mutableSsid
        override fun start() = Unit
        override fun stop() = Unit
        override fun refresh() {
            refreshCalls++
            refreshedSsid?.let { mutableSsid.value = it }
        }
    }

    private class NullTokenProvider : BearerTokenProvider {
        override fun currentToken(): String? = null
        override suspend fun refreshFromStore(): String? = null
        override fun updateCachedToken(token: String?) = Unit
    }

    private fun createController(
        prefs: PreferencesRepository,
        ssidProvider: FakeWifiSsidProvider,
        dispatchers: TestCoroutineDispatchers
    ): BleHandoffController {
        val tokenProvider = NullTokenProvider()
        val resolver = ServerEndpointResolver(
            preferencesRepository = prefs,
            tokenProvider = tokenProvider,
            apiClientFactory = WatchApiClientFactory(tokenProvider, enableDebugLogging = false),
            dispatchers = dispatchers
        )
        return BleHandoffController(prefs, resolver, ssidProvider)
    }

    @Test
    fun `sanitizeSsid strips quotes and treats unknown ssid as null`() {
        assertEquals("MyHomeWiFi", AndroidWifiSsidProvider.sanitizeSsid("\"MyHomeWiFi\""))
        assertNull(AndroidWifiSsidProvider.sanitizeSsid("<unknown ssid>"))
        assertNull(AndroidWifiSsidProvider.sanitizeSsid("   "))
    }

    @Test
    fun `falls back to LAN probe when SSID is unavailable and marks AtHome`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempDir, "handoff_lan.preferences_pb") }
            )
        )
        prefs.setServerUrls(localServerUrl = lanServer.url("/").toString(), remoteServerUrl = "")
        lanServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))

        val controller = createController(prefs, FakeWifiSsidProvider(null), TestCoroutineDispatchers(dispatcher))
        val state = controller.evaluateHandoff()

        assertInstanceOf(BleHandoffState.AtHome::class.java, state)
        assertTrue(controller.isPhoneBlePausedByHomeServer())
    }

    @Test
    fun `transitions to AwayOnline when LAN fails and VPN succeeds`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempDir, "handoff_vpn.preferences_pb") }
            )
        )
        prefs.setServerUrls(
            localServerUrl = lanServer.url("/").toString(),
            remoteServerUrl = vpnServer.url("/").toString()
        )
        prefs.setHomeWifiSsids(setOf("HomeSSID"))
        lanServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        vpnServer.enqueue(MockResponse().setBody("""{"sync_version":"v2","server_utc":1000}"""))

        val controller = createController(prefs, FakeWifiSsidProvider("CafeWiFi"), TestCoroutineDispatchers(dispatcher))
        val state = controller.evaluateHandoff()

        assertInstanceOf(BleHandoffState.AwayOnline::class.java, state)
        assertFalse(controller.isPhoneBlePausedByHomeServer())
    }

    @Test
    fun `matches configured home wifi ssid case-insensitively and marks AtHome`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempDir, "handoff_ssid.preferences_pb") }
            )
        )
        prefs.setServerUrls(
            localServerUrl = lanServer.url("/").toString(),
            remoteServerUrl = vpnServer.url("/").toString()
        )
        prefs.setHomeWifiSsids(setOf("MyHomeWiFi"))
        lanServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        vpnServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val controller =
            createController(prefs, FakeWifiSsidProvider("myhomewifi"), TestCoroutineDispatchers(dispatcher))
        val state = controller.evaluateHandoff()

        assertInstanceOf(BleHandoffState.AtHome::class.java, state)
        assertTrue(controller.isPhoneBlePausedByHomeServer())
    }

    @Test
    fun `transitions to AwayOffline when neither LAN nor VPN responds`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempDir, "handoff_away_offline.preferences_pb") }
            )
        )
        prefs.setServerUrls(
            localServerUrl = lanServer.url("/").toString(),
            remoteServerUrl = vpnServer.url("/").toString()
        )
        prefs.setHomeWifiSsids(setOf("MyHomeWiFi"))
        lanServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        vpnServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val controller = createController(prefs, FakeWifiSsidProvider("CafeWiFi"), TestCoroutineDispatchers(dispatcher))
        val state = controller.evaluateHandoff()

        assertEquals(BleHandoffState.AwayOffline, state)
        assertFalse(controller.isPhoneBlePausedByHomeServer())
    }

    @Test
    fun `returns LocalOnly when no server is configured and not on home wifi`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempDir, "handoff_local.preferences_pb") }
            )
        )

        val controller = createController(prefs, FakeWifiSsidProvider(null), TestCoroutineDispatchers(dispatcher))
        val state = controller.evaluateHandoff()

        assertEquals(BleHandoffState.LocalOnly, state)
        assertFalse(controller.isPhoneBlePausedByHomeServer())
    }

    @Test
    fun `refreshWifiSsid delegates to provider and updates currentWifiSsid`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = PreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(SupervisorJob() + dispatcher),
                produceFile = { File(tempDir, "handoff_refresh.preferences_pb") }
            )
        )
        val ssidProvider = FakeWifiSsidProvider(null).apply { refreshedSsid = "DetectedHomeWiFi" }
        val controller = createController(prefs, ssidProvider, TestCoroutineDispatchers(dispatcher))

        assertNull(controller.currentWifiSsid.value)
        controller.refreshWifiSsid()

        assertEquals(1, ssidProvider.refreshCalls)
        assertEquals("DetectedHomeWiFi", controller.currentWifiSsid.value)
    }
}
