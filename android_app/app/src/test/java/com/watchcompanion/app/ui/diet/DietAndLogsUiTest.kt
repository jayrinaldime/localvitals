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
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.NutritionGoalEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.domain.AlertPolarity
import com.watchcompanion.app.domain.DietDayTotals
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.RankedFoodItem
import com.watchcompanion.app.ui.logs.DietScreen
import com.watchcompanion.app.ui.logs.DietTodayActions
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
    fun dietScreen_displaysDateStepperAndTodayList() {
        val today = LocalDate.of(2026, 12, 7)
        var steppedBy = 0L
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                DietScreen(
                    dietState = DietTodayUiState(activeUserId = 1L, selectedDate = today, todayDate = today),
                    dietActions = DietTodayActions(
                        onStepDate = { steppedBy = it }
                    ),
                    isRefreshing = false,
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("screen_diet").assertIsDisplayed()
        composeRule.onNodeWithTag("diet_today_list").assertIsDisplayed()
        composeRule.onNodeWithTag("diet_prev_day").performClick()
        assertEquals(-1L, steppedBy)
    }

    @Test
    fun dietToday_waterAndCopyYesterdayCallbacksFire() {
        val today = LocalDate.of(2026, 12, 7)
        var waterClicked = false
        var copiedSlot: MealSlot? = null
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                DietScreen(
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
                    isRefreshing = false,
                    onRefresh = {}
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
                    onLogManual = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> }
                )
            }
        }

        composeRule.onNodeWithText("Greek Yogurt").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_add_food_f-1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("f-1", addedFood?.clientUuid)
    }

    @Test
    fun dietToday_quickActionsOnlyShowSnapScanAndOneTap() {
        val today = LocalDate.of(2026, 12, 8)
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                DietScreen(
                    dietState = DietTodayUiState(activeUserId = 1L, selectedDate = today, todayDate = today),
                    dietActions = DietTodayActions(),
                    isRefreshing = false,
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("diet_today_list").performScrollToNode(hasTestTag("chip_quick_snap_scan"))
        composeRule.onNodeWithTag("chip_quick_snap_scan").assertIsDisplayed()
        composeRule.onNodeWithTag("chip_quick_one_tap").assertIsDisplayed()
        composeRule.onNodeWithTag("chip_quick_ai_text").assertDoesNotExist()
    }

    @Test
    fun dietToday_rendersPendingMealInSlotAndOpensDetailSheet() {
        val today = LocalDate.of(2026, 12, 8)
        val photo = PendingMealPhotoEntity(
            userId = 1L,
            clientUuid = "photo-1",
            mealGroupUuid = "grp-1",
            localDate = "2026-12-08",
            capturedTsUtc = 1_765_000_000L,
            mealType = "lunch",
            latitude = 35.6812,
            longitude = 139.7671,
            hasImage = true,
            createdUtc = 1_765_000_000L,
            updatedUtc = 1_765_000_000L
        )
        val group = PendingMealGroup(
            mealGroupUuid = "grp-1",
            mealSlot = MealSlot.LUNCH,
            capturedTsUtc = 1_765_000_000L,
            photos = listOf(photo),
            latitude = 35.6812,
            longitude = 139.7671
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                DietScreen(
                    dietState = DietTodayUiState(
                        activeUserId = 1L,
                        selectedDate = today,
                        todayDate = today,
                        pendingGroupsBySlot = mapOf(MealSlot.LUNCH to listOf(group))
                    ),
                    dietActions = DietTodayActions(),
                    isRefreshing = false,
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("diet_today_list").performScrollToNode(hasTestTag("pending_meal_row_grp-1"))
        composeRule.onNodeWithTag("pending_meal_row_grp-1").assertIsDisplayed()
        composeRule.onNodeWithTag("pending_meal_row_grp-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet_pending_meal_detail").assertIsDisplayed()
        composeRule.onNodeWithTag("pending_meal_maps_btn").assertExists()
    }

    @Test
    fun loggedMealDetailSheet_displaysPhotosAndFiresDiscard() {
        var discardedUuid: String? = null
        val entry = MealEntryEntity(
            userId = 1L,
            clientUuid = "meal-1",
            localDate = "2026-12-08",
            loggedTsUtc = 1_765_000_000L,
            mealType = "lunch",
            name = "Salmon Bento",
            kcal = 680.0,
            proteinG = 42.0,
            carbsG = 70.0,
            fatG = 22.0,
            source = "vision_ai",
            createdUtc = 1_765_000_000L,
            updatedUtc = 1_765_000_000L
        )
        val photo = PendingMealPhotoEntity(
            userId = 1L,
            clientUuid = "photo-1",
            mealGroupUuid = "grp-1",
            localDate = "2026-12-08",
            capturedTsUtc = 1_765_000_000L,
            mealType = "lunch",
            status = "logged",
            mealEntryClientUuid = "meal-1",
            hasImage = true,
            createdUtc = 1_765_000_000L,
            updatedUtc = 1_765_000_000L
        )
        composeRule.setContent {
            WatchTheme(themeMode = ThemeMode.DARK) {
                LoggedMealDetailSheet(
                    entry = entry,
                    photos = listOf(photo),
                    photoFileProvider = { null },
                    onDiscardPhoto = { discardedUuid = it },
                    onUpdate = { _, _ -> },
                    onDelete = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("sheet_logged_meal_detail").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_discard_photo_photo-1").performClick()
        assertEquals("photo-1", discardedUuid)
    }
}
