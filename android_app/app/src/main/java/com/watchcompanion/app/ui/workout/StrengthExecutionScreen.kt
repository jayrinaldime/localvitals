package com.watchcompanion.app.ui.workout

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.WorkoutSetEntity
import com.watchcompanion.app.domain.StrengthProgressionHelper
import com.watchcompanion.app.domain.WeightBasis
import com.watchcompanion.app.domain.WorkoutUnitConverter
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme

@Composable
fun StrengthExecutionScreen(
    uiState: StrengthExecutionUiState,
    liveWatchBpm: Int?,
    onBackClick: () -> Unit,
    onCycleSetType: (String) -> Unit,
    onStepSetWeight: (String, Double) -> Unit,
    onUpdateSetWeightDisplay: (String, Double) -> Unit,
    onStepSetReps: (String, Int) -> Unit,
    onUpdateSetReps: (String, Int?) -> Unit,
    onStepSetDuration: (String, Int) -> Unit,
    onToggleTimedMode: (String) -> Unit,
    onUpdateSetRpe: (String, Double?) -> Unit,
    onUpdateSetNotes: (String, String) -> Unit,
    onToggleSetComplete: (String) -> Unit,
    onDeleteSet: (String) -> Unit,
    onAddSet: () -> Unit,
    onAddRest30s: () -> Unit,
    onSkipRest: () -> Unit,
    onMarkFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    val unitSuffix = WorkoutUnitConverter.weightUnitSuffix(uiState.unitSystem)
    val weightStep = if (uiState.unitSystem.equals("imperial", ignoreCase = true)) 5.0 else 2.5

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("screen_strength_execution")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = colors.textPrimary
                    )
                }
                Text(
                    text = uiState.exercise?.name ?: stringResource(R.string.checklist_title_fallback),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            MetricPill(
                label = if (liveWatchBpm != null && liveWatchBpm > 0) {
                    stringResource(R.string.checklist_live_bpm, liveWatchBpm)
                } else {
                    stringResource(R.string.checklist_live_bpm_dash)
                },
                accentColor = colors.metricHr
            )
        }

        if (uiState.restTimer.isRunning) {
            RestTimerBanner(
                remainingSec = uiState.restTimer.remainingSec,
                totalSec = uiState.restTimer.totalSec,
                onAdd30s = onAddRest30s,
                onSkip = onSkipRest
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header_card") {
                StrengthHeaderCard(
                    uiState = uiState,
                    unitSuffix = unitSuffix,
                    onWatchDemoClick = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                )
            }

            items(uiState.sets, key = { it.clientUuid }) { set ->
                StrengthSetRowCard(
                    set = set,
                    unitSystem = uiState.unitSystem,
                    unitSuffix = unitSuffix,
                    weightBasis = uiState.exercise?.weightBasis ?: WeightBasis.TOTAL.wireValue,
                    weightStep = weightStep,
                    onCycleSetType = { onCycleSetType(set.clientUuid) },
                    onStepWeight = { delta -> onStepSetWeight(set.clientUuid, delta) },
                    onUpdateWeightDisplay = { value -> onUpdateSetWeightDisplay(set.clientUuid, value) },
                    onStepReps = { delta -> onStepSetReps(set.clientUuid, delta) },
                    onUpdateReps = { reps -> onUpdateSetReps(set.clientUuid, reps) },
                    onStepDuration = { delta -> onStepSetDuration(set.clientUuid, delta) },
                    onToggleTimedMode = { onToggleTimedMode(set.clientUuid) },
                    onUpdateRpe = { rpe -> onUpdateSetRpe(set.clientUuid, rpe) },
                    onUpdateNotes = { note -> onUpdateSetNotes(set.clientUuid, note) },
                    onToggleComplete = { onToggleSetComplete(set.clientUuid) },
                    onDeleteSet = { onDeleteSet(set.clientUuid) }
                )
            }

            item(key = "actions_footer") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onAddSet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_add_set")
                    ) {
                        Text(text = stringResource(R.string.strength_add_set_btn))
                    }
                    Button(
                        onClick = onMarkFinish,
                        enabled = !uiState.isMarkingFinished,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_mark_exercise_finished"),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.metricHrv)
                    ) {
                        Text(text = stringResource(R.string.strength_mark_finished_btn))
                    }
                }
            }
        }
    }
}

@Composable
private fun RestTimerBanner(remainingSec: Int, totalSec: Int, onAdd30s: () -> Unit, onSkip: () -> Unit) {
    val colors = WatchTheme.colors
    val progress = if (totalSec > 0) remainingSec.toFloat() / totalSec.toFloat() else 0f
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("banner_rest_timer"),
        shape = RoundedCornerShape(14.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.metricEnergy)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.strength_rest_timer_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Text(
                        text = StrengthProgressionHelper.formatDurationMmSs(remainingSec),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.metricEnergy,
                        modifier = Modifier.testTag("txt_rest_countdown")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onAdd30s,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(text = stringResource(R.string.strength_rest_add_30s))
                    }
                    TextButton(onClick = onSkip) {
                        Text(text = stringResource(R.string.strength_rest_skip))
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = colors.metricEnergy,
                trackColor = colors.bgElevated
            )
        }
    }
}

