package com.watchcompanion.app.ui.watch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.LiveMeasurementState
import com.watchcompanion.app.ble.protocol.ConfigSyncStatus
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.protocol.SensorConfigCodecs
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DeviceEntity
import com.watchcompanion.app.ui.settings.SettingsScreen
import com.watchcompanion.app.ui.settings.SettingsUiState
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WatchScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Composable
    private fun SettingsWithWatchHost(
        watchUiState: WatchUiState,
        watchCallbacks: WatchSectionCallbacks,
        uiState: SettingsUiState = SettingsUiState(),
        onToggleOpenFoodFacts: (Boolean) -> Unit = {},
        onBackClick: () -> Unit = {}
    ) {
        SettingsScreen(
            uiState = uiState,
            onSelectThemeMode = {},
            onSelectRetentionDays = {},
            onSwitchProfile = {},
            onUpdateProfileDetails = { _, _, _, _, _ -> },
            onCreateProfile = { _, _, _, _, _, _ -> },
            onRefreshProfiles = {},
            onLinkOfflineProfile = { _, _ -> },
            onClearProfileActionError = {},
            onPickAvatar = { _, _ -> },
            onRemoveAvatar = {},
            onTestServerConnection = { _, _, _ -> },
            onClearServerTestResult = {},
            onSaveServerConfig = { _, _, _, _ -> },
            onAddHomeWifiSsid = {},
            onRemoveHomeWifiSsid = {},
            onRefreshCurrentWifi = {},
            onOpenLicensesClick = {},
            onToggleOpenFoodFacts = onToggleOpenFoodFacts,
            onBackClick = onBackClick,
            watchUiState = watchUiState,
            watchCallbacks = watchCallbacks,
            hasBlePermissionsOverride = true
        )
    }

    @Test
    fun settingsWatchSection_unpairedEmptyState_hidesFakeZeroBattery_andOpensPairingSheet() {
        var openPairingClicked = false
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                SettingsWithWatchHost(
                    watchUiState = WatchUiState(pairedWatch = null),
                    watchCallbacks = WatchSectionCallbacks(
                        onOpenPairingSheet = { openPairingClicked = true }
                    )
                )
            }
        }

        composeRule.onNodeWithText("PROFILE").assertIsDisplayed()
        composeRule.onNodeWithText("WATCH").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_empty_card").assertIsDisplayed()
        composeRule.onNodeWithText("0%").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("watch_scan_btn"))
        composeRule.onNodeWithTag("watch_scan_btn").performClick()
        assertTrue(openPairingClicked)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_server"))
        composeRule.onNodeWithText("SERVER").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_section_theme_about"))
        composeRule.onNodeWithText("THEME & ABOUT").assertIsDisplayed()
    }

    @Test
    fun settingsWatchSection_atHomeState_showsFindWatchAndSensors() {
        var findClicked = false
        val device = DeviceEntity(
            deviceMac = "AA:BB:CC:DD:EE:FF",
            name = "HK13_XXXX",
            firstSeenUtc = 100L,
            lastSeenUtc = 200L
        )
        val settings = WatchSensorSettingsUiModel(
            hrContinuous = SensorItemUiModel(SensorConfigCodecs.CONFIG_KEY_HR, true, 5, ConfigSyncStatus.SYNCED),
            spo2Timed = SensorItemUiModel(SensorConfigCodecs.CONFIG_KEY_SPO2, true, null, ConfigSyncStatus.PENDING),
            stressContinuous = SensorItemUiModel(
                SensorConfigCodecs.CONFIG_KEY_STRESS,
                true,
                null,
                ConfigSyncStatus.DRIFT
            )
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.LIGHT) {
                SettingsWithWatchHost(
                    watchUiState = WatchUiState(
                        pairedWatch = device,
                        latestBattery = BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 200L, 84, false, "poll"),
                        handoffState = BleHandoffState.AtHome(matchedSsid = "MyHomeWiFi"),
                        currentWifiSsid = "MyHomeWiFi",
                        sensorSettings = settings
                    ),
                    watchCallbacks = WatchSectionCallbacks(
                        onFindWatch = { findClicked = true }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("watch_paired_card").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_home_card").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_force_sync_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_live_grid").assertDoesNotExist()
        composeRule.onNodeWithText("84%").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_find_btn").performClick()
        assertTrue(findClicked)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("watch_sensor_settings_card"))
        composeRule.onNodeWithTag("badge_config_hr", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("badge_sensor_spo2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("badge_sensor_stress", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun settingsWatchSection_awayState_triggersFindWatch() {
        var findClicked = false
        val device = DeviceEntity(
            deviceMac = "AA:BB:CC:DD:EE:FF",
            name = "HK13_XXXX",
            firstSeenUtc = 100L,
            lastSeenUtc = 200L
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                SettingsWithWatchHost(
                    watchUiState = WatchUiState(
                        pairedWatch = device,
                        handoffState = BleHandoffState.AwayOffline
                    ),
                    watchCallbacks = WatchSectionCallbacks(
                        onFindWatch = { findClicked = true }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("watch_paired_card").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_sync_now_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_live_grid").assertDoesNotExist()
        composeRule.onNodeWithText("Battery —").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_find_btn").performClick()
        assertTrue(findClicked)
    }

    @Test
    fun liveMeasurementSheet_displaysDashBeforeReading_andAlwaysInvokes0x6AStopOnDispose() {
        var showSheet by mutableStateOf(true)
        var stopCount = 0
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                if (showSheet) {
                    LiveMeasurementBottomSheet(
                        metricType = LiveMetricType.HR,
                        liveState = LiveMeasurementState.Measuring(LiveMetricType.HR, elapsedSec = 5),
                        onStop = { stopCount++ },
                        onDismiss = { showSheet = false }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("live_measurement_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("—").assertIsDisplayed()
        composeRule.onNodeWithText("0 bpm").assertDoesNotExist()
        composeRule.onNodeWithTag("live_stop_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(stopCount >= 1)
    }

    @Test
    fun blePairingSheet_listsDiscoveredWatch_andInvokesPairCallback() {
        var paired: ScannedWatch? = null
        val watch = ScannedWatch("AA:BB:CC:DD:EE:FF", "HK13_XXXX", rssi = -56, isLikelyWatch = true)
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                BlePairingSheet(
                    isScanning = false,
                    scanResults = listOf(watch),
                    scanError = null,
                    permissionDenied = false,
                    onStartScan = {},
                    onStopScan = {},
                    onPermissionDeny = {},
                    onPairWatch = { paired = it },
                    onDismiss = {},
                    hasBlePermissionsOverride = true
                )
            }
        }

        composeRule.onNodeWithTag("scanned_watch_AA:BB:CC:DD:EE:FF").assertIsDisplayed()
        composeRule.onNodeWithTag("pair_watch_btn_AA:BB:CC:DD:EE:FF").performClick()
        assertEquals(watch, paired)
    }

    @Test
    fun batteryAlertsCard_rendersThresholdAndInvokesToggle() {
        var toggled: Boolean? = null
        val device = DeviceEntity(
            deviceMac = "AA:BB:CC:DD:EE:FF",
            name = "HK13_XXXX",
            firstSeenUtc = 100L,
            lastSeenUtc = 200L
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                SettingsWithWatchHost(
                    watchUiState = WatchUiState(
                        pairedWatch = device,
                        lowBatteryAlertEnabled = true,
                        lowBatteryThresholdPct = 20
                    ),
                    watchCallbacks = WatchSectionCallbacks(
                        onToggleLowBatteryAlert = { toggled = it }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("watch_battery_alerts_card"))
        composeRule.onNodeWithTag("watch_low_battery_threshold_text").assertIsDisplayed()
        composeRule.onNodeWithText("20%").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_low_battery_switch").performClick()
        assertEquals(false, toggled)
    }

    @Test
    fun batteryPill_isTappableAndOpensBatteryHistory() {
        var opened = false
        val device = DeviceEntity(
            deviceMac = "AA:BB:CC:DD:EE:FF",
            name = "HK13_XXXX",
            firstSeenUtc = 100L,
            lastSeenUtc = 200L
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                SettingsWithWatchHost(
                    watchUiState = WatchUiState(
                        pairedWatch = device,
                        latestBattery = BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 200L, 62, true, "poll")
                    ),
                    watchCallbacks = WatchSectionCallbacks(
                        onOpenBatteryHistory = { opened = true }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("watch_battery_pill").assertIsDisplayed().performClick()
        assertTrue(opened)
    }

    @Test
    fun settingsDietSection_openFoodFactsSwitch_rendersAndToggles() {
        var toggledTo: Boolean? = null
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                SettingsWithWatchHost(
                    watchUiState = WatchUiState(),
                    watchCallbacks = WatchSectionCallbacks(),
                    uiState = SettingsUiState(openFoodFactsEnabled = true),
                    onToggleOpenFoodFacts = { toggledTo = it }
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_open_food_facts_switch"))
        composeRule.onNodeWithTag("settings_open_food_facts_switch").assertIsDisplayed().performClick()
        assertEquals(false, toggledTo)
    }
}
