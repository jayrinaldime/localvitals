package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.domain.DailyNoteCodec
import com.watchcompanion.app.domain.NapWindow
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BottomNavClearance = 104.dp
private const val IME_SETTLE_DELAY_MS = 250L

@Composable
fun DailyNotesContent(
    uiState: DailyNotesUiState,
    onStepDate: (Long) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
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
    onReloadRemote: () -> Unit,
    onSaveNote: () -> Unit,
    onDeleteNote: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var timePickerTarget by remember { mutableStateOf<TimePickerTarget?>(null) }
    var showCustomTagDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val dateLabel = formatStepperDateLabel(uiState.selectedDate, uiState.todayDate)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .testTag("notes_content"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = BottomNavClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            DateStepperBar(
                dateLabel = dateLabel,
                onPreviousDay = { onStepDate(-1L) },
                onNextDay = { onStepDate(1L) },
                onOpenPicker = { showDatePicker = true }
            )
        }

        item {
            SleepGroundTruthCard(
                uiState = uiState,
                onPickBedtime = { timePickerTarget = TimePickerTarget.Bedtime },
                onPickWakeTime = { timePickerTarget = TimePickerTarget.WakeTime },
                onClearSleepTimes = onClearSleepTimes,
                onToggleSleepQuality = onToggleSleepQuality,
                onSetHadNap = onSetHadNap,
                onAddNapWindow = onAddNapWindow,
                onPickNapStart = { idx -> timePickerTarget = TimePickerTarget.NapStart(idx) },
                onPickNapEnd = { idx -> timePickerTarget = TimePickerTarget.NapEnd(idx) },
                onRemoveNapWindow = onRemoveNapWindow
            )
        }

        item {
            TagsAndNotesCard(
                uiState = uiState,
                onToggleTag = onToggleTag,
                onOpenCustomTag = { showCustomTagDialog = true },
                onNotesTextChange = onNotesTextChange,
                onReloadRemote = onReloadRemote,
                onSaveNote = onSaveNote,
                onRequestDelete = { showDeleteDialog = true }
            )
        }
    }

    DailyNotesModalDialogs(
        uiState = uiState,
        dateLabel = dateLabel,
        showDatePicker = showDatePicker,
        timePickerTarget = timePickerTarget,
        showCustomTagDialog = showCustomTagDialog,
        showDeleteDialog = showDeleteDialog,
        onDismissDatePicker = { showDatePicker = false },
        onDismissTimePicker = { timePickerTarget = null },
        onDismissCustomTag = { showCustomTagDialog = false },
        onDismissDelete = { showDeleteDialog = false },
        onSelectDate = onSelectDate,
        onSetBedtime = onSetBedtime,
        onSetWakeTime = onSetWakeTime,
        onUpdateNapWindow = onUpdateNapWindow,
        onAddCustomTag = onAddCustomTag,
        onDeleteNote = onDeleteNote
    )
}

@Composable
private fun DailyNotesModalDialogs(
    uiState: DailyNotesUiState,
    dateLabel: String,
    showDatePicker: Boolean,
    timePickerTarget: TimePickerTarget?,
    showCustomTagDialog: Boolean,
    showDeleteDialog: Boolean,
    onDismissDatePicker: () -> Unit,
    onDismissTimePicker: () -> Unit,
    onDismissCustomTag: () -> Unit,
    onDismissDelete: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onSetBedtime: (String?) -> Unit,
    onSetWakeTime: (String?) -> Unit,
    onUpdateNapWindow: (Int, String, String) -> Unit,
    onAddCustomTag: (String) -> Unit,
    onDeleteNote: () -> Unit
) {
    if (showDatePicker) {
        NoteDatePickerDialog(
            selectedDate = uiState.selectedDate,
            onSelectDate = onSelectDate,
            onDismiss = onDismissDatePicker
        )
    }

    timePickerTarget?.let { target ->
        DailyNotesTimePickerHost(
            target = target,
            uiState = uiState,
            onSetBedtime = onSetBedtime,
            onSetWakeTime = onSetWakeTime,
            onUpdateNapWindow = onUpdateNapWindow,
            onDismiss = onDismissTimePicker
        )
    }

    if (showCustomTagDialog) {
        CustomTagDialog(
            onAddTag = onAddCustomTag,
            onDismiss = onDismissCustomTag
        )
    }

    if (showDeleteDialog) {
        DeleteNoteConfirmationDialog(
            dateLabel = dateLabel,
            onConfirmDelete = onDeleteNote,
            onDismiss = onDismissDelete
        )
    }
}

