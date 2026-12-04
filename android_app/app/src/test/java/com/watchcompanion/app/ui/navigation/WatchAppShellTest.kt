package com.watchcompanion.app.ui.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.watchcompanion.app.ui.components.SyncStatusDetails
import com.watchcompanion.app.ui.components.SyncStatusState
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WatchAppShellTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun floatingNavPill_switchesAcrossAllFourTabs() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchAppShell(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    enableBackdropBlur = false
                )
            }
        }

        composeRule.onNodeWithTag("screen_today").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_logs").performClick()
        composeRule.onNodeWithTag("screen_logs").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_watch").performClick()
        composeRule.onNodeWithTag("screen_watch").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_settings").performClick()
        composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_today").performClick()
        composeRule.onNodeWithTag("screen_today").assertIsDisplayed()
    }

    @Test
    fun statusPill_rendersHomeSyncedState_andOpensBottomSheet() {
        var syncTriggered = false
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchAppShell(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    syncStatusDetails = SyncStatusDetails(
                        statusState = SyncStatusState.Home("2m ago"),
                        connectionModeLabel = "Home Wi-Fi (LAN)",
                        lastWatchSyncLabel = "4m ago",
                        lastServerSyncLabel = "2m ago",
                        pendingCount = 0
                    ),
                    onSyncNowClick = { syncTriggered = true },
                    enableBackdropBlur = false
                )
            }
        }

        composeRule.onNodeWithText("Home · Synced 2m ago").assertIsDisplayed()
        composeRule.onNodeWithTag("status_pill").performClick()
        composeRule.onNodeWithTag("sync_status_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Home Wi-Fi (LAN)").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_now_button").performClick()
        assertTrue(syncTriggered)
    }

    @Test
    fun statusPill_rendersAwayVpnState() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.LIGHT) {
                WatchAppShell(
                    themeMode = ThemeMode.LIGHT,
                    onThemeModeChange = {},
                    syncStatusDetails = SyncStatusDetails(
                        statusState = SyncStatusState.AwayVpn()
                    ),
                    enableBackdropBlur = false
                )
            }
        }

        composeRule.onNodeWithText("Away · VPN Synced").assertIsDisplayed()
    }

    @Test
    fun statusPill_rendersOfflinePendingState() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchAppShell(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    syncStatusDetails = SyncStatusDetails(
                        statusState = SyncStatusState.Offline(pendingCount = 3),
                        pendingCount = 3
                    ),
                    enableBackdropBlur = false
                )
            }
        }

        composeRule.onNodeWithText("Offline · 3 pending").assertIsDisplayed()
    }

    @Test
    fun statusPill_rendersLocalOnlyState() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchAppShell(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    syncStatusDetails = SyncStatusDetails(
                        statusState = SyncStatusState.LocalOnly
                    ),
                    enableBackdropBlur = false
                )
            }
        }

        composeRule.onNodeWithText("Local Only").assertIsDisplayed()
    }
}
