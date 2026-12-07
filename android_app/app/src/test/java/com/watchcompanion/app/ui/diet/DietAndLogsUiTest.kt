package com.watchcompanion.app.ui.diet

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.domain.AlertPolarity
import com.watchcompanion.app.domain.DietDayTotals
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.RankedFoodItem
import com.watchcompanion.app.ui.logs.BodyLogsUiState
import com.watchcompanion.app.ui.logs.DailyNotesUiState
import com.watchcompanion.app.ui.logs.DietTodayActions
import com.watchcompanion.app.ui.logs.LogsScreen
import com.watchcompanion.app.ui.logs.LogsSubTab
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
class DietAndLogsUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun logsThreeWayToggle_preservesNotesDraftWhenSwitchingTabs() {
        val today = LocalDate.of(2026, 12, 7)
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                LogsScreen(
                    notesState = DailyNotesUiState(
                        activeUserId = 1L,
                        selectedDate = today,
                        todayDate = today,
                        notesText = "Unsaved sleep draft",
                        hasUnsavedChanges = true
                    ),
                    bodyState = BodyLogsUiState(activeUserId = 1L, todayDate = today),
                    dietState = DietTodayUiState(activeUserId = 1L, selectedDate = today, todayDate = today),
                    initialSubTab = LogsSubTab.DIET,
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
                    onDeleteNote = {},
                    onSelectBodyFilter = {},
                    onSaveWeight = { _, _, _, _, _ -> null },
                    onDeleteWeight = {},
                    onSaveHeightMetric = { _, _, _, _ -> null },
                    onSaveHeightImperial = { _, _, _, _, _ -> null },
                    onDeleteHeight = {}
                )
            }
        }

        composeRule.onNodeWithTag("diet_today_list").assertIsDisplayed()
        composeRule.onNodeWithTag("logs_tab_daily_notes").performClick()
        composeRule.onNodeWithTag("notes_content").assertIsDisplayed()
        composeRule.onNodeWithTag("logs_tab_diet").performClick()
        composeRule.onNodeWithTag("diet_today_list").assertIsDisplayed()
    }

    @Test
    fun dietToday_waterAndCopyYesterdayCallbacksFire() {
        val today = LocalDate.of(2026, 12, 7)
        var waterClicked = false
        var copiedSlot: MealSlot? = null
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                LogsScreen(
                    notesState = DailyNotesUiState(activeUserId = 1L, selectedDate = today, todayDate = today),
                    bodyState = BodyLogsUiState(activeUserId = 1L, todayDate = today),
                    dietState = DietTodayUiState(
                        activeUserId = 1L,
                        selectedDate = today,
                        todayDate = today,
                        goal = NutritionGoalEntity(
                            userId = 1L,
                            clientUuid = "g-1",
                            goalType = GoalType.FAT_LOSS.wireValue,
                            targetKcal = 2000.0,
                            targetProteinG = 160.0,
                            createdUtc = 1L,
                            updatedUtc = 1L
                        ),
                        goalType = GoalType.FAT_LOSS,
                        alertPolarity = AlertPolarity.OVER_CUT,
                        totals = DietDayTotals(kcal = 2250.0, waterMl = 1000),
                        effectiveTargetKcal = 2000.0,
                        remainingKcal = -250.0,
                        yesterdayHasMealsBySlot = mapOf(MealSlot.BREAKFAST to true)
                    ),
                    dietActions = DietTodayActions(
                        onAddWater = { waterClicked = true },
                        onCopyYesterday = { copiedSlot = it }
                    ),
                    initialSubTab = LogsSubTab.DIET,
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
                    onDeleteNote = {},
                    onSelectBodyFilter = {},
                    onSaveWeight = { _, _, _, _, _ -> null },
                    onDeleteWeight = {},
                    onSaveHeightMetric = { _, _, _, _ -> null },
                    onSaveHeightImperial = { _, _, _, _, _ -> null },
                    onDeleteHeight = {}
                )
            }
        }

        composeRule.onNodeWithTag("diet_alert_label").assertIsDisplayed()
        composeRule.onNodeWithTag("diet_today_list").performScrollToNode(hasTestTag("btn_water_plus_250"))
        composeRule.onNodeWithTag("btn_water_plus_250").performClick()
        assertTrue(waterClicked)
        composeRule.onNodeWithTag("diet_today_list").performScrollToNode(hasTestTag("btn_copy_yesterday_breakfast"))
        composeRule.onNodeWithTag("btn_copy_yesterday_breakfast").performClick()
        assertEquals(MealSlot.BREAKFAST, copiedSlot)
    }

    @Test
    fun foodPickerScreen_rendersSmartItemAndMultiplier() {
        val food = FoodItemEntity(
            userId = 1L,
            clientUuid = "f-1",
            name = "Greek Yogurt",
            kcal = 150.0,
            proteinG = 15.0,
            createdUtc = 1L,
            updatedUtc = 1L
        )
        var addedFood: FoodItemEntity? = null
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                FoodPickerScreen(
                    uiState = FoodPickerUiState(
                        activeUserId = 1L,
                        rankedFoods = listOf(RankedFoodItem(food, 10.0, 2, null)),
                        selectedMultipliers = mapOf("f-1" to 2.0)
                    ),
                    onBackClick = {},
                    onSelectSlot = {},
                    onSelectTab = {},
                    onSearchQueryChange = {},
                    onToggleFavoritesOnly = {},
                    onSetMultiplier = { _, _ -> },
                    onSetCustomGrams = { _, _ -> },
                    onToggleFavorite = {},
                    onLogFoodItem = { addedFood = it },
                    onLogCombo = {},
                    onSaveCombo = { _, _, _, _ -> },
                    onDeleteCombo = {},
                    onAiInputTextChange = {},
                    onEstimateWithAi = {},
                    onLogManual = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Greek Yogurt").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_add_food_f-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("f-1", addedFood?.clientUuid)
    }
}
