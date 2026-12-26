package com.watchcompanion.app.ui.logs

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.domain.BmiCategory
import com.watchcompanion.app.domain.UnitSystem
import com.watchcompanion.app.domain.WeightTrendPoint
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LogsScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bodyScreen_rendersEmptyStateWithoutFabricatedZeros() {
        val today = LocalDate.of(2026, 12, 5)
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                BodyScreen(
                    bodyState = BodyLogsUiState(activeUserId = 1L, todayDate = today),
                    isRefreshing = false,
                    onRefresh = {},
                    onSelectBodyFilter = {},
                    onSaveWeight = { _, _, _, _, _ -> null },
                    onDeleteWeight = {},
                    onSaveHeightMetric = { _, _, _, _ -> null },
                    onSaveHeightImperial = { _, _, _, _, _ -> null },
                    onDeleteHeight = {}
                )
            }
        }

        composeRule.onNodeWithTag("screen_body").assertIsDisplayed()
        composeRule.onNodeWithTag("body_content").assertIsDisplayed()
        composeRule.onNodeWithTag("body_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("0.0 kg").assertDoesNotExist()
        composeRule.onNodeWithText("BMI 0").assertDoesNotExist()
    }

    @Test
    fun dailyNotesContent_dateStepperQualityAndSaveInvokeCallbacks() {
        val today = LocalDate.of(2026, 12, 5)
        var steppedBy = 0L
        var selectedQuality = 0
        var saved = false
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.LIGHT) {
                NotesScreen(
                    notesState = DailyNotesUiState(
                        activeUserId = 1L,
                        selectedDate = today,
                        todayDate = today,
                        hasPersistedNote = true,
                        persistedSyncState = SyncState.PENDING_PUSH
                    ),
                    isRefreshing = false,
                    onRefresh = {},
                    onStepNoteDate = { steppedBy = it },
                    onSelectNoteDate = {},
                    onSetBedtime = {},
                    onSetWakeTime = {},
                    onClearSleepTimes = {},
                    onToggleSleepQuality = { selectedQuality = it },
                    onSetHadNap = {},
                    onAddNapWindow = {},
                    onUpdateNapWindow = { _, _, _ -> },
                    onRemoveNapWindow = {},
                    onToggleTag = {},
                    onAddCustomTag = {},
                    onNotesTextChange = {},
                    onReloadRemoteNote = {},
                    onSaveNote = { saved = true },
                    onDeleteNote = {}
                )
            }
        }

        composeRule.onNodeWithTag("notes_prev_day").performClick()
        assertEquals(-1L, steppedBy)

        composeRule.onNodeWithTag("notes_quality_5").performClick()
        assertEquals(5, selectedQuality)

        composeRule.onNodeWithTag("notes_content")
            .performScrollToNode(hasTestTag("notes_sync_status"))
        composeRule.onNodeWithText("Saved locally · Pending push").assertIsDisplayed()

        composeRule.onNodeWithTag("notes_content")
            .performScrollToNode(hasTestTag("notes_save_btn"))
        composeRule.onNodeWithTag("notes_save_btn").performClick()
        assertTrue(saved)
    }

    @Test
    fun bodyLogsContent_rendersPopulatedMetricsAndPendingVsSyncedBadges() {
        val today = LocalDate.of(2026, 12, 5)
        val entries = listOf(
            BodyWeightEntity(
                clientUuid = "w-pending",
                userId = 1L,
                localDate = "2026-12-05",
                measuredTsUtc = 200L,
                weightKg = 72.4,
                bodyFatPct = 16.2,
                notes = "Morning fasted",
                createdUtc = 200L,
                updatedUtc = 200L,
                syncState = SyncState.PENDING_PUSH
            ),
            BodyWeightEntity(
                clientUuid = "w-synced",
                userId = 1L,
                localDate = "2026-12-01",
                measuredTsUtc = 100L,
                weightKg = 73.0,
                createdUtc = 100L,
                updatedUtc = 100L,
                syncState = SyncState.SYNCED
            )
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                BodyLogsContent(
                    uiState = BodyLogsUiState(
                        activeUserId = 1L,
                        unitSystem = UnitSystem.METRIC,
                        latestWeight = entries.first(),
                        effectiveHeightCm = 180.0,
                        bmi = 22.3,
                        bmiCategory = BmiCategory.NORMAL,
                        weightDelta30dKg = -0.6,
                        sparklinePoints = listOf(
                            WeightTrendPoint("2026-12-01", 73.0, 73.0, null),
                            WeightTrendPoint("2026-12-05", 72.4, 72.7, 16.2)
                        ),
                        weightLogs = entries,
                        todayDate = today
                    ),
                    onSelectFilter = {},
                    onSaveWeight = { _, _, _, _, _ -> null },
                    onDeleteWeight = {},
                    onSaveHeightMetric = { _, _, _, _ -> null },
                    onSaveHeightImperial = { _, _, _, _, _ -> null },
                    onDeleteHeight = {}
                )
            }
        }

        composeRule.onNodeWithTag("body_latest_weight").assertIsDisplayed()
        composeRule.onNodeWithTag("body_bmi_readout").assertIsDisplayed()
        composeRule.onNodeWithTag("body_weight_sparkline").assertIsDisplayed()
        composeRule.onNodeWithTag("body_content")
            .performScrollToNode(hasTestTag("body_entry_w-pending"))
        composeRule.onNodeWithTag("badge_pending_w-pending", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("body_content")
            .performScrollToNode(hasTestTag("body_entry_w-synced"))
        composeRule.onNodeWithTag("badge_synced_w-synced", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun weightEntrySheet_displaysValidationErrorForInvalidInput() {
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                WeightEntrySheet(
                    unitSystem = UnitSystem.METRIC,
                    defaultDate = LocalDate.of(2026, 12, 5),
                    editingEntry = null,
                    onSave = { _, _, weight, _, _ ->
                        if (weight == null || weight <= 0.0) BodyValidationError.INVALID_WEIGHT else null
                    },
                    onDelete = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("weight_input_field").performTextInput("0")
        composeRule.onNodeWithTag("body_sheet_save_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("body_sheet_error").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun dailyNotesContent_displaysLiveSleepDurationAndWatchDiff() {
        val today = LocalDate.of(2026, 12, 5)
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                NotesScreen(
                    notesState = DailyNotesUiState(
                        activeUserId = 1L,
                        selectedDate = today,
                        todayDate = today,
                        actualSleepStart = "23:00",
                        actualSleepEnd = "07:30",
                        watchSleepStart = "23:00",
                        watchSleepEnd = "06:00",
                        watchSleepTotalMin = 420
                    ),
                    isRefreshing = false,
                    onRefresh = {},
                    onStepNoteDate = {},
                    onSelectNoteDate = {},
                    onSetBedtime = {},
                    onSetWakeTime = {},
                    onClearSleepTimes = {},
                    onToggleSleepQuality = {},
                    onSetHadNap = {},
                    onAddNapWindow = {},
                    onUpdateNapWindow = { _, _, _ -> },
                    onRemoveNapWindow = {},
                    onToggleTag = {},
                    onAddCustomTag = {},
                    onNotesTextChange = {},
                    onReloadRemoteNote = {},
                    onSaveNote = {},
                    onDeleteNote = {}
                )
            }
        }

        composeRule.onNodeWithTag("notes_sleep_duration").assertIsDisplayed()
        composeRule.onNodeWithText("8h 30m").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_watch_sleep_summary").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_watch_sleep_diff").assertIsDisplayed()
    }
}
