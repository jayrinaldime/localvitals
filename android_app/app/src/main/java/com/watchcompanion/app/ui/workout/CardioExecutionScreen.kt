package com.watchcompanion.app.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.LiveHrPoint
import com.watchcompanion.app.ble.WorkoutBleConnectionState
import com.watchcompanion.app.domain.StrengthProgressionHelper
import com.watchcompanion.app.domain.ZoneDriftDirection
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme

@Suppress("LongMethod", "LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CardioExecutionScreen(
    uiState: CardioExecutionUiState,
    onBackClick: () -> Unit,
    onStartLiveHr: () -> Unit,
    onTogglePauseResume: () -> Unit,
    onSelectTargetZone: (Int) -> Unit,
    onToggleDriftAlerts: (Boolean) -> Unit,
    onSelectCaloriesSource: (String) -> Unit,
    onCaloriesInputChange: (String) -> Unit,
    onStepCalories: (Int) -> Unit,
    onDistanceInputChange: (String) -> Unit,
    onAvgSpeedInputChange: (String) -> Unit,
    onAvgInclineInputChange: (String) -> Unit,
    onFinishAndSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val live = uiState.liveState

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("screen_cardio_execution")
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
                    text = uiState.exercise?.name ?: stringResource(R.string.cardio_title_fallback),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            MetricPill(
                label = when (live.connectionState) {
                    WorkoutBleConnectionState.CONNECTING -> stringResource(R.string.workout_ble_status_connecting)
                    WorkoutBleConnectionState.CONNECTED -> stringResource(R.string.workout_ble_status_connected)
                    WorkoutBleConnectionState.RECONNECTING -> stringResource(R.string.workout_ble_status_reconnecting)
                    WorkoutBleConnectionState.DISCONNECTED -> stringResource(R.string.workout_ble_status_disconnected)
                },
                accentColor = when (live.connectionState) {
                    WorkoutBleConnectionState.CONNECTED -> colors.metricHrv
                    WorkoutBleConnectionState.RECONNECTING,
                    WorkoutBleConnectionState.CONNECTING -> colors.metricEnergy
                    WorkoutBleConnectionState.DISCONNECTED -> colors.textSecondary
                },
                modifier = Modifier.testTag("pill_cardio_ble_status")
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero_live_hr") {
                CardioHeroHrCard(uiState = uiState)
            }

            item(key = "zone_drift_banner") {
                CardioZoneDriftCard(
                    uiState = uiState,
                    onSelectTargetZone = onSelectTargetZone,
                    onToggleDriftAlerts = onToggleDriftAlerts
                )
            }

            item(key = "calories_card") {
                CardioCaloriesCard(
                    caloriesSource = uiState.caloriesSource,
                    caloriesInput = uiState.caloriesInput,
                    onSelectSource = onSelectCaloriesSource,
                    onCaloriesInputChange = onCaloriesInputChange,
                    onStepCalories = onStepCalories
                )
            }

            item(key = "machine_metrics") {
                WatchCard {
                    Text(
                        text = stringResource(R.string.cardio_treadmill_metrics_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.distanceInput,
                            onValueChange = onDistanceInputChange,
                            label = { Text(text = stringResource(R.string.cardio_distance_m_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = uiState.avgSpeedInput,
                            onValueChange = onAvgSpeedInputChange,
                            label = { Text(text = stringResource(R.string.cardio_speed_kmh_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = uiState.avgInclineInput,
                            onValueChange = onAvgInclineInputChange,
                            label = { Text(text = stringResource(R.string.cardio_incline_pct_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item(key = "controls_footer") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!live.isActive) {
                        OutlinedButton(
                            onClick = onStartLiveHr,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_cardio_start_hr")
                        ) {
                            Text(text = stringResource(R.string.cardio_start_live_hr))
                        }
                    } else {
                        OutlinedButton(
                            onClick = onTogglePauseResume,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_cardio_pause_resume")
                        ) {
                            Text(
                                text = if (live.isPaused) {
                                    stringResource(R.string.cardio_resume_btn)
                                } else {
                                    stringResource(R.string.cardio_pause_btn)
                                }
                            )
                        }
                    }
                    Button(
                        onClick = onFinishAndSave,
                        enabled = !uiState.isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_cardio_finish_save"),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.metricHrv)
                    ) {
                        Text(text = stringResource(R.string.cardio_finish_save_btn))
                    }
                }
            }
        }
    }
}

@Composable
private fun CardioHeroHrCard(uiState: CardioExecutionUiState) {
    val colors = WatchTheme.colors
    val live = uiState.liveState
    val dash = stringResource(R.string.empty_metric_placeholder)
    val bpmDisplay = live.bpm?.takeIf { it > 0 }?.toString() ?: dash

    WatchCard(modifier = Modifier.testTag("card_cardio_hero")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = bpmDisplay,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.metricHr,
                        modifier = Modifier.testTag("txt_cardio_live_bpm")
                    )
                    Text(
                        text = stringResource(R.string.unit_bpm),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                live.hrZone?.let { zone ->
                    MetricPill(
                        label = stringResource(R.string.cardio_hr_zone_label, zone),
                        accentColor = colors.metricHr,
                        modifier = Modifier.testTag("pill_cardio_hr_zone")
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stringResource(R.string.checklist_elapsed_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Text(
                    text = StrengthProgressionHelper.formatDurationMmSs(live.elapsedSec),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        LiveHrSparkline(
            points = live.hrHistory,
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .testTag("canvas_cardio_sparkline")
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SummaryStatTile(
                label = stringResource(R.string.cardio_avg_max_hr_label),
                value = stringResource(
                    R.string.cardio_avg_max_hr_value,
                    uiState.avgHrBpm?.toString() ?: dash,
                    uiState.maxObservedHrBpm?.toString() ?: dash
                )
            )
            SummaryStatTile(
                label = stringResource(R.string.cardio_steps_label),
                value = live.steps?.toString() ?: dash
            )
            SummaryStatTile(
                label = stringResource(R.string.cardio_distance_label),
                value = live.distanceM?.let { "${it}m" } ?: dash
            )
        }
    }
}

@Composable
private fun SummaryStatTile(label: String, value: String) {
    val colors = WatchTheme.colors
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.textPrimary
        )
    }
}

@Composable
private fun LiveHrSparkline(points: List<LiveHrPoint>, modifier: Modifier = Modifier) {
    val lineColor = WatchTheme.colors.metricHr
    val gridColor = WatchTheme.colors.borderSubtle

    Canvas(modifier = modifier) {
        val midY = size.height / 2f
        drawLine(
            color = gridColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.dp.toPx()
        )
        if (points.size < 2) return@Canvas

        val minBpm = (points.minOf { it.bpm } - 5).coerceAtLeast(40)
        val maxBpm = (points.maxOf { it.bpm } + 5).coerceAtLeast(minBpm + 10)
        val span = (maxBpm - minBpm).toFloat()

        val path = Path()
        points.forEachIndexed { idx, pt ->
            val x = (idx.toFloat() / (points.size - 1).toFloat()) * size.width
            val yRatio = ((pt.bpm - minBpm).toFloat() / span).coerceIn(0f, 1f)
            val y = size.height - (yRatio * size.height)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardioZoneDriftCard(
    uiState: CardioExecutionUiState,
    onSelectTargetZone: (Int) -> Unit,
    onToggleDriftAlerts: (Boolean) -> Unit
) {
    val colors = WatchTheme.colors
    val eval = uiState.driftEvaluation
    val range = eval.targetRangeBpm
    val minBpm = range?.first ?: 0
    val maxBpm = range?.last ?: 0
    val isDrifting = uiState.liveState.bpm != null && eval.direction != ZoneDriftDirection.IN_ZONE

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.bgSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDrifting) colors.metricEnergy else colors.borderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("card_zone_drift")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.cardio_zone_drift_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Switch(
                    checked = uiState.driftAlertsEnabled,
                    onCheckedChange = onToggleDriftAlerts
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (zone in 1..5) {
                    FilterChip(
                        selected = uiState.targetHrZone == zone,
                        onClick = { onSelectTargetZone(zone) },
                        label = { Text(text = "Z$zone") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            val statusText = when {
                uiState.liveState.bpm == null -> stringResource(
                    R.string.cardio_zone_drift_waiting,
                    uiState.targetHrZone,
                    minBpm,
                    maxBpm
                )
                eval.direction == ZoneDriftDirection.TOO_LOW -> stringResource(
                    R.string.cardio_zone_drift_too_low,
                    uiState.targetHrZone,
                    uiState.liveState.bpm
                )
                eval.direction == ZoneDriftDirection.TOO_HIGH -> stringResource(
                    R.string.cardio_zone_drift_too_high,
                    uiState.targetHrZone,
                    uiState.liveState.bpm
                )
                else -> stringResource(
                    R.string.cardio_zone_drift_in_zone,
                    uiState.targetHrZone,
                    minBpm,
                    maxBpm
                )
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = if (isDrifting) colors.metricEnergy else colors.metricHrv,
                modifier = Modifier.testTag("txt_zone_drift_status")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardioCaloriesCard(
    caloriesSource: String,
    caloriesInput: String,
    onSelectSource: (String) -> Unit,
    onCaloriesInputChange: (String) -> Unit,
    onStepCalories: (Int) -> Unit
) {
    val colors = WatchTheme.colors
    val sources = listOf(
        CardioExecutionViewModel.SOURCE_WATCH to R.string.cardio_calories_source_watch,
        CardioExecutionViewModel.SOURCE_TREADMILL to R.string.cardio_calories_source_treadmill,
        CardioExecutionViewModel.SOURCE_MANUAL to R.string.cardio_calories_source_manual,
        CardioExecutionViewModel.SOURCE_ESTIMATED to R.string.cardio_calories_source_estimated
    )

    WatchCard(modifier = Modifier.testTag("card_cardio_calories")) {
        Text(
            text = stringResource(R.string.cardio_calories_title),
            style = MaterialTheme.typography.titleSmall,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sources.forEach { (wire, labelRes) ->
                FilterChip(
                    selected = caloriesSource == wire,
                    onClick = { onSelectSource(wire) },
                    label = { Text(text = stringResource(labelRes)) },
                    modifier = Modifier.testTag("chip_cal_source_$wire")
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = { onStepCalories(-10) }) {
                Icon(Icons.Rounded.Remove, contentDescription = null, tint = colors.textSecondary)
            }
            OutlinedTextField(
                value = caloriesInput,
                onValueChange = onCaloriesInputChange,
                label = { Text(text = stringResource(R.string.cardio_calories_input_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier
                    .weight(1f)
                    .testTag("input_cardio_calories")
            )
            IconButton(onClick = { onStepCalories(10) }) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.textSecondary)
            }
        }
    }
}
