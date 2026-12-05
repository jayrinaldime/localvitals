package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.domain.UnitSystem
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightEntrySheet(
    unitSystem: UnitSystem,
    defaultDate: LocalDate,
    editingEntry: BodyWeightEntity?,
    onSave: (
        existingClientUuid: String?,
        localDate: String,
        weightInputInUnit: Double?,
        bodyFatPct: Double?,
        notes: String
    ) -> BodyValidationError?,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedDate by remember(editingEntry) {
        mutableStateOf(editingEntry?.let { LocalDate.parse(it.localDate) } ?: defaultDate)
    }
    var weightInput by remember(editingEntry, unitSystem) {
        mutableStateOf(
            editingEntry?.let { UnitFormatter.formatWeightValue(it.weightKg, unitSystem) }.orEmpty()
        )
    }
    var bodyFatInput by remember(editingEntry) {
        mutableStateOf(
            editingEntry?.bodyFatPct?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()
        )
    }
    var notesInput by remember(editingEntry) {
        mutableStateOf(editingEntry?.notes.orEmpty())
    }
    var validationError by remember(editingEntry) { mutableStateOf<BodyValidationError?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("weight_entry_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(
                    if (editingEntry == null) R.string.body_sheet_add_weight else R.string.body_sheet_edit_weight
                ),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )

            SheetDateField(
                selectedDate = selectedDate,
                onClick = { showDatePicker = true }
            )

            val weightLabelRes = if (unitSystem == UnitSystem.IMPERIAL) {
                R.string.body_field_weight_lb
            } else {
                R.string.body_field_weight_kg
            }
            OutlinedTextField(
                value = weightInput,
                onValueChange = {
                    weightInput = it
                    validationError = null
                },
                label = { Text(text = stringResource(weightLabelRes)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weight_input_field")
            )

            OutlinedTextField(
                value = bodyFatInput,
                onValueChange = {
                    bodyFatInput = it
                    validationError = null
                },
                label = { Text(text = stringResource(R.string.body_field_body_fat)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("body_fat_input_field")
            )

            OutlinedTextField(
                value = notesInput,
                onValueChange = { notesInput = it },
                label = { Text(text = stringResource(R.string.body_field_notes)) },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weight_notes_input_field")
            )

            validationError?.let { error ->
                ValidationErrorLabel(error = error)
            }

            Button(
                onClick = {
                    val result = submitWeightForm(
                        editingClientUuid = editingEntry?.clientUuid,
                        localDate = selectedDate.toString(),
                        weightInput = weightInput,
                        bodyFatInput = bodyFatInput,
                        notes = notesInput,
                        onSave = onSave
                    )
                    if (result == null) onDismiss() else validationError = result
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("body_sheet_save_btn")
            ) {
                Text(
                    text = stringResource(R.string.action_save),
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (editingEntry != null) {
                SheetDeleteButton(
                    onClick = {
                        onDelete(editingEntry.clientUuid)
                        onDismiss()
                    }
                )
            }
        }
    }

    if (showDatePicker) {
        NoteDatePickerDialog(
            selectedDate = selectedDate,
            onSelectDate = { selectedDate = it },
            onDismiss = { showDatePicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeightEntrySheet(
    unitSystem: UnitSystem,
    defaultDate: LocalDate,
    editingEntry: BodyHeightEntity?,
    onSaveMetric: (
        existingClientUuid: String?,
        localDate: String,
        heightCmInput: Double?,
        notes: String
    ) -> BodyValidationError?,
    onSaveImperial: (
        existingClientUuid: String?,
        localDate: String,
        feet: Int?,
        inches: Double?,
        notes: String
    ) -> BodyValidationError?,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedDate by remember(editingEntry) {
        mutableStateOf(editingEntry?.let { LocalDate.parse(it.localDate) } ?: defaultDate)
    }
    val initialFeetInches = remember(editingEntry) {
        editingEntry?.let { UnitFormatter.cmToFeetInches(it.heightCm) }
    }
    var cmInput by remember(editingEntry) {
        mutableStateOf(
            editingEntry?.let { String.format(Locale.US, "%.1f", it.heightCm) }.orEmpty()
        )
    }
    var feetInput by remember(editingEntry) {
        mutableStateOf(initialFeetInches?.feet?.toString().orEmpty())
    }
    var inchesInput by remember(editingEntry) {
        mutableStateOf(
            initialFeetInches?.let {
                if (it.inches % 1.0 ==
                    0.0
                ) {
                    it.inches.toInt().toString()
                } else {
                    String.format(Locale.US, "%.1f", it.inches)
                }
            }.orEmpty()
        )
    }
    var notesInput by remember(editingEntry) {
        mutableStateOf(editingEntry?.notes.orEmpty())
    }
    var validationError by remember(editingEntry) { mutableStateOf<BodyValidationError?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("height_entry_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(
                    if (editingEntry == null) R.string.body_sheet_add_height else R.string.body_sheet_edit_height
                ),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )

            SheetDateField(
                selectedDate = selectedDate,
                onClick = { showDatePicker = true }
            )

            if (unitSystem == UnitSystem.METRIC) {
                OutlinedTextField(
                    value = cmInput,
                    onValueChange = {
                        cmInput = it
                        validationError = null
                    },
                    label = { Text(text = stringResource(R.string.body_field_height_cm)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("height_cm_input_field")
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = feetInput,
                        onValueChange = {
                            feetInput = it
                            validationError = null
                        },
                        label = { Text(text = stringResource(R.string.body_field_height_ft)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("height_ft_input_field")
                    )
                    OutlinedTextField(
                        value = inchesInput,
                        onValueChange = {
                            inchesInput = it
                            validationError = null
                        },
                        label = { Text(text = stringResource(R.string.body_field_height_in)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("height_in_input_field")
                    )
                }
            }

            OutlinedTextField(
                value = notesInput,
                onValueChange = { notesInput = it },
                label = { Text(text = stringResource(R.string.body_field_notes)) },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("height_notes_input_field")
            )

            validationError?.let { error ->
                ValidationErrorLabel(error = error)
            }

            Button(
                onClick = {
                    val result = submitHeightForm(
                        unitSystem = unitSystem,
                        editingClientUuid = editingEntry?.clientUuid,
                        localDate = selectedDate.toString(),
                        cmInput = cmInput,
                        feetInput = feetInput,
                        inchesInput = inchesInput,
                        notes = notesInput,
                        onSaveMetric = onSaveMetric,
                        onSaveImperial = onSaveImperial
                    )
                    if (result == null) onDismiss() else validationError = result
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("body_sheet_save_btn")
            ) {
                Text(
                    text = stringResource(R.string.action_save),
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (editingEntry != null) {
                SheetDeleteButton(
                    onClick = {
                        onDelete(editingEntry.clientUuid)
                        onDismiss()
                    }
                )
            }
        }
    }

    if (showDatePicker) {
        NoteDatePickerDialog(
            selectedDate = selectedDate,
            onSelectDate = { selectedDate = it },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun SheetDateField(selectedDate: LocalDate, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    val formatted = remember(selectedDate) {
        selectedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault()))
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("body_sheet_date_btn")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = stringResource(R.string.body_field_date),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                    color = colors.textPrimary
                )
            }
            Icon(
                imageVector = Icons.Rounded.CalendarToday,
                contentDescription = null,
                tint = colors.metricEnergy,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SheetDeleteButton(onClick: () -> Unit) {
    val colors = WatchTheme.colors
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, colors.stressHigh.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("body_sheet_delete_btn")
    ) {
        Text(
            text = stringResource(R.string.body_action_delete),
            color = colors.stressHigh
        )
    }
}

private fun submitWeightForm(
    editingClientUuid: String?,
    localDate: String,
    weightInput: String,
    bodyFatInput: String,
    notes: String,
    onSave: (String?, String, Double?, Double?, String) -> BodyValidationError?
): BodyValidationError? {
    val parsedWeight = weightInput.trim().toDoubleOrNull()
    val parsedBodyFat = if (bodyFatInput.isBlank()) null else bodyFatInput.trim().toDoubleOrNull()
    val bodyFatParseError = if (bodyFatInput.isNotBlank() && parsedBodyFat == null) {
        BodyValidationError.INVALID_BODY_FAT
    } else {
        null
    }
    return bodyFatParseError ?: onSave(editingClientUuid, localDate, parsedWeight, parsedBodyFat, notes)
}

@Suppress("LongParameterList")
private fun submitHeightForm(
    unitSystem: UnitSystem,
    editingClientUuid: String?,
    localDate: String,
    cmInput: String,
    feetInput: String,
    inchesInput: String,
    notes: String,
    onSaveMetric: (String?, String, Double?, String) -> BodyValidationError?,
    onSaveImperial: (String?, String, Int?, Double?, String) -> BodyValidationError?
): BodyValidationError? = if (unitSystem == UnitSystem.METRIC) {
    onSaveMetric(editingClientUuid, localDate, cmInput.trim().toDoubleOrNull(), notes)
} else {
    val parsedInches = if (inchesInput.isBlank()) 0.0 else inchesInput.trim().toDoubleOrNull()
    onSaveImperial(editingClientUuid, localDate, feetInput.trim().toIntOrNull(), parsedInches, notes)
}

@Composable
private fun ValidationErrorLabel(error: BodyValidationError) {
    val colors = WatchTheme.colors
    val resId = when (error) {
        BodyValidationError.INVALID_WEIGHT -> R.string.body_error_invalid_weight
        BodyValidationError.INVALID_BODY_FAT -> R.string.body_error_invalid_body_fat
        BodyValidationError.INVALID_HEIGHT -> R.string.body_error_invalid_height
        BodyValidationError.INVALID_FEET_INCHES -> R.string.body_error_invalid_feet_inches
    }
    Text(
        text = stringResource(resId),
        style = MaterialTheme.typography.bodySmall,
        color = colors.stressHigh,
        modifier = Modifier.testTag("body_sheet_error")
    )
}
