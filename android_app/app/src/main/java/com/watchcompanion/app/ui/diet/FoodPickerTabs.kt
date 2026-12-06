package com.watchcompanion.app.ui.diet

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.domain.DietAnalyticsCalculator
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.RankedFoodItem
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import kotlin.math.roundToInt

private val MULTIPLIER_PRESETS = listOf(0.5, 1.0, 1.5, 2.0)

@Composable
fun SmartPickerTab(
    uiState: FoodPickerUiState,
    onToggleFavoritesOnly: () -> Unit,
    onSetMultiplier: (String, Double) -> Unit,
    onSetCustomGrams: (FoodItemEntity, Double) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onLogFoodItem: (FoodItemEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = uiState.favoritesOnly,
            onClick = onToggleFavoritesOnly,
            label = { Text(stringResource(R.string.diet_picker_favorites_chip)) },
            modifier = Modifier.testTag("chip_favorites_filter")
        )

        if (uiState.rankedFoods.isEmpty()) {
            WatchCard {
                Text(
                    text = stringResource(R.string.diet_picker_empty_smart),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.rankedFoods, key = { it.item.clientUuid }) { ranked ->
                    SmartFoodCard(
                        ranked = ranked,
                        selectedMultiplier = uiState.selectedMultipliers[ranked.item.clientUuid] ?: 1.0,
                        onSetMultiplier = { m -> onSetMultiplier(ranked.item.clientUuid, m) },
                        onSetCustomGrams = { g -> onSetCustomGrams(ranked.item, g) },
                        onToggleFavorite = { onToggleFavorite(ranked.item.clientUuid) },
                        onAddClick = { onLogFoodItem(ranked.item) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartFoodCard(
    ranked: RankedFoodItem,
    selectedMultiplier: Double,
    onSetMultiplier: (Double) -> Unit,
    onSetCustomGrams: (Double) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddClick: () -> Unit
) {
    val colors = WatchTheme.colors
    val item = ranked.item
    val scaled = DietAnalyticsCalculator.scaleFoodNutrition(item, selectedMultiplier)
    var gramsText by remember(item.clientUuid) { mutableStateOf("") }

    WatchCard(
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("smart_food_card_${item.clientUuid}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (item.brand.isNotBlank()) "${item.name} · ${item.brand}" else item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${scaled.kcal.roundToInt()} kcal · P ${scaled.proteinG?.roundToInt() ?: 0}g · " +
                        "C ${scaled.carbsG?.roundToInt() ?: 0}g · F ${scaled.fatG?.roundToInt() ?: 0}g",
                    style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                    color = colors.textSecondary
                )
                if (ranked.timesLogged > 0) {
                    Text(
                        text = stringResource(R.string.diet_picker_times_logged_format, ranked.timesLogged),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.metricEnergy
                    )
                }
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.testTag("btn_fav_${item.clientUuid}")
            ) {
                Icon(
                    imageVector = if (item.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                    contentDescription = null,
                    tint = if (item.isFavorite) colors.metricSteps else colors.textMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MULTIPLIER_PRESETS.forEach { preset ->
                val label = if (preset == preset.toInt().toDouble()) "${preset.toInt()}×" else "$preset×"
                FilterChip(
                    selected = selectedMultiplier == preset,
                    onClick = { onSetMultiplier(preset) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("mult_${item.clientUuid}_$preset")
                )
            }
            if ((item.servingGrams ?: 0.0) > 0.0) {
                OutlinedTextField(
                    value = gramsText,
                    onValueChange = { raw ->
                        gramsText = raw
                        raw.toDoubleOrNull()?.takeIf { it > 0.0 }?.let(onSetCustomGrams)
                    },
                    placeholder = { Text(stringResource(R.string.diet_picker_custom_grams_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.width(84.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = onAddClick,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn_add_food_${item.clientUuid}")
        ) {
            Text("${stringResource(R.string.diet_picker_add_btn)} (${scaled.kcal.roundToInt()} kcal)")
        }
    }
}

@Composable
fun CombosPickerTab(
    uiState: FoodPickerUiState,
    onLogCombo: (ComboWithItems) -> Unit,
    onSaveCombo: (String?, String, MealSlot?, List<Pair<String, Double>>) -> Unit,
    onDeleteCombo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    var showBuilder by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = { showBuilder = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn_new_combo")
        ) {
            Text(stringResource(R.string.diet_picker_new_combo_btn))
        }

        if (uiState.combos.isEmpty()) {
            WatchCard {
                Text(
                    text = stringResource(R.string.diet_picker_empty_combos),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.combos, key = { it.combo.clientUuid }) { comboItem ->
                    WatchCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = comboItem.combo.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${comboItem.totalKcal.roundToInt()} kcal · " +
                                        "P ${comboItem.totalProteinG.roundToInt()}g · " +
                                        "${comboItem.items.size} items",
                                    style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                                    color = colors.textSecondary
                                )
                            }
                            IconButton(onClick = { onDeleteCombo(comboItem.combo.clientUuid) }) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = colors.textMuted)
                            }
                        }
                        comboItem.items.forEach { resolved ->
                            Text(
                                text = "• ${resolved.food.name} (${resolved.comboItem.quantityMult}×)",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { onLogCombo(comboItem) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_log_combo_${comboItem.combo.clientUuid}")
                        ) {
                            Text(stringResource(R.string.diet_picker_log_combo_btn))
                        }
                    }
                }
            }
        }
    }

    if (showBuilder) {
        ComboBuilderDialog(
            foods = uiState.allFoods,
            defaultSlot = uiState.selectedSlot,
            onDismiss = { showBuilder = false },
            onSave = { name, items ->
                onSaveCombo(null, name, uiState.selectedSlot, items)
                showBuilder = false
            }
        )
    }
}

@Composable
private fun ComboBuilderDialog(
    foods: List<FoodItemEntity>,
    defaultSlot: MealSlot,
    onDismiss: () -> Unit,
    onSave: (String, List<Pair<String, Double>>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val selected = remember { mutableStateMapOf<String, Double>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(R.string.diet_combo_builder_title)} (${mealSlotLabel(defaultSlot)})") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.diet_combo_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.diet_combo_select_foods),
                    style = MaterialTheme.typography.labelLarge
                )
                foods.take(20).forEach { food ->
                    val checked = selected.containsKey(food.clientUuid)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selected.remove(food.clientUuid) else selected[food.clientUuid] = 1.0
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                if (isChecked) selected[food.clientUuid] = 1.0 else selected.remove(food.clientUuid)
                            }
                        )
                        Text(
                            text = "${food.name} (${food.kcal.roundToInt()} kcal)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank() && selected.isNotEmpty()) {
                        onSave(name.trim(), selected.entries.map { it.key to it.value })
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

@Composable
fun AiTextPickerTab(
    uiState: FoodPickerUiState,
    onInputChange: (String) -> Unit,
    onEstimate: () -> Unit,
    onConfirmLog: (
        name: String,
        servingLabel: String,
        kcal: Double,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = uiState.aiInputText,
            onValueChange = onInputChange,
            label = { Text(stringResource(R.string.diet_ai_prompt_label)) },
            placeholder = { Text(stringResource(R.string.diet_ai_prompt_hint)) },
            minLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_text_input")
        )

        Button(
            onClick = onEstimate,
            enabled = !uiState.isEstimatingAi,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn_estimate_ai")
        ) {
            if (uiState.isEstimatingAi) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.height(18.dp).width(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.diet_ai_estimating))
            } else {
                Text(stringResource(R.string.diet_ai_estimate_btn))
            }
        }

        uiState.aiError?.let { err ->
            val msgRes = when (err) {
                AiEstimateError.NO_SERVER_CONFIGURED -> R.string.diet_ai_err_no_server
                AiEstimateError.OFFLINE_OR_UNREACHABLE -> R.string.diet_ai_err_offline
                AiEstimateError.PROVIDER_UNAVAILABLE -> R.string.diet_ai_err_provider
                AiEstimateError.EMPTY_INPUT -> R.string.diet_ai_err_empty
            }
            WatchCard {
                Text(
                    text = stringResource(msgRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.metricHr,
                    modifier = Modifier.testTag("ai_error_banner")
                )
            }
        }

        uiState.aiEstimate?.let { est ->
            var name by remember(est) { mutableStateOf(est.name) }
            var serving by remember(est) { mutableStateOf(est.servingSizeLabel) }
            var kcal by remember(est) { mutableStateOf(est.kcal.roundToInt().toString()) }
            var protein by remember(est) { mutableStateOf(est.proteinG?.roundToInt()?.toString().orEmpty()) }
            var carbs by remember(est) { mutableStateOf(est.carbsG?.roundToInt()?.toString().orEmpty()) }
            var fat by remember(est) { mutableStateOf(est.fatG?.roundToInt()?.toString().orEmpty()) }

            WatchCard(modifier = Modifier.testTag("ai_confirm_card")) {
                Text(
                    text = stringResource(R.string.diet_ai_confirm_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.diet_manual_name_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = serving,
                    onValueChange = { serving = it },
                    label = { Text(stringResource(R.string.diet_manual_serving_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = kcal,
                        onValueChange = { kcal = it },
                        label = { Text(stringResource(R.string.diet_manual_kcal_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = protein,
                        onValueChange = { protein = it },
                        label = { Text(stringResource(R.string.diet_macro_protein)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = carbs,
                        onValueChange = { carbs = it },
                        label = { Text(stringResource(R.string.diet_macro_carbs)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = fat,
                        onValueChange = { fat = it },
                        label = { Text(stringResource(R.string.diet_macro_fat)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val k = kcal.toDoubleOrNull() ?: est.kcal
                        onConfirmLog(
                            name.ifBlank { est.name },
                            serving.ifBlank { est.servingSizeLabel },
                            k,
                            protein.toDoubleOrNull(),
                            carbs.toDoubleOrNull(),
                            fat.toDoubleOrNull()
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_confirm_ai_log")
                ) {
                    Text(stringResource(R.string.diet_manual_log_btn))
                }
            }
        }
    }
}

@Composable
fun ManualEntryPickerTab(
    onLogManual: (
        name: String,
        servingLabel: String,
        servingGrams: Double?,
        kcal: Double,
        proteinG: Double?,
        carbsG: Double?,
        fatG: Double?,
        fiberG: Double?,
        sugarG: Double?,
        sodiumMg: Double?,
        alcoholKcal: Double?,
        saveToCatalog: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var name by remember { mutableStateOf("") }
    var servingLabel by remember { mutableStateOf("1 serving") }
    var servingGrams by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var showExtended by remember { mutableStateOf(false) }
    var fiber by remember { mutableStateOf("") }
    var sugar by remember { mutableStateOf("") }
    var sodium by remember { mutableStateOf("") }
    var alcohol by remember { mutableStateOf("") }
    var saveToCatalog by remember { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.diet_manual_name_label)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_name_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = servingLabel,
                onValueChange = { servingLabel = it },
                label = { Text(stringResource(R.string.diet_manual_serving_label)) },
                singleLine = true,
                modifier = Modifier.weight(1.3f)
            )
            OutlinedTextField(
                value = servingGrams,
                onValueChange = { servingGrams = it },
                label = { Text(stringResource(R.string.diet_manual_serving_grams_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedTextField(
            value = kcal,
            onValueChange = { kcal = it },
            label = { Text(stringResource(R.string.diet_manual_kcal_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_kcal_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = protein,
                onValueChange = { protein = it },
                label = { Text(stringResource(R.string.diet_manual_protein_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = carbs,
                onValueChange = { carbs = it },
                label = { Text(stringResource(R.string.diet_manual_carbs_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = fat,
                onValueChange = { fat = it },
                label = { Text(stringResource(R.string.diet_manual_fat_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        TextButton(onClick = { showExtended = !showExtended }) {
            Text(stringResource(R.string.diet_manual_extended_toggle))
        }
        if (showExtended) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = fiber,
                    onValueChange = { fiber = it },
                    label = { Text(stringResource(R.string.diet_manual_fiber_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = sugar,
                    onValueChange = { sugar = it },
                    label = { Text(stringResource(R.string.diet_manual_sugar_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = sodium,
                    onValueChange = { sodium = it },
                    label = { Text(stringResource(R.string.diet_manual_sodium_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = alcohol,
                    onValueChange = { alcohol = it },
                    label = { Text(stringResource(R.string.diet_manual_alcohol_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { saveToCatalog = !saveToCatalog },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = saveToCatalog, onCheckedChange = { saveToCatalog = it })
            Text(
                text = stringResource(R.string.diet_manual_save_catalog),
                style = MaterialTheme.typography.bodySmall
            )
        }

        val parsedKcal = kcal.toDoubleOrNull()
        Button(
            onClick = {
                if (name.isNotBlank() && parsedKcal != null && parsedKcal >= 0.0) {
                    onLogManual(
                        name,
                        servingLabel,
                        servingGrams.toDoubleOrNull(),
                        parsedKcal,
                        protein.toDoubleOrNull(),
                        carbs.toDoubleOrNull(),
                        fat.toDoubleOrNull(),
                        fiber.toDoubleOrNull(),
                        sugar.toDoubleOrNull(),
                        sodium.toDoubleOrNull(),
                        alcohol.toDoubleOrNull(),
                        saveToCatalog
                    )
                }
            },
            enabled = name.isNotBlank() && parsedKcal != null && parsedKcal >= 0.0,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("btn_manual_log")
        ) {
            Text(stringResource(R.string.diet_manual_log_btn))
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