@Composable
private fun DailyNotesTimePickerHost(
    target: TimePickerTarget,
    uiState: DailyNotesUiState,
    onSetBedtime: (String?) -> Unit,
    onSetWakeTime: (String?) -> Unit,
    onUpdateNapWindow: (Int, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val (initialTime, allowClear) = when (target) {
        TimePickerTarget.Bedtime -> uiState.actualSleepStart to true
        TimePickerTarget.WakeTime -> uiState.actualSleepEnd to true
        is TimePickerTarget.NapStart -> uiState.napWindows.getOrNull(target.index)?.start to false
        is TimePickerTarget.NapEnd -> uiState.napWindows.getOrNull(target.index)?.end to false
    }
    NoteTimePickerDialog(
        initialTime = initialTime,
        allowClear = allowClear,
        onConfirm = { hhmm ->
            applyPickedTime(target, hhmm, uiState, onSetBedtime, onSetWakeTime, onUpdateNapWindow)
        },
        onClear = {
            if (target == TimePickerTarget.Bedtime) onSetBedtime(null)
            if (target == TimePickerTarget.WakeTime) onSetWakeTime(null)
        },
        onDismiss = onDismiss
    )
}

private fun applyPickedTime(
    target: TimePickerTarget,
    hhmm: String,
    uiState: DailyNotesUiState,
    onSetBedtime: (String?) -> Unit,
    onSetWakeTime: (String?) -> Unit,
    onUpdateNapWindow: (Int, String, String) -> Unit
) {
    when (target) {
        TimePickerTarget.Bedtime -> onSetBedtime(hhmm)
        TimePickerTarget.WakeTime -> onSetWakeTime(hhmm)
        is TimePickerTarget.NapStart -> {
            val existing = uiState.napWindows.getOrNull(target.index) ?: return
            onUpdateNapWindow(target.index, hhmm, existing.end)
        }
        is TimePickerTarget.NapEnd -> {
            val existing = uiState.napWindows.getOrNull(target.index) ?: return
            onUpdateNapWindow(target.index, existing.start, hhmm)
        }
    }
}

@Composable
private fun DateStepperBar(
    dateLabel: String,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onOpenPicker: () -> Unit
) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onPreviousDay,
            modifier = Modifier.testTag("notes_prev_day")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.notes_prev_day_cd),
                tint = colors.textPrimary
            )
        }

        Surface(
            onClick = onOpenPicker,
            shape = RoundedCornerShape(999.dp),
            color = colors.bgSurface,
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.testTag("notes_date_label")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarToday,
                    contentDescription = stringResource(R.string.notes_pick_date_cd),
                    tint = colors.metricEnergy,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleSmall.tabularNumerals(),
                    color = colors.textPrimary
                )
            }
        }

        IconButton(
            onClick = onNextDay,
            modifier = Modifier.testTag("notes_next_day")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.notes_next_day_cd),
                tint = colors.textPrimary
            )
        }
    }
}

