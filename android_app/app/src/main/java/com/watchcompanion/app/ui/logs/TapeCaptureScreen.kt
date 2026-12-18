package com.watchcompanion.app.ui.logs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.tape.TapeConnectionState
import com.watchcompanion.app.data.local.entity.BodyTapePresetEntity
import com.watchcompanion.app.domain.TapeUnit
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import com.watchcompanion.app.ui.watch.rememberBlePermissionGate
import java.util.Locale
import kotlinx.serialization.json.Json

private const val CM_PER_INCH = 2.54

@Suppress("LongMethod", "CyclomaticComplexMethod")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TapeCaptureScreen(
    uiState: TapeCaptureUiState,
    effects: kotlinx.coroutines.flow.SharedFlow<TapeCaptureEffect>,
    onStartBle: () -> Unit,
    onStopBle: () -> Unit,
    onSelectPart: (String) -> Unit,
    onUpdateManualDialCm: (Double) -> Unit,
    onLockReading: () -> Unit,
    onSaveSession: () -> Unit,
    onSelectPreset: (String?) -> Unit,
    onSavePreset: (existingUuid: String?, name: String, partKeys: List<String>) -> Unit,
    onDeletePreset: (String) -> Unit,
    onBackClick: () -> Unit,
    onImportOffline: () -> Unit,
    onDiscardOffline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val haptics = LocalHapticFeedback.current
    var showPresetSheet by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<BodyTapePresetEntity?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    val hasUnsavedMeasurements = remember(uiState.lockedPartsCm) {
        uiState.lockedPartsCm.values.any { it > 0.0 }
    }

    val currentOnStartBle by rememberUpdatedState(onStartBle)
    val currentOnStopBle by rememberUpdatedState(onStopBle)
    val currentOnBackClick by rememberUpdatedState(onBackClick)
    val bleGate = rememberBlePermissionGate(onDeny = {})

    BackHandler(enabled = hasUnsavedMeasurements) {
        showDiscardDialog = true
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        bleGate { currentOnStartBle() }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        currentOnStopBle()
    }

    DisposableEffect(Unit) {
        onDispose { currentOnStopBle() }
    }

    LaunchedEffect(effects) {
        effects.collect { eff ->
            when (eff) {
                TapeCaptureEffect.PlaySaveFeedback ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                TapeCaptureEffect.SessionSaved -> currentOnBackClick()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("tape_capture_screen")
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (hasUnsavedMeasurements) {
                        showDiscardDialog = true
                    } else {
                        currentOnBackClick()
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = colors.textPrimary
                )
            }
            Text(
                text = stringResource(R.string.tape_capture_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onSaveSession,
                enabled = uiState.lockedPartsCm.isNotEmpty() && !uiState.isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.testTag("tape_capture_save_session_btn")
            ) {
                Text(
                    text = stringResource(
                        R.string.tape_capture_save_session_format,
                        uiState.lockedPartsCm.size
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Preset Filter Chips ([ All ] [ Preset... ] [ + ])
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = uiState.selectedPresetUuid == null,
                onClick = { onSelectPreset(null) },
                label = { Text(stringResource(R.string.tape_capture_preset_all)) }
            )
            uiState.presets.forEach { preset ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (uiState.selectedPresetUuid == preset.clientUuid) {
                        colors.metricEnergy.copy(alpha = 0.18f)
                    } else {
                        colors.bgSurface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (uiState.selectedPresetUuid == preset.clientUuid) {
                            colors.metricEnergy
                        } else {
                            colors.borderSubtle
                        }
                    ),
                    modifier = Modifier.combinedClickable(
                        onClick = { onSelectPreset(preset.clientUuid) },
                        onLongClick = {
                            editingPreset = preset
                            showPresetSheet = true
                        }
                    )
                ) {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            FilterChip(
                selected = false,
                onClick = {
                    editingPreset = null
                    showPresetSheet = true
                },
                label = {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.tape_capture_new_preset_title),
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }

        // Upper Half: Scrollable 2-Column Tap-to-Jump Grid (current-session values only)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("tape_capture_grid"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(uiState.visiblePartKeys, key = { it }) { partKey ->
                val isSelected = uiState.activePartKey == partKey
                val lockedCm = uiState.lockedPartsCm[partKey]
                val isCustom = partKey.startsWith("custom_")
                val partLabel = resolveTapePartLabel(partKey, uiState.customPartLabels)

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) {
                        colors.metricEnergy.copy(alpha = 0.14f)
                    } else {
                        colors.bgSurface
                    },
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) colors.metricEnergy else colors.borderSubtle
                    ),
                    onClick = { onSelectPart(partKey) },
                    modifier = Modifier.testTag("tape_part_cell_$partKey")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = partLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isCustom) {
                                Text(
                                    text = stringResource(R.string.tape_capture_app_slot_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textMuted
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        if (lockedCm != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.metricHrv,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = formatTapeValue(lockedCm, uiState.tapeUnit),
                                    style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                                    color = colors.metricHrv,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.empty_metric_placeholder),
                                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                                color = colors.textMuted
                            )
                        }
                    }
                }
            }
        }

        // Lower Half: Docked Auto-Detect Panel (Live R-Y002 or Manual Dial)
        Surface(
            color = colors.bgSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val statusLabel = when {
                    uiState.isLiveMode -> {
                        val devName = (uiState.connectionState as? TapeConnectionState.Connected)
                            ?.deviceName ?: "R-Y002"
                        stringResource(R.string.tape_capture_mode_live_format, devName)
                    }
                    uiState.fellBackToManualOnSleep ->
                        stringResource(R.string.tape_capture_mode_sleeping)
                    else ->
                        stringResource(R.string.tape_capture_mode_manual)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = resolveTapePartLabel(uiState.activePartKey, uiState.customPartLabels),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.metricEnergy,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.isLiveMode) colors.metricHrv else colors.textMuted
                    )
                }

                val activeValueCm = if (uiState.isLiveMode) {
                    uiState.liveValueCm ?: 0.0
                } else {
                    uiState.manualDialCm
                }

                TapeRulerDial(
                    valueCm = activeValueCm,
                    tapeUnit = uiState.tapeUnit,
                    interactive = !uiState.isLiveMode,
                    partLabel = resolveTapePartLabel(
                        uiState.activePartKey,
                        uiState.customPartLabels
                    ),
                    onValueCmChange = onUpdateManualDialCm
                )

                Button(
                    onClick = onLockReading,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("tape_capture_lock_btn")
                ) {
                    Text(
                        text = stringResource(R.string.tape_capture_lock_reading),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showPresetSheet) {
        TapePresetEditorSheet(
            existing = editingPreset,
            customPartLabels = uiState.customPartLabels,
            onSave = { name, keys ->
                onSavePreset(editingPreset?.clientUuid, name, keys)
                showPresetSheet = false
                editingPreset = null
            },
            onDelete = editingPreset?.let { preset ->
                {
                    onDeletePreset(preset.clientUuid)
                    showPresetSheet = false
                    editingPreset = null
                }
            },
            onDismiss = {
                showPresetSheet = false
                editingPreset = null
            }
        )
    }

    uiState.offlinePromptCount?.let { count ->
        AlertDialog(
            onDismissRequest = onDiscardOffline,
            containerColor = colors.bgSurface,
            title = {
                Text(
                    text = stringResource(R.string.tape_capture_offline_title),
                    color = colors.textPrimary
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.tape_capture_offline_message_format,
                        count,
                        uiState.activeProfileName
                    ),
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = onImportOffline) {
                    Text(
                        text = stringResource(
                            R.string.tape_capture_offline_import,
                            uiState.activeProfileName
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDiscardOffline) {
                    Text(stringResource(R.string.tape_capture_offline_discard))
                }
            }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = colors.bgSurface,
            title = {
                Text(
                    text = stringResource(R.string.tape_capture_discard_title),
                    color = colors.textPrimary
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.tape_capture_discard_message),
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        currentOnBackClick()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.tape_capture_discard_confirm),
                        color = colors.stressHigh
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.tape_capture_discard_keep))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TapePresetEditorSheet(
    existing: BodyTapePresetEntity?,
    customPartLabels: Map<String, String>,
    onSave: (String, List<String>) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    val json = remember { Json { ignoreUnknownKeys = true } }
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var selectedOrder by remember(existing) {
        val initial = existing?.let {
            runCatching { json.decodeFromString<List<String>>(it.partKeysJson) }.getOrNull()
        } ?: emptyList()
        mutableStateOf(initial)
    }
    val allParts = remember(customPartLabels) {
        TapeCaptureUiState.STANDARD_PART_KEYS + customPartLabels.keys.sorted()
    }
    val remainingParts = remember(allParts, selectedOrder) {
        allParts.filter { it !in selectedOrder }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bgSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(
                    if (existing == null) {
                        R.string.tape_capture_new_preset_title
                    } else {
                        R.string.tape_capture_edit_preset_title
                    }
                ),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 32) name = it },
                placeholder = { Text(stringResource(R.string.tape_capture_preset_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            HorizontalDivider(color = colors.borderSubtle)

            if (selectedOrder.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.tape_capture_preset_selected_order),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.metricEnergy,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    selectedOrder.forEachIndexed { idx, key ->
                        FilterChip(
                            selected = true,
                            onClick = { selectedOrder = selectedOrder - key },
                            label = {
                                Text(
                                    text = "${idx + 1}. ${resolveTapePartLabel(key, customPartLabels)}",
                                    style = MaterialTheme.typography.labelMedium.tabularNumerals()
                                )
                            }
                        )
                    }
                }
                HorizontalDivider(color = colors.borderSubtle)
            }

            if (remainingParts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.tape_capture_preset_available_parts),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    remainingParts.forEach { key ->
                        FilterChip(
                            selected = false,
                            onClick = { selectedOrder = selectedOrder + key },
                            label = { Text(resolveTapePartLabel(key, customPartLabels)) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onDelete != null) {
                    OutlinedButton(onClick = onDelete) {
                        Text(stringResource(R.string.body_tape_delete_session), color = colors.stressHigh)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = { onSave(name, selectedOrder) },
                    enabled = name.isNotBlank() && selectedOrder.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}

private val TAPE_PART_RES_MAP: Map<String, Int> = mapOf(
    "neck" to R.string.tape_part_neck,
    "shoulder" to R.string.tape_part_shoulder,
    "right_arm" to R.string.tape_part_right_arm,
    "left_arm" to R.string.tape_part_left_arm,
    "chest" to R.string.tape_part_chest,
    "waist" to R.string.tape_part_waist,
    "abdomen" to R.string.tape_part_abdomen,
    "hip" to R.string.tape_part_hip,
    "right_thigh" to R.string.tape_part_right_thigh,
    "left_thigh" to R.string.tape_part_left_thigh,
    "right_calf" to R.string.tape_part_right_calf,
    "left_calf" to R.string.tape_part_left_calf
)

@Composable
fun resolveTapePartLabel(partKey: String, customLabels: Map<String, String>): String {
    customLabels[partKey]?.let { return it }
    val resId = TAPE_PART_RES_MAP[partKey]
    return if (resId != null) stringResource(resId) else partKey
}

fun formatTapeValue(valueCm: Double, unit: TapeUnit): String {
    val v = if (unit == TapeUnit.IN) valueCm / CM_PER_INCH else valueCm
    return String.format(Locale.US, "%.1f", v)
}

fun formatTapeDelta(deltaCm: Double, unit: TapeUnit): String {
    val v = if (unit == TapeUnit.IN) deltaCm / CM_PER_INCH else deltaCm
    val sign = if (v > 0.0) "+" else ""
    return String.format(Locale.US, "%s%.1f", sign, v)
}
