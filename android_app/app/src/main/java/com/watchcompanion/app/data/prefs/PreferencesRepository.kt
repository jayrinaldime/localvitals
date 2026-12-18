package com.watchcompanion.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.watchcompanion.app.ui.theme.ThemeMode
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_preferences"
)

data class AppPreferences(
    val localServerUrl: String = "",
    val remoteServerUrl: String = "",
    val homeWifiSsids: Set<String> = emptySet(),
    val activeUserId: Long? = null,
    val activeUserSlug: String? = null,
    val retentionDays: Int = DEFAULT_RETENTION_DAYS,
    val dailyStepsGoal: Int = DEFAULT_DAILY_STEPS_GOAL,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val clientId: String = "",
    val lastWatchSyncUtc: Long? = null,
    val lowBatteryAlertEnabled: Boolean = true,
    val lowBatteryThresholdPct: Int = DEFAULT_LOW_BATTERY_THRESHOLD_PCT,
    val lowBatteryNotifiedCycle: Boolean = false,
    val lowBatteryNotifiedAtUtc: Long? = null,
    val dietAutoTagAlcohol: Boolean = true,
    val openFoodFactsDisabledUserIds: Set<Long> = emptySet(),
    val tapeHapticChimeEnabled: Boolean = true,
    val tapeOfflinePolicy: String = TAPE_OFFLINE_POLICY_ASK,
    val tapeLastSeenEpochSec: Long? = null
) {
    fun isOpenFoodFactsEnabled(userId: Long): Boolean = userId !in openFoodFactsDisabledUserIds

    companion object {
        const val DEFAULT_RETENTION_DAYS = 30
        const val DEFAULT_DAILY_STEPS_GOAL = 10_000
        const val DEFAULT_LOW_BATTERY_THRESHOLD_PCT = 15
        const val MIN_LOW_BATTERY_THRESHOLD_PCT = 5
        const val MAX_LOW_BATTERY_THRESHOLD_PCT = 50
        const val TAPE_OFFLINE_POLICY_ASK = "ask"
        const val TAPE_OFFLINE_POLICY_IGNORE = "ignore"
        val ALLOWED_RETENTION_DAYS: Set<Int> = setOf(30, 90, 180, 365, 730, 1095)
    }
}

class PreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    constructor(context: Context) : this(context.applicationContext.appPreferencesDataStore)

    val preferencesFlow: Flow<AppPreferences> = dataStore.data.map { prefs ->
        AppPreferences(
            localServerUrl = prefs[Keys.LOCAL_SERVER_URL].orEmpty(),
            remoteServerUrl = prefs[Keys.REMOTE_SERVER_URL].orEmpty(),
            homeWifiSsids = prefs[Keys.HOME_WIFI_SSIDS].orEmpty(),
            activeUserId = prefs[Keys.ACTIVE_USER_ID],
            activeUserSlug = prefs[Keys.ACTIVE_USER_SLUG],
            retentionDays = prefs[Keys.RETENTION_DAYS]
                ?.takeIf { it in AppPreferences.ALLOWED_RETENTION_DAYS }
                ?: AppPreferences.DEFAULT_RETENTION_DAYS,
            dailyStepsGoal = prefs[Keys.DAILY_STEPS_GOAL]
                ?.takeIf { it > 0 }
                ?: AppPreferences.DEFAULT_DAILY_STEPS_GOAL,
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { raw -> ThemeMode.entries.firstOrNull { it.name == raw } }
                ?: ThemeMode.SYSTEM,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            clientId = prefs[Keys.CLIENT_ID].orEmpty(),
            lastWatchSyncUtc = prefs[Keys.LAST_WATCH_SYNC_UTC],
            lowBatteryAlertEnabled = prefs[Keys.LOW_BATTERY_ALERT_ENABLED] ?: true,
            lowBatteryThresholdPct = prefs[Keys.LOW_BATTERY_THRESHOLD_PCT]
                ?.takeIf {
                    it in AppPreferences.MIN_LOW_BATTERY_THRESHOLD_PCT..AppPreferences.MAX_LOW_BATTERY_THRESHOLD_PCT
                }
                ?: AppPreferences.DEFAULT_LOW_BATTERY_THRESHOLD_PCT,
            lowBatteryNotifiedCycle = prefs[Keys.LOW_BATTERY_NOTIFIED_CYCLE] ?: false,
            lowBatteryNotifiedAtUtc = prefs[Keys.LOW_BATTERY_NOTIFIED_AT_UTC],
            dietAutoTagAlcohol = prefs[Keys.DIET_AUTO_TAG_ALCOHOL] ?: true,
            openFoodFactsDisabledUserIds = prefs[Keys.OPEN_FOOD_FACTS_DISABLED_USER_IDS]
                .orEmpty()
                .mapNotNull { it.toLongOrNull() }
                .toSet(),
            tapeHapticChimeEnabled = prefs[Keys.TAPE_HAPTIC_CHIME_ENABLED] ?: true,
            tapeOfflinePolicy = prefs[Keys.TAPE_OFFLINE_POLICY]
                ?.takeIf {
                    it == AppPreferences.TAPE_OFFLINE_POLICY_ASK ||
                        it == AppPreferences.TAPE_OFFLINE_POLICY_IGNORE
                }
                ?: AppPreferences.TAPE_OFFLINE_POLICY_ASK,
            tapeLastSeenEpochSec = prefs[Keys.TAPE_LAST_SEEN_EPOCH_SEC]
        )
    }

    val themeModeFlow: Flow<ThemeMode> = preferencesFlow.map { it.themeMode }

    suspend fun getOrCreateClientId(): String {
        val existing = dataStore.data.map { it[Keys.CLIENT_ID] }.first()
        if (!existing.isNullOrBlank()) return existing
        var created = ""
        dataStore.edit { prefs ->
            val current = prefs[Keys.CLIENT_ID]
            if (current.isNullOrBlank()) {
                created = uuidGenerator()
                prefs[Keys.CLIENT_ID] = created
            } else {
                created = current
            }
        }
        return created
    }

    suspend fun setServerUrls(localServerUrl: String, remoteServerUrl: String) {
        dataStore.edit { prefs ->
            val normalizedLocal = localServerUrl.trim().trimEnd('/')
            val normalizedRemote = remoteServerUrl.trim().trimEnd('/')
            if (normalizedLocal.isEmpty()) {
                prefs.remove(Keys.LOCAL_SERVER_URL)
            } else {
                prefs[Keys.LOCAL_SERVER_URL] = normalizedLocal
            }
            if (normalizedRemote.isEmpty()) {
                prefs.remove(Keys.REMOTE_SERVER_URL)
            } else {
                prefs[Keys.REMOTE_SERVER_URL] = normalizedRemote
            }
        }
    }

    suspend fun setHomeWifiSsids(ssids: Set<String>) {
        val cleaned = ssids.map { it.trim().removeSurrounding("\"") }
            .filter { it.isNotEmpty() }
            .toSet()
        dataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(Keys.HOME_WIFI_SSIDS)
            } else {
                prefs[Keys.HOME_WIFI_SSIDS] = cleaned
            }
        }
    }

    suspend fun setActiveProfile(userId: Long?, slug: String?) {
        dataStore.edit { prefs ->
            if (userId == null) {
                prefs.remove(Keys.ACTIVE_USER_ID)
            } else {
                prefs[Keys.ACTIVE_USER_ID] = userId
            }
            if (slug.isNullOrBlank()) {
                prefs.remove(Keys.ACTIVE_USER_SLUG)
            } else {
                prefs[Keys.ACTIVE_USER_SLUG] = slug.trim()
            }
        }
    }

    suspend fun setRetentionDays(days: Int) {
        require(days in AppPreferences.ALLOWED_RETENTION_DAYS) {
            "Unsupported retentionDays=$days; allowed=${AppPreferences.ALLOWED_RETENTION_DAYS}"
        }
        dataStore.edit { prefs ->
            prefs[Keys.RETENTION_DAYS] = days
        }
    }

    suspend fun setDailyStepsGoal(steps: Int) {
        require(steps > 0) { "dailyStepsGoal must be positive" }
        dataStore.edit { prefs ->
            prefs[Keys.DAILY_STEPS_GOAL] = steps
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setLastWatchSyncUtc(epochSeconds: Long?) {
        dataStore.edit { prefs ->
            if (epochSeconds == null) {
                prefs.remove(Keys.LAST_WATCH_SYNC_UTC)
            } else {
                prefs[Keys.LAST_WATCH_SYNC_UTC] = epochSeconds
            }
        }
    }

    suspend fun setLowBatteryAlertEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.LOW_BATTERY_ALERT_ENABLED] = enabled
        }
    }

    suspend fun setLowBatteryThresholdPct(thresholdPct: Int) {
        require(
            thresholdPct in AppPreferences.MIN_LOW_BATTERY_THRESHOLD_PCT..AppPreferences.MAX_LOW_BATTERY_THRESHOLD_PCT
        ) {
            "lowBatteryThresholdPct=$thresholdPct must be in " +
                "${AppPreferences.MIN_LOW_BATTERY_THRESHOLD_PCT}..${AppPreferences.MAX_LOW_BATTERY_THRESHOLD_PCT}"
        }
        dataStore.edit { prefs ->
            prefs[Keys.LOW_BATTERY_THRESHOLD_PCT] = thresholdPct
        }
    }

    suspend fun setLowBatteryNotifiedCycle(notified: Boolean, notifiedAtUtc: Long?) {
        dataStore.edit { prefs ->
            prefs[Keys.LOW_BATTERY_NOTIFIED_CYCLE] = notified
            if (notifiedAtUtc == null) {
                prefs.remove(Keys.LOW_BATTERY_NOTIFIED_AT_UTC)
            } else {
                prefs[Keys.LOW_BATTERY_NOTIFIED_AT_UTC] = notifiedAtUtc
            }
        }
    }

    suspend fun setDietAutoTagAlcohol(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.DIET_AUTO_TAG_ALCOHOL] = enabled
        }
    }

    suspend fun isOpenFoodFactsEnabled(userId: Long): Boolean = preferencesFlow.first().isOpenFoodFactsEnabled(userId)

    suspend fun setOpenFoodFactsEnabled(userId: Long, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.OPEN_FOOD_FACTS_DISABLED_USER_IDS].orEmpty().toMutableSet()
            val key = userId.toString()
            if (enabled) {
                current.remove(key)
            } else {
                current.add(key)
            }
            if (current.isEmpty()) {
                prefs.remove(Keys.OPEN_FOOD_FACTS_DISABLED_USER_IDS)
            } else {
                prefs[Keys.OPEN_FOOD_FACTS_DISABLED_USER_IDS] = current
            }
        }
    }

    suspend fun migrateOpenFoodFactsPreference(fromUserId: Long, toUserId: Long) {
        if (fromUserId == toUserId) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.OPEN_FOOD_FACTS_DISABLED_USER_IDS].orEmpty()
            val fromKey = fromUserId.toString()
            if (fromKey !in current) return@edit
            val updated = current.toMutableSet()
            updated.remove(fromKey)
            updated.add(toUserId.toString())
            prefs[Keys.OPEN_FOOD_FACTS_DISABLED_USER_IDS] = updated
        }
    }

    suspend fun setTapeHapticChimeEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.TAPE_HAPTIC_CHIME_ENABLED] = enabled
        }
    }

    suspend fun setTapeOfflinePolicy(policy: String) {
        dataStore.edit { prefs ->
            prefs[Keys.TAPE_OFFLINE_POLICY] = policy
        }
    }

    suspend fun setTapeLastSeenEpochSec(epochSec: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.TAPE_LAST_SEEN_EPOCH_SEC] = epochSec
        }
    }

    private object Keys {
        val LOCAL_SERVER_URL = stringPreferencesKey("local_server_url")
        val REMOTE_SERVER_URL = stringPreferencesKey("remote_server_url")
        val HOME_WIFI_SSIDS = stringSetPreferencesKey("home_wifi_ssids")
        val ACTIVE_USER_ID = longPreferencesKey("active_user_id")
        val ACTIVE_USER_SLUG = stringPreferencesKey("active_user_slug")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val DAILY_STEPS_GOAL = intPreferencesKey("daily_steps_goal")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val CLIENT_ID = stringPreferencesKey("client_id")
        val LAST_WATCH_SYNC_UTC = longPreferencesKey("last_watch_sync_utc")
        val LOW_BATTERY_ALERT_ENABLED = booleanPreferencesKey("low_battery_alert_enabled")
        val LOW_BATTERY_THRESHOLD_PCT = intPreferencesKey("low_battery_threshold_pct")
        val LOW_BATTERY_NOTIFIED_CYCLE = booleanPreferencesKey("low_battery_notified_cycle")
        val LOW_BATTERY_NOTIFIED_AT_UTC = longPreferencesKey("low_battery_notified_at_utc")
        val DIET_AUTO_TAG_ALCOHOL = booleanPreferencesKey("diet_auto_tag_alcohol")
        val OPEN_FOOD_FACTS_DISABLED_USER_IDS = stringSetPreferencesKey("open_food_facts_disabled_user_ids")
        val TAPE_HAPTIC_CHIME_ENABLED = booleanPreferencesKey("tape_haptic_chime_enabled")
        val TAPE_OFFLINE_POLICY = stringPreferencesKey("tape_offline_policy")
        val TAPE_LAST_SEEN_EPOCH_SEC = longPreferencesKey("tape_last_seen_epoch_sec")
    }
}
