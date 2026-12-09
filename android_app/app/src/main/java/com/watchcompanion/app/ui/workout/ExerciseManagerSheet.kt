package com.watchcompanion.app.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.domain.EquipmentType
import com.watchcompanion.app.domain.MuscleGroup
import com.watchcompanion.app.domain.WeightBasis
import com.watchcompanion.app.domain.WorkoutUrlValidator
import com.watchcompanion.app.ui.theme.WatchTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseManagerSheet(
    uiState: ExerciseManagerUiState,
    onSearchChange: (String) -> Unit,
    onSelectMuscleFilter: (String?) -> Unit,
    onToggleArchivedVisibility: () -> Unit,
    onImportBeginnerCatalog: () -> Unit,
    onSaveExercise: (ExerciseSaveInput) -> Boolean,
    onToggleArchive: (WorkoutExerciseEntity) -> Unit,
    onDeleteExercise: (WorkoutExerciseEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingExercise by remember { mutableStateOf<WorkoutExerciseEntity?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgSurface
    ) {
        if (isCreating || editingExercise != null) {
            ExerciseEditorContent(
                existing = editingExercise,
                onSave = { input ->
                    val ok = onSaveExercise(input.copy(existingClientUuid = editingExercise?.clientUuid))
                    if (ok) {
                        isCreating = false
                        editingExercise = null
                    }
                    ok
                },
                onToggleArchive = editingExercise?.let { ex ->
                    {
                        onToggleArchive(ex)
                        editingExercise = null
                    }
                },
                onDelete = editingExercise?.let { ex ->
                    {
                        onDeleteExercise(ex)
                        editingExercise = null
                    }
                },
                onCancel = {
                    isCreating = false
                    editingExercise = null
                }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.exercise_mgr_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Button(
                        onClick = { isCreating = true },
                        modifier = Modifier.testTag("btn_new_exercise")
                    ) {
                        Text(text = stringResource(R.string.exercise_mgr_new_btn))
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchChange,
                    label = { Text(text = stringResource(R.string.exercise_mgr_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = uiState.selectedMuscleFilter == null,
                        onClick = { onSelectMuscleFilter(null) },
                        label = { Text(text = stringResource(R.string.exercise_mgr_filter_all)) }
                    )
                    MuscleGroup.entries.forEach { mg ->
                        FilterChip(
                            selected = uiState.selectedMuscleFilter == mg.wireValue,
                            onClick = { onSelectMuscleFilter(mg.wireValue) },
                            label = { Text(text = mg.wireValue.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onImportBeginnerCatalog) {
                        Text(text = stringResource(R.string.exercise_mgr_import_catalog))
                    }
                    TextButton(onClick = onToggleArchivedVisibility) {
                        Text(text = stringResource(R.string.exercise_mgr_show_archived))
                    }
                }
                uiState.lastSeedAddedCount?.let { count ->
                    Text(
                        text = if (count > 0) {
                            stringResource(R.string.exercise_mgr_imported_count, count)
                        } else {
                            stringResource(R.string.exercise_mgr_already_seeded)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.metricHrv
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                val isolateSheetFling = remember {
                    object : NestedScrollConnection {
                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource
                        ): Offset = if (source == NestedScrollSource.SideEffect) available else Offset.Zero

                        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .nestedScroll(isolateSheetFling),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(uiState.exercises, key = { it.clientUuid }) { ex ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingExercise = ex },
                            shape = RoundedCornerShape(12.dp),
                            color = colors.bgElevated,
                            border = BorderStroke(1.dp, colors.borderSubtle)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = ex.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ex.muscleGroup} · ${ex.equipmentType}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary
                                    )
                                }
                                if (ex.formCues.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = ex.formCues,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ExerciseEditorContent(
    existing: WorkoutExerciseEntity?,
    onSave: (ExerciseSaveInput) -> Boolean,
    onToggleArchive: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onCancel: () -> Unit
) {
    val colors = WatchTheme.colors
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var muscleGroup by remember(existing) { mutableStateOf(existing?.muscleGroup ?: MuscleGroup.CHEST.wireValue) }
    var targetMuscle by remember(existing) { mutableStateOf(existing?.targetMuscle.orEmpty()) }
    var equipmentType by remember(existing) {
        mutableStateOf(existing?.equipmentType ?: EquipmentType.MACHINE.wireValue)
    }
    var weightBasis by remember(existing) { mutableStateOf(existing?.weightBasis ?: WeightBasis.TOTAL.wireValue) }
    var machineNotes by remember(existing) { mutableStateOf(existing?.machineNotes.orEmpty()) }
    var formCues by remember(existing) { mutableStateOf(existing?.formCues.orEmpty()) }
    var demoUrl by remember(existing) { mutableStateOf(existing?.demoVideoUrl.orEmpty()) }
    var nameError by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val titleRes = if (existing ==
                null
            ) {
                R.string.exercise_editor_new_title
            } else {
                R.string.exercise_editor_edit_title
            }
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            TextButton(onClick = onCancel) {
                Text(text = stringResource(android.R.string.cancel))
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                nameError = false
            },
            label = { Text(text = stringResource(R.string.exercise_field_name)) },
            isError = nameError,
            supportingText = if (nameError) {
                { Text(text = stringResource(R.string.exercise_err_name_required)) }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        ExerciseChipSelectors(
            muscleGroup = muscleGroup,
            onMuscleGroupChange = { muscleGroup = it },
            equipmentType = equipmentType,
            onEquipmentTypeChange = { equipmentType = it },
            weightBasis = weightBasis,
            onWeightBasisChange = { weightBasis = it }
        )
        OutlinedTextField(
            value = targetMuscle,
            onValueChange = { targetMuscle = it },
            label = { Text(text = stringResource(R.string.exercise_field_target_muscle)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = machineNotes,
            onValueChange = { machineNotes = it },
            label = { Text(text = stringResource(R.string.exercise_field_machine_notes)) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = formCues,
            onValueChange = { formCues = it },
            label = { Text(text = stringResource(R.string.exercise_field_form_cues)) },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = demoUrl,
            onValueChange = {
                demoUrl = it
                urlError = false
            },
            label = { Text(text = stringResource(R.string.exercise_field_demo_url)) },
            isError = urlError,
            supportingText = if (urlError) {
                { Text(text = stringResource(R.string.exercise_err_url_https)) }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = {
                val nOk = name.trim().isNotEmpty()
                val uOk = WorkoutUrlValidator.isValidDemoVideoUrl(demoUrl)
                nameError = !nOk
                urlError = !uOk
                if (nOk && uOk) {
                    onSave(
                        ExerciseSaveInput(
                            name = name,
                            muscleGroup = muscleGroup,
                            targetMuscle = targetMuscle,
                            equipmentType = equipmentType,
                            weightBasis = weightBasis,
                            machineNotes = machineNotes,
                            formCues = formCues,
                            demoVideoUrl = demoUrl
                        )
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = stringResource(R.string.exercise_save_btn))
        }
        ExerciseEditorSecondaryActions(existing = existing, onToggleArchive = onToggleArchive, onDelete = onDelete)
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ExerciseChipSelectors(
    muscleGroup: String,
    onMuscleGroupChange: (String) -> Unit,
    equipmentType: String,
    onEquipmentTypeChange: (String) -> Unit,
    weightBasis: String,
    onWeightBasisChange: (String) -> Unit
) {
    val colors = WatchTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.exercise_field_muscle_group),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MuscleGroup.entries.forEach { mg ->
                FilterChip(
                    selected = muscleGroup == mg.wireValue,
                    onClick = { onMuscleGroupChange(mg.wireValue) },
                    label = { Text(text = mg.wireValue.replaceFirstChar { it.uppercase() }) }
                )
            }
        }
        Text(
            text = stringResource(R.string.exercise_field_equipment),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EquipmentType.entries.forEach { eq ->
                FilterChip(
                    selected = equipmentType == eq.wireValue,
                    onClick = { onEquipmentTypeChange(eq.wireValue) },
                    label = { Text(text = eq.wireValue.replaceFirstChar { it.uppercase() }) }
                )
            }
        }
        Text(
            text = stringResource(R.string.exercise_field_weight_basis),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WeightBasis.entries.forEach { wb ->
                FilterChip(
                    selected = weightBasis == wb.wireValue,
                    onClick = { onWeightBasisChange(wb.wireValue) },
                    label = { Text(text = wb.wireValue.replace('_', ' ')) }
                )
            }
        }
    }
}

@Composable
private fun ExerciseEditorSecondaryActions(
    existing: WorkoutExerciseEntity?,
    onToggleArchive: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val colors = WatchTheme.colors
    if (existing == null) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onToggleArchive != null) {
            OutlinedButton(onClick = onToggleArchive, modifier = Modifier.weight(1f)) {
                val archiveLabelRes = if (existing.isArchived) {
                    R.string.exercise_unarchive_btn
                } else {
                    R.string.exercise_archive_btn
                }
                Text(text = stringResource(archiveLabelRes))
            }
        }
        if (onDelete != null) {
            OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.exercise_delete_btn), color = colors.stressHigh)
            }
        }
    }
}
