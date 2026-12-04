package com.watchcompanion.app.ui.onboarding

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.watchcompanion.app.data.remote.ConnectionTestResult
import com.watchcompanion.app.data.remote.dto.UserProfileDto
import com.watchcompanion.app.data.remote.dto.VersionResponseDto
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnboardingScreensUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun welcomeScreen_rendersCtasAndInvokesConnectCallback() {
        var connectClicked = false
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WelcomeScreen(
                    onConnectServerClick = { connectClicked = true },
                    onStartOfflineClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("welcome_connect_server_btn").assertIsDisplayed().performClick()
        assertTrue(connectClicked)
    }

    @Test
    fun serverSetupScreen_enablesContinueWhenConnectionSucceeds() {
        val successState = OnboardingUiState(
            localServerUrl = "http://192.0.2.10:8765",
            connectionTestResult = ConnectionTestResult.Success(
                baseUrl = "http://192.0.2.10:8765",
                isLan = true,
                version = VersionResponseDto("v2", 1000L),
                profiles = listOf(UserProfileDto(userId = 1L, slug = "alex", displayName = "Alex"))
            )
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.LIGHT) {
                ServerSetupScreen(
                    uiState = successState,
                    onLocalUrlChange = {},
                    onRemoteUrlChange = {},
                    onApiTokenChange = {},
                    onTestConnection = {},
                    onContinueClick = {},
                    onBackClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("connection_test_result_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("server_continue_btn").assertIsEnabled()
    }

    @Test
    fun serverSetupScreen_blocksContinueOnAuthError() {
        val errorState = OnboardingUiState(
            localServerUrl = "http://192.0.2.10:8765",
            connectionTestResult = ConnectionTestResult.AuthError(401, "Invalid API token")
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                ServerSetupScreen(
                    uiState = errorState,
                    onLocalUrlChange = {},
                    onRemoteUrlChange = {},
                    onApiTokenChange = {},
                    onTestConnection = {},
                    onContinueClick = {},
                    onBackClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("connection_test_result_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("server_continue_btn").assertIsNotEnabled()
    }
}
