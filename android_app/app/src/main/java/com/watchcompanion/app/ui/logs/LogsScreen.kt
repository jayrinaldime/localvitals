@file:Suppress("MatchingDeclarationName")

package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.components.WatchDateHeader
import com.watchcompanion.app.ui.diet.DietTodayContent
import com.watchcompanion.app.ui.diet.DietTodayUiState
import com.watchcompanion.app.ui.diet.FoodPickerTab
import com.watchcompanion.app.ui.diet.ScannerMode
import java.time.LocalDate

enum class LogsSubTab {
    DIET,
    DAILY_NOTES,
    BODY
}

data class DietTodayActions(
    val onStepDate: (Long) -> Unit = {},
    val onSelectDate: (LocalDate) -> Unit = {},
    val onToggleEatback: () -> Unit = {},
    val onAddWater: () -> Unit = {},
    val onCopyYesterday: (MealSlot) -> Unit = {},
    val onOpenFoodPicker: (MealSlot, FoodPickerTab) -> Unit = { _, _ -> },
    val onOpenScanner: (MealSlot, ScannerMode) -> Unit = { _, _ -> },
    val onUpdateMealEntry: (clientUuid: String, quantityMult: Double, slot: MealSlot) -> Unit = { _, _, _ -> },
    val onDeleteMealEntry: (clientUuid: String) -> Unit = {},
    val onSaveMealAsCombo: (MealSlot, String) -> Unit = { _, _ -> },
    val onSaveNutritionGoal: (
        goalType: GoalType,
        targetRateKgPerWeek: Double,
        targetBodyFatPct: Double?,
        targetKcal: Double,
        targetProteinG: Double,
        targetCarbsG: Double?,
        targetFatG: Double?,
        workoutEatbackPct: Int,
        waterGoalMl: Int,
        autoTagAlcohol: Boolean
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    notesState: DailyNotesUiState,
    bodyState: BodyLogsUiState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onStepNoteDate: (Long) -> Unit,
    onSelectNoteDate: (LocalDate) -> Unit,
    onSetBedtime: (String?) -> Unit,
    onSetWakeTime: (String?) -> Unit,
    onClearSleepTimes: () -> Unit,
    onToggleSleepQuality: (Int) -> Unit,
    onSetHadNap: (Boolean) -> Unit,
    onAddNapWindow: () -> Unit,
    onUpdateNapWindow: (Int, String, String) -> Unit,
    onRemoveNapWindow: (Int) -> Unit,
    onToggleTag: (String) -> Unit,
    onAddCustomTag: (String) -> Unit,
    onNotesTextChange: (String) -> Unit,
    onReloadRemoteNote: () -> Unit,
    onSaveNote: () -> Unit,
    onDeleteNote: () -> Unit,
    onSelectBodyFilter: (BodyHistoryFilter) -> Unit,
    onSaveWeight: (
        existingClientUuid: String?,
        localDate: String,
        weightInputInUnit: Double?,
        bodyFatPct: Double?,
        notes: String
    ) -> BodyValidationError?,
    onDeleteWeight: (String) -> Unit,
    onSaveHeightMetric: (
        existingClientUuid: String?,
        localDate: String,
        heightCmInput: Double?,
        notes: String
    ) -> BodyValidationError?,
    onSaveHeightImperial: (
        existingClientUuid: String?,
        localDate: String,
        feet: Int?,
        inches: Double?,
        notes: String
    ) -> BodyValidationError?,
    onDeleteHeight: (String) -> Unit,
    modifier: Modifier = Modifier,
    dietState: DietTodayUiState = DietTodayUiState(),
    dietActions: DietTodayActions = DietTodayActions(),
    initialSubTab: LogsSubTab = LogsSubTab.DAILY_NOTES,
    requestedSubTab: LogsSubTab? = null,
    onConsumeRequestedSubTab: () -> Unit = {}
) {
    var activeSubTab by rememberSaveable { mutableStateOf(initialSubTab) }
    val latestConsume by rememberUpdatedState(onConsumeRequestedSubTab)
    LaunchedEffect(requestedSubTab) {
        if (requestedSubTab != null) {
            activeSubTab = requestedSubTab
            latestConsume()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_logs")
    ) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            SegmentedButton(
                selected = activeSubTab == LogsSubTab.DIET,
                onClick = { activeSubTab = LogsSubTab.DIET },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                modifier = Modifier.testTag("logs_tab_diet")
            ) {
                Text(text = stringResource(R.string.logs_segment_diet))
            }
            SegmentedButton(
                selected = activeSubTab == LogsSubTab.DAILY_NOTES,
                onClick = { activeSubTab = LogsSubTab.DAILY_NOTES },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                modifier = Modifier.testTag("logs_tab_daily_notes")
            ) {
                Text(text = stringResource(R.string.logs_segment_notes))
            }
            SegmentedButton(
                selected = activeSubTab == LogsSubTab.BODY,
                onClick = { activeSubTab = LogsSubTab.BODY },
                shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                modifier = Modifier.testTag("logs_tab_body")
            ) {
                Text(text = stringResource(R.string.logs_segment_body))
            }
        }

        if (activeSubTab == LogsSubTab.DIET || activeSubTab == LogsSubTab.DAILY_NOTES) {
            val isDiet = activeSubTab == LogsSubTab.DIET
            WatchDateHeader(
                selectedDate = if (isDiet) dietState.selectedDate else notesState.selectedDate,
                todayDate = if (isDiet) dietState.todayDate else notesState.todayDate,
                onStepDate = { delta ->
                    onStepNoteDate(delta)
                    dietActions.onStepDate(delta)
                },
                onSelectDate = { date ->
                    onSelectNoteDate(date)
                    dietActions.onSelectDate(date)
                },
                allowFutureDates = true,
                prevButtonTag = if (isDiet) "diet_prev_day" else "notes_prev_day",
                labelTag = if (isDiet) "diet_date_label" else "notes_date_label",
                nextButtonTag = if (isDiet) "diet_next_day" else "notes_next_day",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (activeSubTab) {
                LogsSubTab.DIET -> DietTodayContent(
                    uiState = dietState,
                    onToggleEatback = dietActions.onToggleEatback,
                    onAddWater = dietActions.onAddWater,
                    onCopyYesterday = dietActions.onCopyYesterday,
                    onOpenFoodPicker = dietActions.onOpenFoodPicker,
                    onOpenScanner = dietActions.onOpenScanner,
                    onUpdateMealEntry = dietActions.onUpdateMealEntry,
                    onDeleteMealEntry = dietActions.onDeleteMealEntry,
                    onSaveMealAsCombo = dietActions.onSaveMealAsCombo,
                    onSaveNutritionGoal = dietActions.onSaveNutritionGoal
                )

                LogsSubTab.DAILY_NOTES -> DailyNotesContent(
                    uiState = notesState,
                    onSetBedtime = onSetBedtime,
                    onSetWakeTime = onSetWakeTime,
                    onClearSleepTimes = onClearSleepTimes,
                    onToggleSleepQuality = onToggleSleepQuality,
                    onSetHadNap = onSetHadNap,
                    onAddNapWindow = onAddNapWindow,
                    onUpdateNapWindow = onUpdateNapWindow,
                    onRemoveNapWindow = onRemoveNapWindow,
                    onToggleTag = onToggleTag,
                    onAddCustomTag = onAddCustomTag,
                    onNotesTextChange = onNotesTextChange,
                    onReloadRemote = onReloadRemoteNote,
                    onSaveNote = onSaveNote,
                    onDeleteNote = onDeleteNote
                )

                LogsSubTab.BODY -> BodyLogsContent(
                    uiState = bodyState,
                    onSelectFilter = onSelectBodyFilter,
                    onSaveWeight = onSaveWeight,
                    onDeleteWeight = onDeleteWeight,
                    onSaveHeightMetric = onSaveHeightMetric,
                    onSaveHeightImperial = onSaveHeightImperial,
                    onDeleteHeight = onDeleteHeight
                )
            }
        }
    }
}
