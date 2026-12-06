package com.watchcompanion.app.ui.today

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.watchcompanion.app.domain.DaySummary
import com.watchcompanion.app.domain.EnergyPoint
import com.watchcompanion.app.domain.RecoveryLabel
import com.watchcompanion.app.domain.SleepSummary
import com.watchcompanion.app.domain.StressZone
import com.watchcompanion.app.ui.detail.MetricType
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp")
class TodayScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val date = LocalDate.of(2026, 12, 5)

    private fun show(state: TodayUiState, actions: TodayActions = TodayActions()) {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) { TodayScreen(uiState = state, actions = actions) }
        }
    }

    @Test
    fun emptyState_showsGettingStartedAndNeverFabricatesZeros() {
        show(TodayUiState(loaded = true, profileName = "Alex", selectedDate = date))
        composeRule.onNodeWithTag("today_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("Ready when you are, Alex").assertIsDisplayed()
        composeRule.onNodeWithText("Pair a Watch (Optional)").assertIsDisplayed()
        composeRule.onNodeWithText("Connect Home Server").assertIsDisplayed()
        composeRule.onNodeWithText("0 bpm").assertDoesNotExist()
        composeRule.onNodeWithText("0%").assertDoesNotExist()
        composeRule.onNodeWithTag("today_energy").assertDoesNotExist()
    }

    @Test
    fun populatedState_showsKpisAndMissingMetricsRenderDash() {
        val state = TodayUiState(
            loaded = true,
            isEmpty = false,
            profileName = "Alex",
            selectedDate = date,
            summary = DaySummary(
                energyCurrent = 72, energyPeak = 88, recovery = RecoveryLabel.STEADY,
                energySeries = listOf(EnergyPoint(0, 40), EnergyPoint(100, 72)),
                sleep = SleepSummary(450, 80, 90, 250, 30, "23:30", "07:00", true, 4),
                restingHr = 56, steps = 6420, stepsGoalPct = 64, hrv = 48, stress = 25, stressZone = StressZone.RELAXED
            )
        )
        show(state)
        composeRule.onNodeWithTag("today_energy").assertIsDisplayed()
        composeRule.onNodeWithText("72").assertIsDisplayed()
        composeRule.onNodeWithText("Peak 88").assertIsDisplayed()
        composeRule.onNodeWithTag("sleep_ground_truth_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("★4").assertIsDisplayed()
        composeRule.onNodeWithText("7h 30m").assertIsDisplayed()
        composeRule.onNodeWithTag("today_sleep").assertIsDisplayed()
        composeRule.onNodeWithText("56").assertIsDisplayed()
        // SpO2 missing → "—" placeholder rather than 0
        composeRule.onNodeWithTag("vital_spo2").assertIsDisplayed()
        composeRule.onNodeWithText("0%").assertDoesNotExist()
    }

    @Test
    fun wearableSleepWithoutNote_hasNoGroundTruthBadge() {
        show(
            TodayUiState(
                loaded = true,
                isEmpty = false,
                selectedDate = date,
                summary = DaySummary(sleep = SleepSummary(400, 80, 90, 200, 30, null, null, false, null))
            )
        )
        composeRule.onNodeWithTag("sleep_ground_truth_badge", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun offlineStrip_andKpiTapNavigation() {
        var opened: Pair<MetricType, String>? = null
        show(
            TodayUiState(
                loaded = true,
                isEmpty = false,
                selectedDate = date,
                showOfflineStrip = true,
                pendingChanges = 2,
                summary = DaySummary(restingHr = 56)
            ),
            TodayActions(onOpenMetric = { m, d -> opened = m to d })
        )
        composeRule.onNodeWithTag("today_offline_strip").assertIsDisplayed()
        composeRule.onNodeWithText("✈ Offline · 2 local changes queued").assertIsDisplayed()
        composeRule.onNodeWithTag("vital_hr").performClick()
        assertEquals(MetricType.HEART_RATE to "2026-12-05", opened)
    }

    @Test
    fun dateStepper_nextDisabledOnToday_prevInvokesCallback() {
        var delta = 0L
        show(
            TodayUiState(loaded = true, selectedDate = date, todayDate = date, isToday = true),
            TodayActions(onStepDate = { delta = it })
        )
        composeRule.onNodeWithTag("date_prev").performClick()
        assertEquals(-1L, delta)
        composeRule.onNodeWithTag("date_next").assertIsNotEnabled()
        composeRule.onNodeWithTag("date_label", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun vitalsGrid_allFourCardsHaveUniformWidthAndHeight() {
        val state = TodayUiState(
            loaded = true,
            isEmpty = false,
            profileName = "Alex",
            selectedDate = date,
            todayDate = date,
            summary = DaySummary(
                restingHr = 56,
                steps = 6420,
                stepsGoalPct = 64,
                spo2Avg = null,
                hrv = 48,
                stressZone = StressZone.RELAXED
            )
        )
        show(state)
        val hrBounds = composeRule.onNodeWithTag("vital_hr").getUnclippedBoundsInRoot()
        val stepsBounds = composeRule.onNodeWithTag("vital_steps").getUnclippedBoundsInRoot()
        val spo2Bounds = composeRule.onNodeWithTag("vital_spo2").getUnclippedBoundsInRoot()
        val hrvBounds = composeRule.onNodeWithTag("vital_hrv_stress").getUnclippedBoundsInRoot()

        assertEquals(hrBounds.width.value, stepsBounds.width.value, 1f)
        assertEquals(spo2Bounds.width.value, hrvBounds.width.value, 1f)
        assertEquals(hrBounds.height.value, stepsBounds.height.value, 1f)
        assertEquals(spo2Bounds.height.value, hrvBounds.height.value, 1f)
        assertEquals(hrBounds.height.value, spo2Bounds.height.value, 1f)
    }
}
