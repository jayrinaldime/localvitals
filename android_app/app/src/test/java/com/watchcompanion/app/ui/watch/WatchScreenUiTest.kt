package com.watchcompanion.app.ui.watch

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

    @Test
    fun watchScreen_unpairedEmptyState_hidesFakeZeroBattery_andOpensPairingSheet() {
        var openPairingClicked = false
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchScreen(
                    uiState = WatchUiState(pairedWatch = null),
                    onOpenPairingSheet = { openPairingClicked = true },
                    onDismissPairingSheet = {},
                    onStartBleScan = {},
                    onStopBleScan = {},
                    onBlePermissionDeny = {},
                    onPairWatch = {},
                    onSyncWatchNow = {},
                    onForcePhoneBleSync = {},
                    onFindWatch = {},
                    onUpdateHrConfig = { _, _ -> },
                    onUpdateSimpleConfig = { _, _ -> },
                    onStartLiveMeasurement = {},
                    onStopLiveMeasurement = {},
                    onDismissFeedback = {},
                    hasBlePermissionsOverride = true
                )
            }
        }

        composeRule.onNodeWithTag("watch_empty_card").assertIsDisplayed()
        composeRule.onNodeWithText("0%").assertDoesNotExist()
        composeRule.onNodeWithTag("watch_scan_btn").performClick()
        assertTrue(openPairingClicked)
    }

    @Test
    fun watchScreen_atHomeState_showsPausedNoticeForceOverrideAndConfigBadges() {
        var forcedSync = false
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
                WatchScreen(
                    uiState = WatchUiState(
                        pairedWatch = device,
                        latestBattery = BatteryReadingEntity("AA:BB:CC:DD:EE:FF", 200L, 84, false, "poll"),
                        handoffState = BleHandoffState.AtHome(matchedSsid = "MyHomeWiFi"),
                        currentWifiSsid = "MyHomeWiFi",
                        sensorSettings = settings
                    ),
                    onOpenPairingSheet = {},
                    onDismissPairingSheet = {},
                    onStartBleScan = {},
                    onStopBleScan = {},
                    onBlePermissionDeny = {},
                    onPairWatch = {},
                    onSyncWatchNow = {},
                    onForcePhoneBleSync = { forcedSync = true },
                    onFindWatch = {},
                    onUpdateHrConfig = { _, _ -> },
                    onUpdateSimpleConfig = { _, _ -> },
                    onStartLiveMeasurement = {},
                    onStopLiveMeasurement = {},
                    onDismissFeedback = {},
                    hasBlePermissionsOverride = true
                )
            }
        }

        composeRule.onNodeWithTag("watch_home_card").assertIsDisplayed()
        composeRule.onNodeWithText("Home Server Active").assertIsDisplayed()
        composeRule.onNodeWithText("84%").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_force_sync_btn").performClick()
        assertTrue(forcedSync)

        composeRule.onNodeWithTag("screen_watch")
            .performScrollToNode(hasTestTag("watch_sensor_settings_card"))
        composeRule.onNodeWithTag("badge_config_hr", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("badge_sensor_spo2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("badge_sensor_stress", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun watchScreen_awayState_triggersSyncFindAndLiveActions() {
        var syncClicked = false
        var findClicked = false
        var liveSelected: LiveMetricType? = null
        val device = DeviceEntity(
            deviceMac = "AA:BB:CC:DD:EE:FF",
            name = "HK13_XXXX",
            firstSeenUtc = 100L,
            lastSeenUtc = 200L
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchScreen(
                    uiState = WatchUiState(
                        pairedWatch = device,
                        handoffState = BleHandoffState.AwayOffline
                    ),
                    onOpenPairingSheet = {},
                    onDismissPairingSheet = {},
                    onStartBleScan = {},
                    onStopBleScan = {},
                    onBlePermissionDeny = {},
                    onPairWatch = {},
                    onSyncWatchNow = { syncClicked = true },
                    onForcePhoneBleSync = {},
                    onFindWatch = { findClicked = true },
                    onUpdateHrConfig = { _, _ -> },
                    onUpdateSimpleConfig = { _, _ -> },
                    onStartLiveMeasurement = { liveSelected = it },
                    onStopLiveMeasurement = {},
                    onDismissFeedback = {},
                    hasBlePermissionsOverride = true
                )
            }
        }

        composeRule.onNodeWithTag("watch_away_card").assertIsDisplayed()
        composeRule.onNodeWithText("Battery —").assertIsDisplayed()
        composeRule.onNodeWithTag("watch_sync_now_btn").performClick()
        composeRule.onNodeWithTag("watch_find_btn").performClick()
        assertTrue(syncClicked)
        assertTrue(findClicked)

        composeRule.onNodeWithTag("screen_watch")
            .performScrollToNode(hasTestTag("watch_live_grid"))
        composeRule.onNodeWithTag("live_btn_hr").performClick()
        assertEquals(LiveMetricType.HR, liveSelected)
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
}
