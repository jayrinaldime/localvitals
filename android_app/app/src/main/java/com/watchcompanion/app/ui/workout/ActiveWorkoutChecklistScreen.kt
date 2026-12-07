package com.watchcompanion.app.ui.workout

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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import com.watchcompanion.app.data.local.entity.WorkoutExerciseEntity
import com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutChecklistScreen(
    uiState: ActiveWorkoutUiState,
    liveWatchBpm: Int?,
    onBackClick: () -> Unit,
    onSelectItem: (WorkoutSessionItemEntity) -> Unit,
    onCompleteItem: (WorkoutSessionItemEntity) -> Unit,
    onSkipItem: (WorkoutSessionItemEntity) -> Unit,
    onReopenItem: (WorkoutSessionItemEntity) -> Unit,
    onShowAddExercise: (Boolean) -> Unit,
    onAddAdHocExercise: (WorkoutExerciseEntity) -> Unit,
    onCaloriesInputChange: (String) -> Unit,
    onFinishSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    var finishedExpanded by remember { mutableStateOf(true) }

    val startTs = uiState.session?.startTsUtc
    var nowEpochSec by remember(startTs) { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(startTs) {
        if (startTs != null) {
            while (true) {
                nowEpochSec = System.currentTimeMillis() / 1000L
                delay(1000L)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("screen_active_workout")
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
                        contentDescription = stringResource(android.R.string.cancel),
                        tint = colors.textPrimary
                    )
                }
                Text(
                    text = uiState.session?.title?.ifBlank { null }
                        ?: stringResource(R.string.checklist_title_fallback),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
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

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "progress_card") {
                val elapsedSec = if (startTs != null) (nowEpochSec - startTs).coerceAtLeast(0L) else 0L
                val progress = if (uiState.totalCount > 0) {
                    uiState.completedCount.toFloat() / uiState.totalCount.toFloat()
                } else {
                    0f
                }
                WatchCard(modifier = Modifier.testTag("card_checklist_progress")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.checklist_elapsed_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            Text(
                                text = formatElapsed(elapsedSec),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFeatureSettings = "tnum",
                                    fontWeight = FontWeight.Bold
                                ),
                                color = colors.textPrimary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = stringResource(
                                    R.string.checklist_progress_label,
                                    uiState.completedCount,
                                    uiState.totalCount
                                ),
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                color = colors.metricEnergy
                            )
                            Text(
                                text = stringResource(R.string.checklist_remaining_count, uiState.remainingCount),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textSecondary,
                                modifier = Modifier.testTag("txt_remaining_count")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.metricEnergy,
                        trackColor = colors.bgElevated
                    )
                    uiState.plan?.let { plan ->
                        if (plan.goalDescription.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = plan.goalDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }

            item(key = "remaining_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(title = stringResource(R.string.checklist_section_remaining))
                    OutlinedButton(
                        onClick = { onShowAddExercise(true) },
                        modifier = Modifier.testTag("btn_checklist_add_exercise")
                    ) {
                        Text(text = stringResource(R.string.checklist_add_exercise))
                    }
                }
            }

            items(uiState.remainingItems, key = { it.sessionItem.clientUuid }) { item ->
                RemainingChecklistItemCard(
                    item = item,
                    onStartOrContinue = { onSelectItem(item.sessionItem) },
                    onFinish = { onCompleteItem(item.sessionItem) },
                    onSkip = { onSkipItem(item.sessionItem) }
                )
            }

            if (uiState.finishedItems.isNotEmpty()) {
                item(key = "finished_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { finishedExpanded = !finishedExpanded }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader(
                            title = "${stringResource(
                                R.string.checklist_section_finished
                            )} (${uiState.finishedItems.size})"
                        )
                        Icon(
                            imageVector = if (finishedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = colors.textSecondary
                        )
                    }
                }
                if (finishedExpanded) {
                    items(uiState.finishedItems, key = { it.sessionItem.clientUuid }) { item ->
                        FinishedChecklistItemCard(
                            item = item,
                            onReopen = { onReopenItem(item.sessionItem) }
                        )
                    }
                }
            }

            item(key = "finish_session_card") {
                WatchCard {
                    OutlinedTextField(
                        value = uiState.caloriesInput,
                        onValueChange = onCaloriesInputChange,
                        label = { Text(text = stringResource(R.string.checklist_calories_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onFinishSession,
                        enabled = !uiState.isFinishing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_finish_workout"),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.metricHrv)
                    ) {
                        Text(text = stringResource(R.string.checklist_finish_workout_btn))
                    }
                }
            }
        }
    }

    if (uiState.showAddExerciseSheet) {
        ModalBottomSheet(
            onDismissRequest = { onShowAddExercise(false) },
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
                            .clickable { onAddAdHocExercise(ex) },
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
private fun RemainingChecklistItemCard(
    item: ChecklistItemUi,
    onStartOrContinue: () -> Unit,
    onFinish: () -> Unit,
    onSkip: () -> Unit
) {
    val colors = WatchTheme.colors
    val isInProgress = item.sessionItem.status == "in_progress"
    WatchCard(
        borderColor = if (isInProgress) colors.metricEnergy else colors.borderSubtle
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = item.exercise?.muscleGroup ?: item.sessionItem.itemType,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    if (item.sessionItem.planItemClientUuid == null) {
                        Text(
                            text = stringResource(R.string.checklist_ad_hoc_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.stressMedium
                        )
                    }
                    if (isInProgress) {
                        Text(
                            text = stringResource(R.string.checklist_status_in_progress),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.metricEnergy
                        )
                    }
                }
            }
        }
        item.planItem?.purpose?.takeIf { it.isNotBlank() }?.let { purpose ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = purpose,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onStartOrContinue,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy)
            ) {
                Text(
                    text = stringResource(
                        if (isInProgress) R.string.checklist_continue_item else R.string.checklist_start_item
                    )
                )
            }
            OutlinedButton(onClick = onFinish) {
                Text(text = stringResource(R.string.checklist_finish_item))
            }
            TextButton(onClick = onSkip) {
                Text(text = stringResource(R.string.checklist_skip_item), color = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun FinishedChecklistItemCard(item: ChecklistItemUi, onReopen: () -> Unit) {
    val colors = WatchTheme.colors
    val isSkipped = item.sessionItem.status == "skipped"
    WatchCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (isSkipped) colors.textMuted else colors.metricHrv
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(
                            if (isSkipped) R.string.checklist_status_skipped else R.string.checklist_status_completed
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSkipped) colors.textMuted else colors.metricHrv
                    )
                }
            }
            TextButton(onClick = onReopen) {
                Text(text = stringResource(R.string.checklist_reopen_item))
            }
        }
    }
}

private fun formatElapsed(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
