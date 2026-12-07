package com.watchcompanion.app.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.domain.WorkoutGoal
import com.watchcompanion.app.domain.WorkoutType
import com.watchcompanion.app.domain.WorkoutUnitConverter
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutPlanBuilderScreen(
    uiState: WorkoutPlanUiState,
    onBackClick: () -> Unit,
    onNameChange: (String) -> Unit,
    onWorkoutTypeChange: (WorkoutType) -> Unit,
    onGoalChange: (WorkoutGoal) -> Unit,
    onGoalDescriptionChange: (String) -> Unit,
    onShowExercisePicker: (Boolean) -> Unit,
    onAddExercise: (WorkoutExerciseEntity) -> Unit,
    onUpdateItem: (Int, (PlanItemDraft) -> PlanItemDraft) -> Unit,
    onMoveItemUp: (Int) -> Unit,
    onMoveItemDown: (Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
    onSavePlan: () -> Unit,
    onDeletePlan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val weightUnit = WorkoutUnitConverter.weightUnitSuffix(uiState.unitSystem)

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("screen_plan_builder")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(android.R.string.cancel),
                        tint = colors.textPrimary
                    )
                }
                Text(
                    text = stringResource(
                        if (uiState.isEditing) R.string.plan_builder_edit_title else R.string.plan_builder_new_title
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }
            if (uiState.isEditing) {
                TextButton(onClick = onDeletePlan) {
                    Text(
                        text = stringResource(R.string.plan_delete_btn),
                        color = colors.stressHigh
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "plan_meta") {
                PlanMetaCard(
                    uiState = uiState,
                    onNameChange = onNameChange,
                    onWorkoutTypeChange = onWorkoutTypeChange,
                    onGoalChange = onGoalChange,
                    onGoalDescriptionChange = onGoalDescriptionChange
                )
            }

            item(key = "items_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.plan_items_title, uiState.items.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    OutlinedButton(
                        onClick = { onShowExercisePicker(true) },
                        modifier = Modifier.testTag("btn_plan_add_exercise")
                    ) {
                        Text(text = stringResource(R.string.plan_add_exercise_btn))
                    }
                }
            }

            if (uiState.items.isEmpty()) {
                item(key = "empty_items") {
                    WatchCard {
                        Text(
                            text = stringResource(R.string.plan_empty_items),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                }
            } else {
                itemsIndexed(uiState.items, key = { _, item -> item.clientUuid }) { index, item ->
                    PlanItemDraftCard(
                        index = index,
                        total = uiState.items.size,
                        item = item,
                        weightUnit = weightUnit,
                        onUpdate = { transform -> onUpdateItem(index, transform) },
                        onMoveUp = { onMoveItemUp(index) },
                        onMoveDown = { onMoveItemDown(index) },
                        onRemove = { onRemoveItem(index) }
                    )
                }
            }

            item(key = "save_plan_btn") {
                Button(
                    onClick = onSavePlan,
                    enabled = uiState.name.isNotBlank() && !uiState.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_save_plan"),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy)
                ) {
                    Text(text = stringResource(R.string.plan_save_btn))
                }
            }
        }
    }

    if (uiState.showExercisePicker) {
        ModalBottomSheet(
            onDismissRequest = { onShowExercisePicker(false) },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.bgSurface
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(uiState.availableExercises, key = { it.clientUuid }) { ex ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAddExercise(ex) },
                        shape = RoundedCornerShape(12.dp),
                        color = colors.bgElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = ex.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "${ex.muscleGroup} · ${ex.equipmentType}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanMetaCard(
    uiState: WorkoutPlanUiState,
    onNameChange: (String) -> Unit,
    onWorkoutTypeChange: (WorkoutType) -> Unit,
    onGoalChange: (WorkoutGoal) -> Unit,
    onGoalDescriptionChange: (String) -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        OutlinedTextField(
            value = uiState.name,
            onValueChange = onNameChange,
            label = { Text(text = stringResource(R.string.plan_field_name)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("input_plan_name")
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.plan_field_type),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WorkoutType.entries.forEach { type ->
                FilterChip(
                    selected = uiState.workoutType == type,
                    onClick = { onWorkoutTypeChange(type) },
                    label = { Text(text = type.wireValue.replaceFirstChar { it.uppercase() }) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.plan_field_goal),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WorkoutGoal.entries.forEach { goal ->
                FilterChip(
                    selected = uiState.goal == goal,
                    onClick = { onGoalChange(goal) },
                    label = { Text(text = goal.wireValue.replace('_', ' ')) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = uiState.goalDescription,
            onValueChange = onGoalDescriptionChange,
            label = { Text(text = stringResource(R.string.plan_field_why)) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PlanItemDraftCard(
    index: Int,
    total: Int,
    item: PlanItemDraft,
    weightUnit: String,
    onUpdate: ((PlanItemDraft) -> PlanItemDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${index + 1}. ${item.exerciseName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "${item.muscleGroup} · ${item.equipmentType}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }
            Row {
                IconButton(onClick = onMoveUp, enabled = index > 0) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = null, tint = colors.textSecondary)
                }
                IconButton(onClick = onMoveDown, enabled = index < total - 1) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = null, tint = colors.textSecondary)
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = colors.stressHigh)
                }
            }
        }
        OutlinedTextField(
            value = item.purpose,
            onValueChange = { text -> onUpdate { it.copy(purpose = text) } },
            label = { Text(text = stringResource(R.string.plan_item_purpose)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (item.isCardio) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = item.targetDurationMin.toString(),
                    onValueChange = { v ->
                        val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                        onUpdate { it.copy(targetDurationMin = parsed) }
                    },
                    label = { Text(text = stringResource(R.string.plan_item_duration_min)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = item.targetDistanceM,
                    onValueChange = { v -> onUpdate { it.copy(targetDistanceM = v.filter { c -> c.isDigit() }) } },
                    label = { Text(text = stringResource(R.string.plan_item_distance_m)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = item.targetHrZone?.toString().orEmpty(),
                    onValueChange = { v ->
                        val z = v.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 5)
                        onUpdate { it.copy(targetHrZone = z) }
                    },
                    label = { Text(text = stringResource(R.string.plan_item_hr_zone)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = item.targetSets.toString(),
                    onValueChange = { v ->
                        val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                        onUpdate { it.copy(targetSets = parsed) }
                    },
                    label = { Text(text = stringResource(R.string.plan_item_sets)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = item.targetRepsMin.toString(),
                    onValueChange = { v ->
                        val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                        onUpdate { it.copy(targetRepsMin = parsed) }
                    },
                    label = { Text(text = stringResource(R.string.plan_item_reps_min)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = item.targetRepsMax.toString(),
                    onValueChange = { v ->
                        val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                        onUpdate { it.copy(targetRepsMax = parsed) }
                    },
                    label = { Text(text = stringResource(R.string.plan_item_reps_max)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = item.targetWeightDisplay,
                    onValueChange = { v -> onUpdate { it.copy(targetWeightDisplay = v) } },
                    label = { Text(text = stringResource(R.string.plan_item_weight, weightUnit)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = item.restSec.toString(),
                    onValueChange = { v ->
                        val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 0
                        onUpdate { it.copy(restSec = parsed) }
                    },
                    label = { Text(text = stringResource(R.string.plan_item_rest_sec)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
