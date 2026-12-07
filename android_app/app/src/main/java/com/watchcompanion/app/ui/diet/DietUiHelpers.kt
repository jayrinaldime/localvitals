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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.domain.AlertPolarity
import com.watchcompanion.app.domain.GoalType
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.NutritionGoalCalculator
import com.watchcompanion.app.ui.theme.WatchTheme

@Composable
fun goalTypeLabel(goalType: GoalType): String = when (goalType) {
    GoalType.FAT_LOSS -> stringResource(R.string.diet_goal_fat_loss)
    GoalType.LEAN_BULK -> stringResource(R.string.diet_goal_lean_bulk)
    GoalType.RECOMP -> stringResource(R.string.diet_goal_recomp)
    GoalType.MAINTENANCE -> stringResource(R.string.diet_goal_maintenance)
    GoalType.PERFORMANCE -> stringResource(R.string.diet_goal_performance)
}

@Composable
fun mealSlotLabel(slot: MealSlot): String = when (slot) {
    MealSlot.BREAKFAST -> stringResource(R.string.diet_meal_breakfast)
    MealSlot.LUNCH -> stringResource(R.string.diet_meal_lunch)
    MealSlot.PRE_WORKOUT -> stringResource(R.string.diet_meal_pre_workout)
    MealSlot.POST_WORKOUT -> stringResource(R.string.diet_meal_post_workout)
    MealSlot.DINNER -> stringResource(R.string.diet_meal_dinner)
    MealSlot.SNACK -> stringResource(R.string.diet_meal_snack)
}

@Composable
fun mealSourceLabel(source: String): String = when (source.lowercase()) {
    "smart_picker" -> stringResource(R.string.diet_source_smart)
    "combo" -> stringResource(R.string.diet_source_combo)
    "barcode", "open_food_facts" -> stringResource(R.string.diet_source_barcode)
    "ocr" -> stringResource(R.string.diet_source_ocr)
    "photo" -> stringResource(R.string.diet_source_photo)
    "vision_ai" -> stringResource(R.string.diet_source_ai_text)
    else -> stringResource(R.string.diet_source_manual)
}

@Composable
fun alertPolarityLabel(polarity: AlertPolarity): String = when (polarity) {
    AlertPolarity.ON_TRACK -> stringResource(R.string.diet_alert_on_track)
    AlertPolarity.OVER_CUT -> stringResource(R.string.diet_alert_over_cut)
    AlertPolarity.UNDER_CUT -> stringResource(R.string.diet_alert_under_cut)
    AlertPolarity.UNDER_BULK -> stringResource(R.string.diet_alert_under_bulk)
    AlertPolarity.OVER_BULK -> stringResource(R.string.diet_alert_over_bulk)
    AlertPolarity.ABOVE_BAND -> stringResource(R.string.diet_alert_above_band)
    AlertPolarity.BELOW_BAND -> stringResource(R.string.diet_alert_below_band)
    AlertPolarity.NO_GOAL -> stringResource(R.string.diet_alert_no_goal)
}