@Composable
private fun StrengthHeaderCard(
    uiState: StrengthExecutionUiState,
    unitSuffix: String,
    onWatchDemoClick: (String) -> Unit
) {
    val colors = WatchTheme.colors
    val exercise = uiState.exercise
    val displayVolume = WorkoutUnitConverter.kgToDisplay(uiState.liveVolumeKg, uiState.unitSystem)

    WatchCard(modifier = Modifier.testTag("card_strength_header")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (exercise != null) {
                    MetricPill(label = exercise.muscleGroup, accentColor = colors.metricSpo2)
                    if (!exercise.targetMuscle.isNullOrBlank()) {
                        MetricPill(label = exercise.targetMuscle, accentColor = colors.textSecondary)
                    }
                }
            }
            Text(
                text = stringResource(
                    R.string.strength_volume_label,
                    StrengthProgressionHelper.formatDecimal(displayVolume),
                    unitSuffix
                ),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.metricEnergy,
                modifier = Modifier.testTag("txt_live_volume")
            )
        }

        if (!exercise?.machineNotes.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = exercise?.machineNotes.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }

        if (!exercise?.formCues.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.bgElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = stringResource(R.string.strength_form_cues_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.metricSpo2
                    )
                    Text(
                        text = exercise?.formCues.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        uiState.lastTimeSummary?.let { summary ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.strength_last_time_label, summary.formattedSummary),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textSecondary,
                modifier = Modifier.testTag("txt_last_time")
            )
            summary.progressionHint?.let { hint ->
                Spacer(modifier = Modifier.height(4.dp))
                MetricPill(
                    label = stringResource(
                        R.string.strength_progression_hint,
                        hint.workingSetsCount,
                        hint.targetRepsMax,
                        hint.suggestedIncrementDisplay,
                        hint.unitSuffix
                    ),
                    accentColor = colors.metricHrv,
                    modifier = Modifier.testTag("pill_progression_hint")
                )
            }
        }

        uiState.validDemoUrl?.let { demoUrl ->
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onWatchDemoClick(demoUrl) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_watch_form_demo")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = colors.metricSpo2
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.strength_watch_demo_btn))
            }
        }
    }
}

@Suppress("LongMethod", "LongParameterList")
@Composable
private fun StrengthSetRowCard(
    set: WorkoutSetEntity,
    unitSystem: String,
    unitSuffix: String,
    weightBasis: String,
    weightStep: Double,
    onCycleSetType: () -> Unit,
    onStepWeight: (Double) -> Unit,
    onUpdateWeightDisplay: (Double) -> Unit,
    onStepReps: (Int) -> Unit,
    onUpdateReps: (Int?) -> Unit,
    onStepDuration: (Int) -> Unit,
    onToggleTimedMode: () -> Unit,
    onUpdateRpe: (Double?) -> Unit,
    onUpdateNotes: (String) -> Unit,
    onToggleComplete: () -> Unit,
    onDeleteSet: () -> Unit
) {
    val colors = WatchTheme.colors
    val isCompleted = set.completedTsUtc != null
    val isTimed = set.durationSec != null && set.reps == null
    var expandedExtras by remember { mutableStateOf(false) }

    val displayWeight = WorkoutUnitConverter.kgToDisplay(set.weightKg, unitSystem)
    var weightText by remember(set.clientUuid, displayWeight) {
        mutableStateOf(StrengthProgressionHelper.formatDecimal(displayWeight))
    }
    var repsText by remember(set.clientUuid, set.reps) {
        mutableStateOf((set.reps ?: 0).toString())
    }
    var rpeText by remember(set.clientUuid, set.rpe) {
        mutableStateOf(set.rpe?.let { StrengthProgressionHelper.formatDecimal(it) }.orEmpty())
    }
    var noteText by remember(set.clientUuid, set.notes) {
        mutableStateOf(set.notes)
    }

    val weightUnitLabel = if (weightBasis == WeightBasis.PER_HAND.wireValue) {
        stringResource(R.string.strength_weight_per_hand, unitSuffix)
    } else {
        unitSuffix
    }

    WatchCard(
        modifier = Modifier.testTag("card_set_${set.setNumber}"),
        borderColor = if (isCompleted) colors.metricHrv else colors.borderSubtle
    ) {
        SetRowHeader(
            setNumber = set.setNumber,
            setType = set.setType,
            isTimed = isTimed,
            isCompleted = isCompleted,
            expandedExtras = expandedExtras,
            onCycleSetType = onCycleSetType,
            onToggleTimedMode = onToggleTimedMode,
            onToggleExpand = { expandedExtras = !expandedExtras },
            onToggleComplete = onToggleComplete
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SetWeightStepper(
                weightText = weightText,
                weightUnitLabel = weightUnitLabel,
                weightStep = weightStep,
                onStepWeight = onStepWeight,
                onWeightTextChange = { raw ->
                    weightText = raw
                    raw.toDoubleOrNull()?.let { onUpdateWeightDisplay(it) }
                },
                modifier = Modifier.weight(1f)
            )
            SetPerformanceStepper(
                isTimed = isTimed,
                durationSec = set.durationSec ?: 0,
                repsText = repsText,
                onStepDuration = onStepDuration,
                onStepReps = onStepReps,
                onRepsTextChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }
                    repsText = filtered
                    onUpdateReps(filtered.toIntOrNull())
                },
                modifier = Modifier.weight(1f)
            )
        }

        if (expandedExtras) {
            Spacer(modifier = Modifier.height(8.dp))
            SetExtrasRow(
                rpeText = rpeText,
                noteText = noteText,
                onRpeChange = { raw ->
                    rpeText = raw
                    onUpdateRpe(raw.toDoubleOrNull())
                },
                onNoteChange = { raw ->
                    noteText = raw
                    onUpdateNotes(raw)
                },
                onDeleteSet = onDeleteSet
            )
        }
    }
}

