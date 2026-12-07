package com.watchcompanion.app.ui.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WatchAppShellTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun floatingNavPill_switchesAcrossDailyTabsOnly() {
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
        composeRule.onNodeWithTag("nav_tab_watch").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_tab_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_tab_logs").assertDoesNotExist()

        composeRule.onNodeWithTag("nav_tab_workout").performClick()
        composeRule.onNodeWithTag("screen_workout").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_diet").performClick()
        composeRule.onNodeWithTag("screen_diet").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_notes").performClick()
        composeRule.onNodeWithTag("screen_notes").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_body").performClick()
        composeRule.onNodeWithTag("screen_body").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_today").performClick()
        composeRule.onNodeWithTag("screen_today").assertIsDisplayed()
    }

    @Test
    fun topBar_profileAvatarOpensFullScreenSettingsAndBackReturns() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchAppShell(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    profileInitials = "AL",
                    enableBackdropBlur = false
                )
            }
        }

        composeRule.onNodeWithTag("top_bar_title").assertIsDisplayed().assertTextEquals("Today")
        composeRule.onNodeWithText("AL").assertIsDisplayed()
        composeRule.onNodeWithTag("status_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("floating_nav_pill").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_notes").performClick()
        composeRule.onNodeWithTag("screen_notes").assertIsDisplayed()

        composeRule.onNodeWithTag("top_bar_profile_avatar").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_top_bar_title").assertIsDisplayed().assertTextEquals("Settings")
        composeRule.onNodeWithTag("floating_nav_pill").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_back_btn").performClick()
        composeRule.onNodeWithTag("screen_notes").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_nav_pill").assertIsDisplayed()
    }

    @Test
    fun requestedTab_settingsAndLegacyWatch_openFullScreenSettings() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WatchAppShell(
                    themeMode = ThemeMode.DARK,
                    onThemeModeChange = {},
                    enableBackdropBlur = false,
                    requestedTab = "watch"
                )
            }
        }

        composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_nav_pill").assertDoesNotExist()
    }
}
