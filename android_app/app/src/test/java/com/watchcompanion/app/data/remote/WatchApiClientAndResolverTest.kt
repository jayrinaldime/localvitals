package com.watchcompanion.app.data.remote

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.watchcompanion.app.data.prefs.PreferencesRepository
import com.watchcompanion.app.data.remote.dto.MobileDailyNoteDto
import com.watchcompanion.app.data.remote.dto.MobileDesiredConfigDto
import com.watchcompanion.app.data.remote.dto.MobileDeviceConfigDto
import com.watchcompanion.app.data.remote.dto.MobileSyncPushRequestDto
import com.watchcompanion.app.data.remote.dto.MobileTelemetryPushDto
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.logging.HttpLoggingInterceptor
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import retrofit2.HttpException

class WatchApiClientAndResolverTest {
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

    private class FakeTokenProvider(private var token: String?) : BearerTokenProvider {
        override fun currentToken(): String? = token
        override suspend fun refreshFromStore(): String? = token
        override fun updateCachedToken(token: String?) {
            this.token = token
        }
    }

    private fun createPrefs(scope: CoroutineScope): PreferencesRepository {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempDir, "prefs_${System.nanoTime()}.preferences_pb") }
        )
        return PreferencesRepository(dataStore)
    }

    @Test
    fun `push and pull serialize contract fields and redact Authorization header in logs`() = runTest {
        val secretToken = "super-secret-token-xyz-987"
        val capturedLogs = CopyOnWriteArrayList<String>()
        val factory = WatchApiClientFactory(
            tokenProvider = FakeTokenProvider(secretToken),
            logger = HttpLoggingInterceptor.Logger { capturedLogs.add(it) },
            enableDebugLogging = true
        )

        lanServer.enqueue(MockResponse().setResponseCode(200).setBody(PUSH_RESPONSE_JSON))
        lanServer.enqueue(MockResponse().setResponseCode(200).setBody(PULL_RESPONSE_JSON))

        val service = factory.createService(lanServer.url("/").toString())
        val pushResponse = service.mobilePush(userSlug = "alex", request = samplePushRequest())

        val pushRequest = lanServer.takeRequest()
        assertEquals("Bearer $secretToken", pushRequest.getHeader("Authorization"))
        val pushBody = pushRequest.body.readUtf8()
        assertTrue(pushBody.contains("\"config_key\":\"hr\""))
        assertTrue(pushBody.contains("\"device_configs\""))
        assertEquals("v2-abc", pushResponse.syncVersion)

        val pullResponse = service.mobilePull(userSlug = "alex", sinceUtc = 0L, retentionDays = 30, pageDays = 30)
        assertTrue(pullResponse.hasMore)
        assertEquals("2026-11-05", pullResponse.nextCursor)
        assertEquals(1733350000L, pullResponse.profile.avatarUpdatedUtc)
        assertEquals(1733356000L, pullResponse.profile.assignedWatches.first().lastSyncUtc)

        assertTrue(capturedLogs.isNotEmpty())
        assertFalse(
            capturedLogs.any { it.contains(secretToken) },
            "Authorization token must never appear in HTTP logs"
        )
    }

    private fun samplePushRequest(): MobileSyncPushRequestDto = MobileSyncPushRequestDto(
        clientId = "android-test-1",
        deviceLabel = "Pixel Test",
        appVersion = "1.0.0",
        dailyNotes = listOf(
            MobileDailyNoteDto(localDate = "2026-12-05", notes = "Great run", createdUtc = 100L, updatedUtc = 200L)
        ),
        desiredDeviceConfigs = listOf(
            MobileDesiredConfigDto(
                deviceMac = "AA:BB:CC:DD:EE:FF",
                configKey = "hr",
                configJson = """{"enabled":true,"interval_min":5}""",
                updatedUtc = 200L
            )
        ),
        telemetry = MobileTelemetryPushDto(
            sourceDeviceMac = "AA:BB:CC:DD:EE:FF",
            deviceConfigs = listOf(
                MobileDeviceConfigDto(
                    deviceMac = "AA:BB:CC:DD:EE:FF",
                    configKey = "hr",
                    configJson = """{"enabled":true}""",
                    updatedUtc = 200L
                )
            )
        )
    )

    companion object {
        private val PUSH_RESPONSE_JSON = """
            {
              "schema_version": 1,
              "server_utc": 1733356800,
              "sync_version": "v2-abc",
              "accepted_counts": {"daily_notes": 1, "desired_device_configs": 1, "telemetry_rows": 1},
              "conflicts_resolved": 0,
              "energy_dates_recomputed": ["2026-12-05"]
            }
        """.trimIndent()

        private val PULL_RESPONSE_JSON = """
            {
              "schema_version": 1,
              "server_utc": 1733356900,
              "sync_version": "v2-def",
              "retention_days": 30,
              "since_utc": 0,
              "has_more": true,
              "next_cursor": "2026-11-05",
              "profile": {
                "user_id": 1,
                "slug": "alex",
                "display_name": "Alex",
                "timezone": "Asia/Tokyo",
                "unit_system": "metric",
                "avatar_updated_utc": 1733350000,
                "assigned_watches": [
                  {
                    "device_mac": "AA:BB:CC:DD:EE:FF",
                    "name": "HK13_XXXX",
                    "priority": 100,
                    "last_sync_utc": 1733356000
                  }
                ]
              }
            }
        """.trimIndent()
    }

    @Test
    fun `resolver falls back from unreachable LAN to Remote VPN`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = createPrefs(CoroutineScope(SupervisorJob() + dispatcher))
        val tokenProvider = FakeTokenProvider("tok-123")
        val factory = WatchApiClientFactory(tokenProvider = tokenProvider, enableDebugLogging = false)
        val resolver = ServerEndpointResolver(
            preferencesRepository = prefs,
            tokenProvider = tokenProvider,
            apiClientFactory = factory,
            dispatchers = TestCoroutineDispatchers(dispatcher)
        )

        lanServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        vpnServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"sync_version":"vpn-v2","server_utc":1733357000}""")
        )

        prefs.setServerUrls(
            localServerUrl = lanServer.url("/").toString(),
            remoteServerUrl = vpnServer.url("/").toString()
        )

        val result = resolver.resolveEndpoint()
        val remote = assertInstanceOf(ReachabilityResult.RemoteVpn::class.java, result)
        assertEquals("vpn-v2", remote.version.syncVersion)
    }

    @Test
    fun `resolver returns AuthFailed on 401 and testConnection surfaces AuthError`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val prefs = createPrefs(CoroutineScope(SupervisorJob() + dispatcher))
        val tokenProvider = FakeTokenProvider("bad-token")
        val factory = WatchApiClientFactory(tokenProvider = tokenProvider, enableDebugLogging = false)
        val resolver = ServerEndpointResolver(
            preferencesRepository = prefs,
            tokenProvider = tokenProvider,
            apiClientFactory = factory,
            dispatchers = TestCoroutineDispatchers(dispatcher)
        )

        lanServer.enqueue(MockResponse().setResponseCode(401))
        val testResult = resolver.testConnection(
            localUrl = lanServer.url("/").toString(),
            remoteUrl = "",
            token = "bad-token"
        )
        val authError = assertInstanceOf(ConnectionTestResult.AuthError::class.java, testResult)
        assertEquals(401, authError.httpCode)
    }

    @Test
    fun `HTTP 500 propagates cleanly as HttpException`() = runTest {
        val factory = WatchApiClientFactory(
            tokenProvider = FakeTokenProvider(null),
            enableDebugLogging = false
        )
        lanServer.enqueue(MockResponse().setResponseCode(500).setBody("""{"detail":"boom"}"""))
        val service = factory.createService(lanServer.url("/").toString())

        val exc = assertThrows<HttpException> {
            service.mobilePull(userSlug = "alex")
        }
        assertEquals(500, exc.code())
    }
}