@Composable
fun alertPolarityColor(polarity: AlertPolarity): Color {
    val colors = WatchTheme.colors
    return when (polarity) {
        AlertPolarity.ON_TRACK -> colors.metricHrv
        AlertPolarity.OVER_CUT -> colors.metricHr
        AlertPolarity.UNDER_CUT,
        AlertPolarity.UNDER_BULK,
        AlertPolarity.OVER_BULK,
        AlertPolarity.ABOVE_BAND,
        AlertPolarity.BELOW_BAND -> colors.metricSteps
        AlertPolarity.NO_GOAL -> colors.textMuted
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NutritionGoalsSheet(
    uiState: DietTodayUiState,
    onDismiss: () -> Unit,
    onSave: (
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
    ) -> Unit
) {
    var selectedGoal by remember(uiState.goal) { mutableStateOf(uiState.goalType) }
    var rateText by remember(uiState.goal) { mutableStateOf(uiState.goal.targetRateKgPerWeek.toString()) }
    var bfText by remember(uiState.goal) { mutableStateOf(uiState.goal.targetBodyFatPct?.toString().orEmpty()) }
    var kcalText by remember(uiState.goal) { mutableStateOf(uiState.goal.targetKcal.toInt().toString()) }
    var proteinText by remember(uiState.goal) { mutableStateOf(uiState.goal.targetProteinG.toInt().toString()) }
    var carbsText by remember(uiState.goal) { mutableStateOf(uiState.goal.targetCarbsG?.toInt()?.toString().orEmpty()) }
    var fatText by remember(uiState.goal) { mutableStateOf(uiState.goal.targetFatG?.toInt()?.toString().orEmpty()) }
    var eatbackPct by remember(uiState.goal) { mutableIntStateOf(uiState.goal.workoutEatbackPct) }
    var waterText by remember(uiState.goal) { mutableStateOf(uiState.goal.waterGoalMl.toString()) }
    var autoTagAlcohol by remember(uiState.autoTagAlcoholEnabled) {
        mutableStateOf(uiState.autoTagAlcoholEnabled)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("sheet_nutrition_goals"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.diet_goals_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GoalType.entries.forEach { gt ->
                    FilterChip(
                        selected = selectedGoal == gt,
                        onClick = { selectedGoal = gt },
                        label = { Text(goalTypeLabel(gt)) },
                        modifier = Modifier.testTag("goal_chip_${gt.wireValue}")
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    val age = uiState.profileBirthYear?.let {
                        (uiState.todayDate.year - it).takeIf { a -> a in 10..120 }
                    }
                    val calc = NutritionGoalCalculator.computeDefaultNutritionGoal(
                        weightKg = uiState.profileWeightKg,
                        heightCm = uiState.profileHeightCm,
                        ageYears = age,
                        sex = uiState.profileSex,
                        goalType = selectedGoal,
                        workoutEatbackPct = eatbackPct
                    )
                    rateText = calc.targetRateKgPerWeek.toString()
                    kcalText = calc.targetKcal.toInt().toString()
                    proteinText = calc.targetProteinG.toInt().toString()
                    carbsText = calc.targetCarbsG.toInt().toString()
                    fatText = calc.targetFatG.toInt().toString()
                    waterText = calc.waterGoalMl.toString()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.diet_goals_auto_calc_btn))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text(stringResource(R.string.diet_goals_rate_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = bfText,
                    onValueChange = { bfText = it },
                    label = { Text(stringResource(R.string.diet_goals_bf_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = kcalText,
                    onValueChange = { kcalText = it },
                    label = { Text(stringResource(R.string.diet_goals_kcal_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = proteinText,
                    onValueChange = { proteinText = it },
                    label = { Text(stringResource(R.string.diet_goals_protein_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = carbsText,
                    onValueChange = { carbsText = it },
                    label = { Text(stringResource(R.string.diet_goals_carbs_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = fatText,
                    onValueChange = { fatText = it },
                    label = { Text(stringResource(R.string.diet_goals_fat_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = stringResource(R.string.diet_goals_eatback_label),
                style = MaterialTheme.typography.labelLarge
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = eatbackPct == 0,
                    onClick = { eatbackPct = 0 },
                    label = { Text(stringResource(R.string.diet_eatback_fixed)) }
                )
                FilterChip(
                    selected = eatbackPct == 50,
                    onClick = { eatbackPct = 50 },
                    label = { Text(stringResource(R.string.diet_eatback_half)) }
                )
            }

            OutlinedTextField(
                value = waterText,
                onValueChange = { waterText = it },
                label = { Text(stringResource(R.string.diet_goals_water_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.diet_goals_alcohol_autotag),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = autoTagAlcohol,
                    onCheckedChange = { autoTagAlcohol = it }
                )
            }

            Button(
                onClick = {
                    val kcal = kcalText.toDoubleOrNull() ?: uiState.goal.targetKcal
                    val protein = proteinText.toDoubleOrNull() ?: uiState.goal.targetProteinG
                    val rate = rateText.toDoubleOrNull() ?: uiState.goal.targetRateKgPerWeek
                    val bf = bfText.toDoubleOrNull()?.takeIf { it in 3.0..60.0 }
                    val carbs = carbsText.toDoubleOrNull()
                    val fat = fatText.toDoubleOrNull()
                    val water = waterText.toIntOrNull() ?: uiState.goal.waterGoalMl
                    onSave(selectedGoal, rate, bf, kcal, protein, carbs, fat, eatbackPct, water, autoTagAlcohol)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_save_nutrition_goals")
            ) {
                Text(stringResource(R.string.diet_goals_save_btn))
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun SaveMealAsComboDialog(initialName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.diet_save_combo_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.diet_combo_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name.trim())
                        onDismiss()
                    }
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditMealEntrySheet(
    entry: MealEntryEntity,
    onDismiss: () -> Unit,
    onSave: (quantityMult: Double, slot: MealSlot) -> Unit,
    onDelete: () -> Unit
) {
    var mult by remember(entry) { mutableStateOf(entry.quantityMult.toString()) }
    var slot by remember(entry) { mutableStateOf(MealSlot.fromWire(entry.mealType)) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.diet_edit_entry_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(text = entry.name, style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = mult,
                onValueChange = { mult = it },
                label = { Text(entry.servingLabel) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MealSlot.entries.forEach { s ->
                    FilterChip(
                        selected = slot == s,
                        onClick = { slot = s },
                        label = { Text(mealSlotLabel(s)) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        onDelete()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.diet_delete_entry))
                }
                Button(
                    onClick = {
                        val parsed = mult.toDoubleOrNull()?.takeIf { it > 0.0 } ?: entry.quantityMult
                        onSave(parsed, slot)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
