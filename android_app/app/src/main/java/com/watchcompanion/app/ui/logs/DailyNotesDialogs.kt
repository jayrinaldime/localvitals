@file:Suppress("MatchingDeclarationName")

package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.domain.DailyNoteCodec
import com.watchcompanion.app.ui.theme.WatchTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal sealed interface TimePickerTarget {
    data object Bedtime : TimePickerTarget
    data object WakeTime : TimePickerTarget
    data class NapStart(val index: Int) : TimePickerTarget
    data class NapEnd(val index: Int) : TimePickerTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteDatePickerDialog(selectedDate: LocalDate, onSelectDate: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val initialMillis = remember(selectedDate) {
        selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onSelectDate(picked)
                    }
                    onDismiss()
                }
            ) {
                Text(text = stringResource(R.string.action_done))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteTimePickerDialog(
    initialTime: String?,
    allowClear: Boolean,
    onConfirm: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val parsed = remember(initialTime) { DailyNoteCodec.parseHhmm(initialTime) ?: (23 to 0) }
    val timePickerState = rememberTimePickerState(
        initialHour = parsed.first,
        initialMinute = parsed.second,
        is24Hour = true
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.notes_time_picker_title)) },
        text = { TimePicker(state = timePickerState) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (allowClear && initialTime != null) {
                    TextButton(
                        onClick = {
                            onClear()
                            onDismiss()
                        }
                    ) {
                        Text(text = stringResource(R.string.notes_clear_sleep_times))
                    }
                }
                TextButton(
                    onClick = {
                        onConfirm(DailyNoteCodec.formatHhmm(timePickerState.hour, timePickerState.minute))
                        onDismiss()
                    }
                ) {
                    Text(text = stringResource(R.string.action_done))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun CustomTagDialog(onAddTag: (String) -> Unit, onDismiss: () -> Unit) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.notes_custom_tag_dialog_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(text = stringResource(R.string.notes_custom_tag_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notes_custom_tag_input")
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = input.trim().isNotEmpty(),
                onClick = {
                    onAddTag(input)
                    onDismiss()
                },
                modifier = Modifier.testTag("notes_custom_tag_confirm")
            ) {
                Text(text = stringResource(R.string.settings_wifi_add_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun DeleteNoteConfirmationDialog(dateLabel: String, onConfirmDelete: () -> Unit, onDismiss: () -> Unit) {
    val colors = WatchTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.notes_delete_confirm_title)) },
        text = { Text(text = stringResource(R.string.notes_delete_confirm_body, dateLabel)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirmDelete()
                    onDismiss()
                },
                modifier = Modifier.testTag("notes_delete_confirm_btn")
            ) {
                Text(
                    text = stringResource(R.string.notes_delete_button),
                    color = colors.stressHigh
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}
