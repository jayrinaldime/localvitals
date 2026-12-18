@file:Suppress("MatchingDeclarationName")

package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.components.WatchDateHeader
import com.watchcompanion.app.ui.diet.DietTodayContent
import com.watchcompanion.app.ui.diet.DietTodayUiState
import com.watchcompanion.app.ui.diet.FoodPickerTab
import com.watchcompanion.app.ui.diet.ScannerMode
import java.io.File
import java.time.LocalDate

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
    val onUpdatePendingGroupSlot: (String, MealSlot) -> Unit = { _, _ -> },
    val onUpdatePendingGroupTime: (String, Int, Int) -> Unit = { _, _, _ -> },
    val onDiscardMealPhoto: (String) -> Unit = {},
    val photoFileFor: (String) -> File? = { null },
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
fun DietScreen(
    dietState: DietTodayUiState,
    dietActions: DietTodayActions,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    onStepOtherDate: (Long) -> Unit = {},
    onSelectOtherDate: (LocalDate) -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_diet")
    ) {
        WatchDateHeader(
            selectedDate = dietState.selectedDate,
            todayDate = dietState.todayDate,
            onStepDate = { delta ->
                dietActions.onStepDate(delta)
                onStepOtherDate(delta)
            },
            onSelectDate = { date ->
                dietActions.onSelectDate(date)
                onSelectOtherDate(date)
            },
            allowFutureDates = true,
            prevButtonTag = "diet_prev_day",
            labelTag = "diet_date_label",
            nextButtonTag = "diet_next_day",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            DietTodayContent(
                uiState = dietState,
                onToggleEatback = dietActions.onToggleEatback,
                onAddWater = dietActions.onAddWater,
                onCopyYesterday = dietActions.onCopyYesterday,
                onOpenFoodPicker = dietActions.onOpenFoodPicker,
                onOpenScanner = dietActions.onOpenScanner,
                onUpdateMealEntry = dietActions.onUpdateMealEntry,
                onDeleteMealEntry = dietActions.onDeleteMealEntry,
                onSaveMealAsCombo = dietActions.onSaveMealAsCombo,
                onSaveNutritionGoal = dietActions.onSaveNutritionGoal,
                onUpdatePendingGroupSlot = dietActions.onUpdatePendingGroupSlot,
                onUpdatePendingGroupTime = dietActions.onUpdatePendingGroupTime,
                onDiscardMealPhoto = dietActions.onDiscardMealPhoto,
                photoFileFor = dietActions.photoFileFor
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    notesState: DailyNotesUiState,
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
    modifier: Modifier = Modifier,
    onStepOtherDate: (Long) -> Unit = {},
    onSelectOtherDate: (LocalDate) -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_notes")
    ) {
        WatchDateHeader(
            selectedDate = notesState.selectedDate,
            todayDate = notesState.todayDate,
            onStepDate = { delta ->
                onStepNoteDate(delta)
                onStepOtherDate(delta)
            },
            onSelectDate = { date ->
                onSelectNoteDate(date)
                onSelectOtherDate(date)
            },
            allowFutureDates = true,
            prevButtonTag = "notes_prev_day",
            labelTag = "notes_date_label",
            nextButtonTag = "notes_next_day",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            DailyNotesContent(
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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyScreen(
    bodyState: BodyLogsUiState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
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
    onUpdateScaleNotes: (String, String) -> Unit = { _, _ -> },
    onOpenTapeCapture: (String?) -> Unit = {},
    onDeleteTapeSession: (String) -> Unit = {}
) {
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_body")
    ) {
        BodyLogsContent(
            uiState = bodyState,
            onSelectFilter = onSelectBodyFilter,
            onSaveWeight = onSaveWeight,
            onDeleteWeight = onDeleteWeight,
            onSaveHeightMetric = onSaveHeightMetric,
            onSaveHeightImperial = onSaveHeightImperial,
            onDeleteHeight = onDeleteHeight,
            onUpdateScaleNotes = onUpdateScaleNotes,
            onOpenTapeCapture = onOpenTapeCapture,
            onDeleteTapeSession = onDeleteTapeSession
        )
    }
}
