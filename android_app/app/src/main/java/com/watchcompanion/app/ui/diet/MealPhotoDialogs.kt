package com.watchcompanion.app.ui.diet

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private fun openInGoogleMaps(context: Context, lat: Double, lon: Double) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon")
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PendingMealDetailSheet(
    group: PendingMealGroup,
    photoFileProvider: (String) -> File?,
    onUpdateSlot: (MealSlot) -> Unit,
    onUpdateTime: (Int, Int) -> Unit,
    onDiscardPhoto: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    val zoneId = remember { ZoneId.systemDefault() }
    val localTime = remember(group.capturedTsUtc) {
        Instant.ofEpochSecond(group.capturedTsUtc).atZone(zoneId).toLocalTime()
    }
    val timeText = remember(localTime) { localTime.format(DateTimeFormatter.ofPattern("HH:mm")) }
    var showTimePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgSurface,
        modifier = modifier.testTag("sheet_pending_meal_detail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.diet_pending_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.metricSteps.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = stringResource(R.string.diet_pending_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.metricSteps,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            MealPhotoGalleryRow(
                photos = group.photos,
                photoFileProvider = photoFileProvider,
                onDiscardPhoto = { uuid ->
                    onDiscardPhoto(uuid)
                    if (group.photos.size <= 1) onDismiss()
                }
            )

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
                    modifier = Modifier.testTag("pending_meal_time_btn")
                ) {
                    Text(timeText, style = MaterialTheme.typography.labelLarge.tabularNumerals())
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
                        selected = group.mealSlot == slot,
                        onClick = { onUpdateSlot(slot) },
                        label = { Text(mealSlotLabel(slot)) },
                        modifier = Modifier.testTag("pending_meal_slot_${slot.wireValue}")
                    )
                }
            }

            if (group.latitude != null && group.longitude != null) {
                OutlinedButton(
                    onClick = { openInGoogleMaps(context, group.latitude, group.longitude) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pending_meal_maps_btn")
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.diet_open_in_maps))
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = localTime.hour,
            initialMinute = localTime.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateTime(pickerState.hour, pickerState.minute)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LoggedMealDetailSheet(
    entry: MealEntryEntity,
    photos: List<PendingMealPhotoEntity>,
    photoFileProvider: (String) -> File?,
    onDiscardPhoto: (String) -> Unit,
    onUpdate: (quantityMult: Double, slot: MealSlot) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    var mult by remember(entry.clientUuid) { mutableDoubleStateOf(entry.quantityMult) }
    var slot by remember(entry.clientUuid) { mutableStateOf(MealSlot.fromWire(entry.mealType)) }
    val timeText = remember(entry.loggedTsUtc) {
        Instant.ofEpochSecond(entry.loggedTsUtc)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    }
    val gpsPhoto = remember(photos) { photos.firstOrNull { it.latitude != null && it.longitude != null } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgSurface,
        modifier = modifier.testTag("sheet_logged_meal_detail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "${entry.servingLabel} · $timeText",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }

            if (photos.isNotEmpty()) {
                MealPhotoGalleryRow(
                    photos = photos,
                    photoFileProvider = photoFileProvider,
                    onDiscardPhoto = onDiscardPhoto
                )
            }

            if (gpsPhoto?.latitude != null && gpsPhoto.longitude != null) {
                OutlinedButton(
                    onClick = { openInGoogleMaps(context, gpsPhoto.latitude, gpsPhoto.longitude) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("logged_meal_maps_btn")
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.diet_open_in_maps))
                }
            }

            MacroBreakdownRow(entry = entry)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(0.5, 1.0, 1.5, 2.0).forEach { m ->
                    val label = if (m % 1.0 == 0.0) "${m.toInt()}×" else "$m×"
                    FilterChip(
                        selected = kotlin.math.abs(mult - m) < 0.01,
                        onClick = { mult = m },
                        label = { Text(label) }
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MealSlot.entries.filter { it.isCoreSlot }.forEach { s ->
                    FilterChip(
                        selected = slot == s,
                        onClick = { slot = s },
                        label = { Text(mealSlotLabel(s)) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.diet_delete_entry), color = colors.metricHr)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    TextButton(onClick = { onUpdate(mult, slot) }) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MealPhotoGalleryRow(
    photos: List<PendingMealPhotoEntity>,
    photoFileProvider: (String) -> File?,
    onDiscardPhoto: (String) -> Unit
) {
    val colors = WatchTheme.colors
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(photos, key = { it.clientUuid }) { photo ->
            val file = photoFileProvider(photo.clientUuid)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (file != null) {
                    AsyncImage(
                        model = file,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(120.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bgElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = null,
                            tint = colors.textMuted
                        )
                    }
                }
                TextButton(
                    onClick = { onDiscardPhoto(photo.clientUuid) },
                    modifier = Modifier.testTag("btn_discard_photo_${photo.clientUuid}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.diet_discard_photo),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun MacroBreakdownRow(entry: MealEntryEntity) {
    val colors = WatchTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElevated,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${entry.kcal.roundToInt()} kcal",
                    style = MaterialTheme.typography.titleMedium.tabularNumerals(),
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = "P ${(entry.proteinG ?: 0.0).roundToInt()}g · " +
                        "C ${(entry.carbsG ?: 0.0).roundToInt()}g · " +
                        "F ${(entry.fatG ?: 0.0).roundToInt()}g",
                    style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                    color = colors.textSecondary
                )
            }
            val extras = buildList {
                entry.fiberG?.let { add("Fiber ${it.roundToInt()}g") }
                entry.sugarG?.let { add("Sugar ${it.roundToInt()}g") }
                entry.sodiumMg?.let { add("Na ${it.roundToInt()}mg") }
            }
            if (extras.isNotEmpty()) {
                Text(
                    text = extras.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                    color = colors.textMuted
                )
            }
        }
    }
}
