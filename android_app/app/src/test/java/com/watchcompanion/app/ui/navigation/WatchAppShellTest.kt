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
    fun floatingNavPill_switchesAcrossAllFiveTabs() {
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

        composeRule.onNodeWithTag("nav_tab_workout").performClick()
        composeRule.onNodeWithTag("screen_workout").assertIsDisplayed()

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
    fun topBar_omitsStatusPillAndRendersTitle() {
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
    }
}
