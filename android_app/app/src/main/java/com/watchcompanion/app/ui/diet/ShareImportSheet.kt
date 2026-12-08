package com.watchcompanion.app.ui.diet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.watchcompanion.app.R
import com.watchcompanion.app.data.diet.MealPhotoImporter
import com.watchcompanion.app.data.diet.StagedMealPhoto
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.theme.WatchTheme
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShareImportSheet(
    stagedPhotos: List<StagedMealPhoto>,
    onConfirmSave: (capturedTsUtc: Long, mealSlot: MealSlot) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (stagedPhotos.isEmpty()) return
    val colors = WatchTheme.colors
    val zoneId = remember { ZoneId.systemDefault() }
    val initialEpoch = stagedPhotos.first().capturedEpochSeconds
    var editedEpoch by remember(stagedPhotos) { mutableStateOf(initialEpoch) }
    var slotOverridden by remember(stagedPhotos) { mutableStateOf(false) }
    var selectedSlot by remember(stagedPhotos) {
        mutableStateOf(
            MealSlot.fromWire(MealPhotoImporter.inferMealSlotForEpochSeconds(initialEpoch, zoneId))
        )
    }
    var showTimePicker by remember { mutableStateOf(false) }

    val zoned = remember(editedEpoch) { Instant.ofEpochSecond(editedEpoch).atZone(zoneId) }
    val timeText = remember(zoned) {
        zoned.format(DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.getDefault()))
    }

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgSurface,
        modifier = modifier.testTag("sheet_share_import")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.diet_share_import_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Text(
                text = stringResource(R.string.diet_share_import_angles_count, stagedPhotos.size),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(stagedPhotos, key = { it.tempFile.absolutePath }) { item ->
                    AsyncImage(
                        model = item.tempFile,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.diet_share_import_eaten_time),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary
                )
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.testTag("share_import_time_btn")
                ) {
                    Text(timeText)
                }
            }

            Text(
                text = stringResource(R.string.diet_share_import_meal_slot),
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MealSlot.entries.filter { it.isCoreSlot }.forEach { slot ->
                    FilterChip(
                        selected = selectedSlot == slot,
                        onClick = {
                            selectedSlot = slot
                            slotOverridden = true
                        },
                        label = { Text(mealSlotLabel(slot)) },
                        modifier = Modifier.testTag("share_import_slot_${slot.wireValue}")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = { onConfirmSave(editedEpoch, selectedSlot) },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("share_import_save_btn")
                ) {
                    Text(stringResource(R.string.diet_share_import_save_btn))
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = zoned.hour,
            initialMinute = zoned.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = LocalDateTime.of(
                            zoned.toLocalDate(),
                            java.time.LocalTime.of(pickerState.hour, pickerState.minute)
                        ).atZone(zoneId).toEpochSecond()
                        editedEpoch = updated
                        if (!slotOverridden) {
                            selectedSlot = MealSlot.fromWire(
                                MealPhotoImporter.inferMealSlotForEpochSeconds(updated, zoneId)
                            )
                        }
                        showTimePicker = false
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            text = { TimePicker(state = pickerState) }
        )
    }
}
