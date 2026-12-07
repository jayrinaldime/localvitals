package com.watchcompanion.app.ui.diet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.FoodItemEntity
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.theme.WatchTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FoodPickerScreen(
    uiState: FoodPickerUiState,
    onBackClick: () -> Unit,
    onSelectSlot: (MealSlot) -> Unit,
    onSelectTab: (FoodPickerTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSetMultiplier: (String, Double) -> Unit,
    onSetCustomGrams: (FoodItemEntity, Double) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onLogFoodItem: (FoodItemEntity) -> Unit,
    onLogCombo: (ComboWithItems) -> Unit,
    onSaveCombo: (String?, String, MealSlot?, List<Pair<String, Double>>) -> Unit,
    onDeleteCombo: (String) -> Unit,
    onAiInputTextChange: (String) -> Unit,
    onEstimateWithAi: () -> Unit,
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
        saveToCatalog: Boolean,
        source: String
    ) -> Unit,
    modifier: Modifier = Modifier,
    onOpenScanner: ((MealSlot) -> Unit)? = null
) {
    val colors = WatchTheme.colors
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .testTag("screen_food_picker"),
        containerColor = colors.bgCanvas,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.diet_picker_title),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (onOpenScanner != null) {
                        IconButton(
                            onClick = { onOpenScanner(uiState.selectedSlot) },
                            modifier = Modifier.testTag("picker_open_scanner_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = stringResource(R.string.diet_picker_open_scanner)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bgCanvas)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(MealSlot.entries) { slot ->
                    FilterChip(
                        selected = uiState.selectedSlot == slot,
                        onClick = { onSelectSlot(slot) },
                        label = { Text(mealSlotLabel(slot)) },
                        modifier = Modifier.testTag("picker_slot_${slot.wireValue}")
                    )
                }
            }

            if (uiState.activeTab == FoodPickerTab.SMART || uiState.activeTab == FoodPickerTab.COMBOS) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text(stringResource(R.string.diet_picker_search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("picker_search_input")
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val tabs = listOf(
                    FoodPickerTab.SMART to R.string.diet_picker_tab_smart,
                    FoodPickerTab.COMBOS to R.string.diet_picker_tab_combos,
                    FoodPickerTab.AI_TEXT to R.string.diet_picker_tab_ai_text,
                    FoodPickerTab.MANUAL to R.string.diet_picker_tab_manual
                )
                tabs.forEachIndexed { index, (tab, labelRes) ->
                    SegmentedButton(
                        selected = uiState.activeTab == tab,
                        onClick = { onSelectTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                        modifier = Modifier.testTag("picker_tab_${tab.name.lowercase()}")
                    ) {
                        Text(stringResource(labelRes), maxLines = 1)
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            when (uiState.activeTab) {
                FoodPickerTab.SMART -> SmartPickerTab(
                    uiState = uiState,
                    onToggleFavoritesOnly = onToggleFavoritesOnly,
                    onSetMultiplier = onSetMultiplier,
                    onSetCustomGrams = onSetCustomGrams,
                    onToggleFavorite = onToggleFavorite,
                    onLogFoodItem = { item ->
                        onLogFoodItem(item)
                        onBackClick()
                    },
                    modifier = Modifier.weight(1f)
                )

                FoodPickerTab.COMBOS -> CombosPickerTab(
                    uiState = uiState,
                    onLogCombo = { combo ->
                        onLogCombo(combo)
                        onBackClick()
                    },
                    onSaveCombo = onSaveCombo,
                    onDeleteCombo = onDeleteCombo,
                    modifier = Modifier.weight(1f)
                )

                FoodPickerTab.AI_TEXT -> AiTextPickerTab(
                    uiState = uiState,
                    onInputChange = onAiInputTextChange,
                    onEstimate = onEstimateWithAi,
                    onConfirmLog = { name, serving, kcal, p, c, f ->
                        onLogManual(
                            name, serving, null, kcal, p, c, f,
                            null, null, null, null, true, "vision_ai"
                        )
                        onBackClick()
                    },
                    modifier = Modifier.weight(1f)
                )

                FoodPickerTab.MANUAL -> ManualEntryPickerTab(
                    onLogManual = { name, label, grams, kcal, p, c, f, fib, sug, sod, alc, save ->
                        onLogManual(name, label, grams, kcal, p, c, f, fib, sug, sod, alc, save, "manual")
                        onBackClick()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
