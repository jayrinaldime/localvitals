package com.watchcompanion.app.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.watchcompanion.app.ui.theme.ThemeMode
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PreferencesRepositoryTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun defaults_matchSpecValues() = runTest {
        val repo = createRepository("defaults.preferences_pb", backgroundScope)
        val prefs = repo.preferencesFlow.first()

        assertEquals("", prefs.localServerUrl)
        assertEquals("", prefs.remoteServerUrl)
        assertTrue(prefs.homeWifiSsids.isEmpty())
        assertNull(prefs.activeUserId)
        assertNull(prefs.activeUserSlug)
        assertEquals(30, prefs.retentionDays)
        assertEquals(10_000, prefs.dailyStepsGoal)
        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertFalse(prefs.onboardingCompleted)
        assertNull(prefs.lastWatchSyncUtc)
        assertTrue(prefs.lowBatteryAlertEnabled)
        assertEquals(15, prefs.lowBatteryThresholdPct)
        assertFalse(prefs.lowBatteryNotifiedCycle)
        assertNull(prefs.lowBatteryNotifiedAtUtc)
    }

    @Test
    fun updatesAndClears_persistUrlsSsidsRetentionProfileAndTheme() = runTest {
        val repo = createRepository("updates.preferences_pb", backgroundScope)

        repo.setServerUrls("http://192.0.2.10:8765/", "https://watch.vpn.example/")
        repo.setHomeWifiSsids(setOf("\"HomeWifi5G\"", "  HomeWifi2G  ", ""))
        repo.setActiveProfile(userId = 7L, slug = "alex")
        repo.setRetentionDays(365)
        repo.setDailyStepsGoal(12_000)
        repo.setThemeMode(ThemeMode.DARK)
        repo.setOnboardingCompleted(true)
        repo.setLastWatchSyncUtc(1_796_450_000L)

        val updated = repo.preferencesFlow.first()
        assertEquals("http://192.0.2.10:8765", updated.localServerUrl)
        assertEquals("https://watch.vpn.example", updated.remoteServerUrl)
        assertEquals(setOf("HomeWifi5G", "HomeWifi2G"), updated.homeWifiSsids)
        assertEquals(7L, updated.activeUserId)
        assertEquals("alex", updated.activeUserSlug)
        assertEquals(365, updated.retentionDays)
        assertEquals(12_000, updated.dailyStepsGoal)
        assertEquals(ThemeMode.DARK, updated.themeMode)
        assertTrue(updated.onboardingCompleted)
        assertEquals(1_796_450_000L, updated.lastWatchSyncUtc)

        repo.setServerUrls("", "")
        repo.setHomeWifiSsids(emptySet())
        repo.setActiveProfile(null, null)
        repo.setLastWatchSyncUtc(null)

        val cleared = repo.preferencesFlow.first()
        assertEquals("", cleared.localServerUrl)
        assertEquals("", cleared.remoteServerUrl)
        assertTrue(cleared.homeWifiSsids.isEmpty())
        assertNull(cleared.activeUserId)
        assertNull(cleared.activeUserSlug)
        assertNull(cleared.lastWatchSyncUtc)
    }

    @Test
    fun getOrCreateClientId_isStableAcrossCalls() = runTest {
        var calls = 0
        val repo = createRepository("client_id.preferences_pb", backgroundScope) {
            calls += 1
            "client-uuid-$calls"
        }

        val first = repo.getOrCreateClientId()
        val second = repo.getOrCreateClientId()

        assertEquals("client-uuid-1", first)
        assertEquals(first, second)
        assertEquals(1, calls)
    }

    @Test
    fun setRetentionDays_rejectsUnsupportedWindow() = runTest {
        val repo = createRepository("invalid_retention.preferences_pb", backgroundScope)
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.test.runTest {
                repo.setRetentionDays(45)
            }
        }
    }

    @Test
    fun lowBatteryPreferences_persistAndValidateBounds() = runTest {
        val repo = createRepository("battery_prefs.preferences_pb", backgroundScope)
        repo.setLowBatteryAlertEnabled(false)
        repo.setLowBatteryThresholdPct(30)
        repo.setLowBatteryNotifiedCycle(notified = true, notifiedAtUtc = 1_796_450_100L)

        val updated = repo.preferencesFlow.first()
        assertFalse(updated.lowBatteryAlertEnabled)
        assertEquals(30, updated.lowBatteryThresholdPct)
        assertTrue(updated.lowBatteryNotifiedCycle)
        assertEquals(1_796_450_100L, updated.lowBatteryNotifiedAtUtc)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.test.runTest { repo.setLowBatteryThresholdPct(4) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.test.runTest { repo.setLowBatteryThresholdPct(55) }
        }
    }

    @Test
    fun openFoodFactsEnabled_defaultsTrueAndPersistsIndependentlyPerProfile() = runTest {
        val repo = createRepository("off_per_profile.preferences_pb", backgroundScope)

        assertTrue(repo.isOpenFoodFactsEnabled(-1L))
        assertTrue(repo.isOpenFoodFactsEnabled(1L))
        assertTrue(repo.isOpenFoodFactsEnabled(2L))

        repo.setOpenFoodFactsEnabled(userId = 1L, enabled = false)
        assertFalse(repo.isOpenFoodFactsEnabled(1L))
        assertTrue(repo.isOpenFoodFactsEnabled(2L))
        assertTrue(repo.isOpenFoodFactsEnabled(-1L))

        val prefs = repo.preferencesFlow.first()
        assertFalse(prefs.isOpenFoodFactsEnabled(1L))
        assertTrue(prefs.isOpenFoodFactsEnabled(2L))

        repo.setOpenFoodFactsEnabled(userId = 1L, enabled = true)
        assertTrue(repo.isOpenFoodFactsEnabled(1L))
        assertTrue(repo.preferencesFlow.first().openFoodFactsDisabledUserIds.isEmpty())
    }

    @Test
    fun migrateOpenFoodFactsPreference_preservesOptOutAcrossOfflineLink() = runTest {
        val repo = createRepository("off_migrate.preferences_pb", backgroundScope)

        // Opted-out offline profile (-1L) migrates its opt-out to server userId 7L
        repo.setOpenFoodFactsEnabled(userId = -1L, enabled = false)
        repo.migrateOpenFoodFactsPreference(fromUserId = -1L, toUserId = 7L)

        assertFalse(repo.isOpenFoodFactsEnabled(7L))
        assertTrue(repo.isOpenFoodFactsEnabled(-1L))

        // Enabled offline profile (-1L) does not overwrite an existing server profile's opt-out
        repo.setOpenFoodFactsEnabled(userId = 9L, enabled = false)
        repo.migrateOpenFoodFactsPreference(fromUserId = -1L, toUserId = 9L)
        assertFalse(repo.isOpenFoodFactsEnabled(9L))
    }

    private fun createRepository(
        fileName: String,
        scope: kotlinx.coroutines.CoroutineScope,
        uuidGenerator: () -> String = { "fixed-uuid" }
    ): PreferencesRepository {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempDir, fileName) }
        )
        return PreferencesRepository(dataStore = dataStore, uuidGenerator = uuidGenerator)
    }
}