@Composable
private fun SleepGroundTruthCard(
    uiState: DailyNotesUiState,
    onPickBedtime: () -> Unit,
    onPickWakeTime: () -> Unit,
    onClearSleepTimes: () -> Unit,
    onToggleSleepQuality: (Int) -> Unit,
    onSetHadNap: (Boolean) -> Unit,
    onAddNapWindow: () -> Unit,
    onPickNapStart: (Int) -> Unit,
    onPickNapEnd: (Int) -> Unit,
    onRemoveNapWindow: (Int) -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        SectionHeader(
            title = stringResource(R.string.notes_section_sleep),
            trailing = if (uiState.actualSleepStart != null || uiState.actualSleepEnd != null) {
                {
                    TextButton(
                        onClick = onClearSleepTimes,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("notes_clear_sleep_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.notes_clear_sleep_times),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.metricEnergy
                        )
                    }
                }
            } else {
                null
            }
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TimeInputChip(
                label = stringResource(R.string.notes_bedtime_label),
                value = uiState.actualSleepStart,
                onClick = onPickBedtime,
                modifier = Modifier
                    .weight(1f)
                    .testTag("notes_bedtime_picker")
            )
            TimeInputChip(
                label = stringResource(R.string.notes_wake_time_label),
                value = uiState.actualSleepEnd,
                onClick = onPickWakeTime,
                modifier = Modifier
                    .weight(1f)
                    .testTag("notes_waketime_picker")
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = stringResource(R.string.notes_sleep_quality_label),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (quality in 1..5) {
                val selected = uiState.sleepQuality == quality
                FilterChip(
                    selected = selected,
                    onClick = { onToggleSleepQuality(quality) },
                    label = {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                text = quality.toString(),
                                style = MaterialTheme.typography.labelLarge.tabularNumerals()
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("notes_quality_$quality")
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.notes_had_nap_label),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary
            )
            Switch(
                checked = uiState.hadNap,
                onCheckedChange = onSetHadNap,
                modifier = Modifier.testTag("notes_nap_switch")
            )
        }

        if (uiState.hadNap) {
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.napWindows.forEachIndexed { index, nap ->
                    NapWindowRow(
                        index = index,
                        nap = nap,
                        onPickStart = { onPickNapStart(index) },
                        onPickEnd = { onPickNapEnd(index) },
                        onRemove = { onRemoveNapWindow(index) }
                    )
                }
                if (uiState.napWindows.size < DailyNoteCodec.MAX_NAP_WINDOWS) {
                    TextButton(
                        onClick = onAddNapWindow,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("notes_add_nap_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = stringResource(R.string.notes_add_nap))
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeInputChip(label: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, if (value != null) colors.borderFocus else colors.borderSubtle),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value ?: stringResource(R.string.empty_metric_placeholder),
                style = MaterialTheme.typography.titleLarge.tabularNumerals(),
                color = if (value != null) colors.textPrimary else colors.textMuted
            )
        }
    }
}

@Composable
private fun NapWindowRow(
    index: Int,
    nap: NapWindow,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notes_nap_row_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            onClick = onPickStart,
            shape = RoundedCornerShape(12.dp),
            color = colors.bgElevated,
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.weight(1f)
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    text = stringResource(R.string.notes_nap_start),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted
                )
                Text(
                    text = nap.start,
                    style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                    color = colors.textPrimary
                )
            }
        }

        Text(
            text = stringResource(R.string.notes_nap_arrow),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted
        )

        Surface(
            onClick = onPickEnd,
            shape = RoundedCornerShape(12.dp),
            color = colors.bgElevated,
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.weight(1f)
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    text = stringResource(R.string.notes_nap_end),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted
                )
                Text(
                    text = nap.end,
                    style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                    color = colors.textPrimary
                )
            }
        }

        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .size(36.dp)
                .testTag("notes_nap_remove_$index")
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.notes_remove_nap_cd),
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsAndNotesCard(
    uiState: DailyNotesUiState,
    onToggleTag: (String) -> Unit,
    onOpenCustomTag: () -> Unit,
    onNotesTextChange: (String) -> Unit,
    onReloadRemote: () -> Unit,
    onSaveNote: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val colors = WatchTheme.colors
    val allTags = remember(uiState.selectedTags) {
        (DailyNoteCodec.PRESET_TAGS + uiState.selectedTags).distinct()
    }

    WatchCard {
        SectionHeader(title = stringResource(R.string.notes_section_tags_notes))
        Spacer(modifier = Modifier.height(6.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            allTags.forEach { tag ->
                FilterChip(
                    selected = tag in uiState.selectedTags,
                    onClick = { onToggleTag(tag) },
                    label = { Text(text = tag) },
                    modifier = Modifier.testTag("notes_tag_$tag")
                )
            }
            AssistChip(
                onClick = onOpenCustomTag,
                label = { Text(text = stringResource(R.string.notes_add_custom_tag)) },
                modifier = Modifier.testTag("notes_add_custom_tag")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val bringIntoViewRequester = remember { BringIntoViewRequester() }
        val coroutineScope = rememberCoroutineScope()
        OutlinedTextField(
            value = uiState.notesText,
            onValueChange = onNotesTextChange,
            placeholder = { Text(text = stringResource(R.string.notes_field_placeholder)) },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoViewRequester)
                .onFocusEvent { focusState ->
                    if (focusState.isFocused) {
                        coroutineScope.launch {
                            delay(IME_SETTLE_DELAY_MS)
                            bringIntoViewRequester.bringIntoView()
                        }
                    }
                }
                .testTag("notes_text_field")
        )

        if (uiState.hasPendingRemoteUpdate) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.bgElevated,
                border = BorderStroke(1.dp, colors.borderFocus),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notes_remote_update_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.notes_status_remote_updated),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onReloadRemote,
                        modifier = Modifier.testTag("notes_reload_remote_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.notes_action_reload),
                            color = colors.metricEnergy
                        )
                    }
                }
            }
        }

        uiState.validationError?.let { error ->
            Spacer(modifier = Modifier.height(8.dp))
            val errorRes = when (error) {
                NoteValidationError.INVALID_NAP_TIME -> R.string.notes_error_invalid_nap_time
                NoteValidationError.MAX_NAPS_EXCEEDED -> R.string.notes_error_max_naps
            }
            Text(
                text = stringResource(errorRes),
                style = MaterialTheme.typography.bodySmall,
                color = colors.stressHigh,
                modifier = Modifier.testTag("notes_validation_error")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        NoteSyncIndicatorRow(indicator = uiState.syncIndicator)

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onSaveNote,
            enabled = uiState.activeUserId != null,
            colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("notes_save_btn")
        ) {
            Text(
                text = stringResource(R.string.notes_save_button),
                fontWeight = FontWeight.SemiBold
            )
        }

        if (uiState.hasPersistedNote) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRequestDelete,
                border = BorderStroke(1.dp, colors.stressHigh.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notes_delete_btn")
            ) {
                Text(
                    text = stringResource(R.string.notes_delete_button),
                    color = colors.stressHigh
                )
            }
        }
    }
}

@Composable
private fun NoteSyncIndicatorRow(indicator: NoteSyncIndicator) {
    val colors = WatchTheme.colors
    val (dotColor, labelRes) = when (indicator) {
        NoteSyncIndicator.SYNCED -> colors.metricHrv to R.string.notes_status_synced
        NoteSyncIndicator.PENDING_PUSH -> colors.metricSteps to R.string.notes_status_pending
        NoteSyncIndicator.UNSAVED -> colors.metricEnergy to R.string.notes_status_unsaved
        NoteSyncIndicator.EMPTY -> colors.textMuted to R.string.notes_status_empty
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.testTag("notes_sync_status")
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
    }
}

@Composable
private fun formatStepperDateLabel(selectedDate: LocalDate, todayDate: LocalDate): String {
    val monthDay = remember(selectedDate) {
        selectedDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    }
    val dayMonthDay = remember(selectedDate) {
        selectedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
    }
    return when (selectedDate) {
        todayDate -> stringResource(R.string.notes_date_today_format, monthDay)
        todayDate.minusDays(1) -> stringResource(R.string.notes_date_yesterday_format, monthDay)
        else -> dayMonthDay
    }
}