@Composable
private fun SetRowHeader(
    setNumber: Int,
    setType: String,
    isTimed: Boolean,
    isCompleted: Boolean,
    expandedExtras: Boolean,
    onCycleSetType: () -> Unit,
    onToggleTimedMode: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleComplete: () -> Unit
) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.strength_set_number, setNumber),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold
                ),
                color = colors.textPrimary
            )
            MetricPill(
                label = setTypeLabel(setType),
                accentColor = when (setType) {
                    "warmup" -> colors.textSecondary
                    "drop" -> colors.metricEnergy
                    "failure" -> colors.metricHr
                    else -> colors.metricSpo2
                },
                modifier = Modifier
                    .clickable(onClick = onCycleSetType)
                    .testTag("chip_set_type_$setNumber")
            )
            TextButton(
                onClick = onToggleTimedMode,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (isTimed) {
                        stringResource(R.string.strength_mode_timed)
                    } else {
                        stringResource(R.string.strength_mode_reps)
                    },
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleExpand) {
                Icon(
                    imageVector = if (expandedExtras) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.textSecondary
                )
            }
            FilledTonalIconButton(
                onClick = onToggleComplete,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (isCompleted) colors.metricHrv else colors.bgElevated,
                    contentColor = if (isCompleted) colors.bgCanvas else colors.textPrimary
                ),
                modifier = Modifier.testTag("btn_complete_set_$setNumber")
            ) {
                Icon(imageVector = Icons.Rounded.Check, contentDescription = stringResource(R.string.action_done))
            }
        }
    }
}

@Composable
private fun SetWeightStepper(
    weightText: String,
    weightUnitLabel: String,
    weightStep: Double,
    onStepWeight: (Double) -> Unit,
    onWeightTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = { onStepWeight(-weightStep) }) {
            Icon(Icons.Rounded.Remove, contentDescription = null, tint = colors.textSecondary)
        }
        OutlinedTextField(
            value = weightText,
            onValueChange = onWeightTextChange,
            label = { Text(text = weightUnitLabel, maxLines = 1) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = { onStepWeight(weightStep) }) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.textSecondary)
        }
    }
}

@Composable
private fun SetPerformanceStepper(
    isTimed: Boolean,
    durationSec: Int,
    repsText: String,
    onStepDuration: (Int) -> Unit,
    onStepReps: (Int) -> Unit,
    onRepsTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (isTimed) {
            IconButton(onClick = { onStepDuration(-5) }) {
                Icon(Icons.Rounded.Remove, contentDescription = null, tint = colors.textSecondary)
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.strength_duration_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Text(
                    text = StrengthProgressionHelper.formatDurationMmSs(durationSec),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary
                )
            }
            IconButton(onClick = { onStepDuration(5) }) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.textSecondary)
            }
        } else {
            IconButton(onClick = { onStepReps(-1) }) {
                Icon(Icons.Rounded.Remove, contentDescription = null, tint = colors.textSecondary)
            }
            OutlinedTextField(
                value = repsText,
                onValueChange = onRepsTextChange,
                label = { Text(text = stringResource(R.string.strength_reps_label), maxLines = 1) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onStepReps(1) }) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun SetExtrasRow(
    rpeText: String,
    noteText: String,
    onRpeChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onDeleteSet: () -> Unit
) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = rpeText,
            onValueChange = onRpeChange,
            label = { Text(text = stringResource(R.string.strength_rpe_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.width(88.dp)
        )
        OutlinedTextField(
            value = noteText,
            onValueChange = onNoteChange,
            label = { Text(text = stringResource(R.string.strength_note_label)) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onDeleteSet) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.exercise_delete_btn),
                tint = colors.metricHr
            )
        }
    }
}

@Composable
private fun setTypeLabel(setType: String): String = when (setType) {
    "warmup" -> stringResource(R.string.strength_set_type_warmup)
    "drop" -> stringResource(R.string.strength_set_type_drop)
    "failure" -> stringResource(R.string.strength_set_type_failure)
    else -> stringResource(R.string.strength_set_type_working)
}
