package com.watchcompanion.app.ui.diet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.MealEntryEntity
import com.watchcompanion.app.data.local.entity.PendingMealPhotoEntity
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.domain.UnitSystem
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.io.File
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun DietTodayContent(
    uiState: DietTodayUiState,
    onToggleEatback: () -> Unit,
    onAddWater: () -> Unit,
    onCopyYesterday: (MealSlot) -> Unit,
    onOpenFoodPicker: (MealSlot, FoodPickerTab) -> Unit,
    onUpdateMealEntry: (clientUuid: String, quantityMult: Double, slot: MealSlot) -> Unit,
    onDeleteMealEntry: (clientUuid: String) -> Unit,
    onSaveMealAsCombo: (MealSlot, String) -> Unit,
    onSaveNutritionGoal: (
        goalType: com.watchcompanion.app.domain.GoalType,
        targetRateKgPerWeek: Double,
        targetBodyFatPct: Double?,
        targetKcal: Double,
        targetProteinG: Double,
        targetCarbsG: Double?,
        targetFatG: Double?,
        workoutEatbackPct: Int,
        waterGoalMl: Int,
        autoTagAlcohol: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier,
    onOpenScanner: (MealSlot, ScannerMode) -> Unit = { _, _ -> },
    onUpdatePendingGroupSlot: (String, MealSlot) -> Unit = { _, _ -> },
    onUpdatePendingGroupTime: (String, Int, Int) -> Unit = { _, _, _ -> },
    onDiscardMealPhoto: (String) -> Unit = {},
    photoFileFor: (String) -> File? = { null }
) {
    var showGoalsSheet by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<MealEntryEntity?>(null) }
    var selectedPendingGroup by remember { mutableStateOf<PendingMealGroup?>(null) }
    var comboDialogSlot by remember { mutableStateOf<MealSlot?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val visibleSlots = remember(uiState.entriesBySlot, uiState.pendingGroupsBySlot) {
        MealSlot.entries.filter { slot ->
            slot.isCoreSlot ||
                uiState.entriesBySlot[slot].orEmpty().isNotEmpty() ||
                uiState.pendingGroupsBySlot[slot].orEmpty().isNotEmpty()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("diet_today_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero_card") {
                DietHeroCard(
                    uiState = uiState,
                    onOpenGoals = { showGoalsSheet = true },
                    onToggleEatback = onToggleEatback
                )
            }
            item(key = "goal_summary_card") {
                DailyGoalSummaryCard(uiState = uiState)
            }
            item(key = "quick_actions") {
                DietQuickActionsRow(
                    onSnapScan = { onOpenScanner(MealSlot.LUNCH, ScannerMode.BARCODE) },
                    onOneTap = { onOpenFoodPicker(MealSlot.LUNCH, FoodPickerTab.SMART) }
                )
            }
            item(key = "hydration_bar") {
                HydrationBarCard(
                    waterMl = uiState.totals.waterMl,
                    waterGoalMl = uiState.goal.waterGoalMl,
                    onAdd250Ml = onAddWater
                )
            }
            visibleSlots.forEach { slot ->
                item(key = "meal_${slot.wireValue}") {
                    MealSlotCard(
                        slot = slot,
                        entries = uiState.entriesBySlot[slot].orEmpty(),
                        pendingGroups = uiState.pendingGroupsBySlot[slot].orEmpty(),
                        photosByEntryUuid = uiState.photosByEntryUuid,
                        photoFileFor = photoFileFor,
                        canCopyYesterday = uiState.yesterdayHasMealsBySlot[slot] == true,
                        onAddClick = { onOpenFoodPicker(slot, FoodPickerTab.SMART) },
                        onCopyYesterday = { onCopyYesterday(slot) },
                        onSaveAsCombo = { comboDialogSlot = slot },
                        onEntryClick = { entry -> editingEntry = entry },
                        onPendingGroupClick = { group -> selectedPendingGroup = group }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 88.dp)
        )
    }

    if (showGoalsSheet) {
        NutritionGoalsSheet(
            uiState = uiState,
            onDismiss = { showGoalsSheet = false },
            onSave = onSaveNutritionGoal
        )
    }

    editingEntry?.let { entry ->
        val attachedPhotos = uiState.photosByEntryUuid[entry.clientUuid].orEmpty()
        LoggedMealDetailSheet(
            entry = entry,
            photos = attachedPhotos,
            photoFileProvider = photoFileFor,
            onDiscardPhoto = onDiscardMealPhoto,
            onUpdate = { mult, slot ->
                onUpdateMealEntry(entry.clientUuid, mult, slot)
                editingEntry = null
            },
            onDelete = {
                onDeleteMealEntry(entry.clientUuid)
                editingEntry = null
            },
            onDismiss = { editingEntry = null }
        )
    }

    selectedPendingGroup?.let { group ->
        val liveGroup = uiState.pendingGroupsBySlot[group.mealSlot]
            ?.firstOrNull { it.mealGroupUuid == group.mealGroupUuid }
            ?: uiState.pendingGroupsBySlot.values.flatten()
                .firstOrNull { it.mealGroupUuid == group.mealGroupUuid }
            ?: group
        PendingMealDetailSheet(
            group = liveGroup,
            photoFileProvider = photoFileFor,
            onUpdateSlot = { newSlot -> onUpdatePendingGroupSlot(liveGroup.mealGroupUuid, newSlot) },
            onUpdateTime = { h, m -> onUpdatePendingGroupTime(liveGroup.mealGroupUuid, h, m) },
            onDiscardPhoto = onDiscardMealPhoto,
            onDismiss = { selectedPendingGroup = null }
        )
    }

    comboDialogSlot?.let { slot ->
        SaveMealAsComboDialog(
            initialName = mealSlotLabel(slot),
            onDismiss = { comboDialogSlot = null },
            onConfirm = { name -> onSaveMealAsCombo(slot, name) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DietHeroCard(uiState: DietTodayUiState, onOpenGoals: () -> Unit, onToggleEatback: () -> Unit) {
    val colors = WatchTheme.colors
    val polarityColor = alertPolarityColor(uiState.alertPolarity)
    val progress = if (uiState.effectiveTargetKcal > 0.0) {
        (uiState.totals.kcal / uiState.effectiveTargetKcal).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val remainingInt = abs(uiState.remainingKcal).roundToInt()
    val isOver = uiState.remainingKcal < 0.0

    WatchCard(modifier = Modifier.testTag("diet_hero_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier.size(104.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = colors.bgElevated,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        color = polarityColor,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        style = stroke
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = remainingInt.toString(),
                        style = MaterialTheme.typography.titleLarge.tabularNumerals(),
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        modifier = Modifier.testTag("diet_ring_remaining_value")
                    )
                    Text(
                        text = stringResource(
                            if (isOver) R.string.diet_over_short else R.string.diet_left_to_go
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = polarityColor
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MetricPill(
                        label = goalTypeLabel(uiState.goalType),
                        accentColor = polarityColor,
                        onClick = onOpenGoals,
                        modifier = Modifier.testTag("diet_goal_pill")
                    )
                    Text(
                        text = alertPolarityLabel(uiState.alertPolarity),
                        style = MaterialTheme.typography.labelSmall,
                        color = polarityColor,
                        modifier = Modifier.testTag("diet_alert_label")
                    )
                }

                Text(
                    text = stringResource(
                        R.string.diet_kcal_progress_format,
                        uiState.totals.kcal.roundToInt(),
                        uiState.effectiveTargetKcal.roundToInt()
                    ),
                    style = MaterialTheme.typography.titleMedium.tabularNumerals(),
                    fontWeight = FontWeight.SemiBold
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        onClick = onToggleEatback,
                        shape = RoundedCornerShape(999.dp),
                        color = colors.bgElevated,
                        modifier = Modifier.testTag("diet_eatback_toggle")
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.goal.workoutEatbackPct == 0) {
                                    R.string.diet_eatback_fixed
                                } else {
                                    R.string.diet_eatback_half
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (uiState.watchBurnKcal > 0.0) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.bgElevated
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.diet_watch_burn_format,
                                    uiState.watchBurnKcal.roundToInt()
                                ),
                                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                                color = colors.metricSteps,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MacroBarItem(
                label = stringResource(R.string.diet_macro_protein),
                valueG = uiState.totals.proteinG,
                targetG = uiState.goal.targetProteinG,
                color = colors.metricHrv,
                modifier = Modifier.weight(1f)
            )
            MacroBarItem(
                label = stringResource(R.string.diet_macro_carbs),
                valueG = uiState.totals.carbsG,
                targetG = uiState.goal.targetCarbsG ?: 0.0,
                color = colors.metricEnergy,
                modifier = Modifier.weight(1f)
            )
            MacroBarItem(
                label = stringResource(R.string.diet_macro_fat),
                valueG = uiState.totals.fatG,
                targetG = uiState.goal.targetFatG ?: 0.0,
                color = colors.metricSteps,
                modifier = Modifier.weight(1f)
            )
        }

        DietExtendedNutrientsRow(uiState = uiState)

        if (uiState.hasAlcoholTag) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.metricHr.copy(alpha = 0.16f),
                modifier = Modifier.testTag("diet_alcohol_badge")
            ) {
                Text(
                    text = stringResource(R.string.diet_alcohol_auto_tagged),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.metricHr,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DietExtendedNutrientsRow(uiState: DietTodayUiState) {
    val colors = WatchTheme.colors
    val hasExtended = uiState.totals.fiberG > 0.0 ||
        uiState.totals.sugarG > 0.0 ||
        uiState.totals.sodiumMg > 0.0 ||
        uiState.goal.targetBodyFatPct != null
    if (!hasExtended) return
    FlowRow(
        modifier = Modifier.padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (uiState.totals.fiberG > 0.0) {
            Text(
                text = stringResource(R.string.diet_extended_fiber_format, uiState.totals.fiberG.roundToInt()),
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
        if (uiState.totals.sugarG > 0.0) {
            Text(
                text = stringResource(R.string.diet_extended_sugar_format, uiState.totals.sugarG.roundToInt()),
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
        if (uiState.totals.sodiumMg > 0.0) {
            Text(
                text = stringResource(
                    R.string.diet_extended_sodium_format,
                    uiState.totals.sodiumMg.roundToInt()
                ),
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
        uiState.goal.targetBodyFatPct?.let { bf ->
            Text(
                text = stringResource(R.string.diet_target_bf_format, bf),
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun MacroBarItem(label: String, valueG: Double, targetG: Double, color: Color, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val progress = if (targetG > 0.0) (valueG / targetG).toFloat().coerceIn(0f, 1f) else 0f
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Text(
            text = stringResource(
                R.string.diet_macro_value_format,
                valueG.roundToInt(),
                targetG.roundToInt()
            ),
            style = MaterialTheme.typography.labelMedium.tabularNumerals(),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            trackColor = colors.bgElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyGoalSummaryCard(uiState: DietTodayUiState) {
    val colors = WatchTheme.colors
    val wtText = uiState.adaptiveTdee.weightTrend7dKgPerWeek?.let { kgWk ->
        val (value, unit) = if (uiState.unitSystem == UnitSystem.IMPERIAL) {
            kgWk * 2.20462 to "lb/wk"
        } else {
            kgWk to "kg/wk"
        }
        val sign = if (value > 0) "+" else ""
        stringResource(R.string.diet_summary_wt_7d_format, "$sign${((value * 10).roundToInt() / 10.0)} $unit")
    } ?: stringResource(R.string.diet_summary_wt_none)

    val tdeeText = uiState.adaptiveTdee.adaptiveTdeeKcal?.let { tdee ->
        stringResource(R.string.diet_summary_tdee_format, tdee.roundToInt())
    } ?: stringResource(R.string.diet_summary_tdee_need_data)

    val stepsText = uiState.steps?.let { s ->
        stringResource(R.string.diet_summary_steps_format, NumberFormat.getIntegerInstance().format(s))
    } ?: stringResource(R.string.diet_summary_steps_none)

    WatchCard(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier.testTag("diet_goal_summary_card")
    ) {
        Text(
            text = stringResource(R.string.diet_summary_title_format, goalTypeLabel(uiState.goalType)),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = wtText,
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary
            )
            Text(
                text = tdeeText,
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = if (uiState.adaptiveTdee.adaptiveTdeeKcal != null) colors.metricHrv else colors.textMuted
            )
            Text(
                text = stepsText,
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun DietQuickActionsRow(onSnapScan: () -> Unit, onOneTap: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AssistChip(
            onClick = onSnapScan,
            label = { Text(stringResource(R.string.diet_action_snap_scan)) },
            modifier = Modifier.testTag("chip_quick_snap_scan")
        )
        AssistChip(
            onClick = onOneTap,
            label = { Text(stringResource(R.string.diet_action_one_tap)) },
            modifier = Modifier.testTag("chip_quick_one_tap")
        )
    }
}

@Composable
private fun HydrationBarCard(waterMl: Int, waterGoalMl: Int, onAdd250Ml: () -> Unit) {
    val colors = WatchTheme.colors
    val progress = if (waterGoalMl > 0) (waterMl.toFloat() / waterGoalMl.toFloat()).coerceIn(0f, 1f) else 0f
    WatchCard(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier.testTag("diet_hydration_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.diet_water_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(
                            R.string.diet_water_progress_format,
                            waterMl / 1000.0,
                            waterGoalMl / 1000.0
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.metricSpo2,
                        modifier = Modifier.testTag("diet_water_value")
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    color = colors.metricSpo2,
                    trackColor = colors.bgElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            FilledTonalButton(
                onClick = onAdd250Ml,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.metricSpo2.copy(alpha = 0.16f),
                    contentColor = colors.metricSpo2
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("btn_water_plus_250")
            ) {
                Text(stringResource(R.string.diet_water_add_250ml), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun MealSlotCard(
    slot: MealSlot,
    entries: List<MealEntryEntity>,
    pendingGroups: List<PendingMealGroup>,
    photosByEntryUuid: Map<String, List<PendingMealPhotoEntity>>,
    photoFileFor: (String) -> File?,
    canCopyYesterday: Boolean,
    onAddClick: () -> Unit,
    onCopyYesterday: () -> Unit,
    onSaveAsCombo: () -> Unit,
    onEntryClick: (MealEntryEntity) -> Unit,
    onPendingGroupClick: (PendingMealGroup) -> Unit
) {
    val colors = WatchTheme.colors
    val totalKcal = entries.sumOf { it.kcal }.roundToInt()
    val totalProtein = entries.sumOf { it.proteinG ?: 0.0 }.roundToInt()
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val firstTime = (entries.firstOrNull()?.loggedTsUtc ?: pendingGroups.firstOrNull()?.capturedTsUtc)?.let { ts ->
        Instant.ofEpochSecond(ts).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFormatter)
    }

    WatchCard(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier.testTag("meal_card_${slot.wireValue}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = mealSlotLabel(slot),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (firstTime != null) {
                        Text(
                            text = firstTime,
                            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                            color = colors.textMuted
                        )
                    }
                }
                if (entries.isNotEmpty()) {
                    Text(
                        text = "$totalKcal kcal · ${totalProtein}g P",
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.textSecondary
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entries.isNotEmpty()) {
                    TextButton(onClick = onSaveAsCombo) {
                        Text(
                            text = stringResource(R.string.diet_save_as_combo),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                IconButton(
                    onClick = onAddClick,
                    modifier = Modifier.testTag("btn_add_meal_${slot.wireValue}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.diet_add_to_meal_cd)
                    )
                }
            }
        }

        if (entries.isEmpty() && pendingGroups.isEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.diet_meal_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted
                )
                if (canCopyYesterday) {
                    TextButton(
                        onClick = onCopyYesterday,
                        modifier = Modifier.testTag("btn_copy_yesterday_${slot.wireValue}")
                    ) {
                        Text(stringResource(R.string.diet_copy_yesterday))
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                pendingGroups.forEach { group ->
                    PendingMealGroupRow(
                        group = group,
                        photoFileFor = photoFileFor,
                        timeFormatter = timeFormatter,
                        onClick = { onPendingGroupClick(group) }
                    )
                }
                entries.forEach { entry ->
                    val attached = photosByEntryUuid[entry.clientUuid].orEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgElevated)
                            .clickable { onEntryClick(entry) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (attached.isNotEmpty()) {
                            MealPhotoThumbnail(
                                file = photoFileFor(attached.first().clientUuid),
                                totalCount = attached.size
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = mealSourceLabel(entry.source),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.metricEnergy
                                )
                                Text(
                                    text = "${entry.quantityMult}× ${entry.servingLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textMuted
                                )
                            }
                        }
                        Text(
                            text = "${entry.kcal.roundToInt()} kcal",
                            style = MaterialTheme.typography.labelLarge.tabularNumerals(),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingMealGroupRow(
    group: PendingMealGroup,
    photoFileFor: (String) -> File?,
    timeFormatter: DateTimeFormatter,
    onClick: () -> Unit
) {
    val colors = WatchTheme.colors
    val timeText = remember(group.capturedTsUtc) {
        Instant.ofEpochSecond(group.capturedTsUtc).atZone(ZoneId.systemDefault())
            .toLocalTime().format(timeFormatter)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bgElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("pending_meal_row_${group.mealGroupUuid}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MealPhotoThumbnail(
            file = group.photos.firstOrNull()?.let { photoFileFor(it.clientUuid) },
            totalCount = group.photos.size
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = colors.metricSteps.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = stringResource(R.string.diet_pending_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.metricSteps,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                    color = colors.textSecondary
                )
                if (group.latitude != null && group.longitude != null) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = stringResource(R.string.diet_map_pin_label),
                        tint = colors.metricEnergy,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.diet_pending_not_processed),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun MealPhotoThumbnail(file: File?, totalCount: Int) {
    val colors = WatchTheme.colors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.bgSurface),
        contentAlignment = Alignment.Center
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.PhotoCamera,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
        if (totalCount > 1) {
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.diet_photo_count_badge, totalCount - 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                )
            }
        }
    }
}
