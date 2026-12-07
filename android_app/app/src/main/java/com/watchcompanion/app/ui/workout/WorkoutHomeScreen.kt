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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.WorkoutPlanEntity
import com.watchcompanion.app.domain.ReadinessNudge
import com.watchcompanion.app.domain.WorkoutType
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.components.WatchDateHeader
import com.watchcompanion.app.ui.theme.WatchTheme
import java.time.LocalDate
import kotlin.math.roundToInt

private val NavBarClearance = 104.dp

@Composable
fun WorkoutHomeScreen(
    uiState: WorkoutHomeUiState,
    onSelectDate: (LocalDate) -> Unit,
    onDismissNudge: () -> Unit,
    onToggleEditSplit: () -> Unit,
    onAssignWeeklyPlan: (Int, String?) -> Unit,
    onAssignDateOverride: (LocalDate, String?) -> Unit,
    onClearDateOverride: (LocalDate) -> Unit,
    onStartScheduledWorkout: (String) -> Unit,
    onStartQuickWorkout: (WorkoutType, String) -> Unit,
    onResumeSession: (String) -> Unit,
    onOpenExerciseManager: () -> Unit,
    onCreatePlan: () -> Unit,
    onEditPlan: (String) -> Unit,
    modifier: Modifier = Modifier,
    onStepDate: (Long) -> Unit = { delta -> onSelectDate(uiState.selectedDate.plusDays(delta)) }
) {
    val colors = WatchTheme.colors
    val quickCardioTitle = stringResource(R.string.workout_quick_cardio)
    val quickLiftTitle = stringResource(R.string.workout_quick_lift)

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_workout")
    ) {
        WatchDateHeader(
            selectedDate = uiState.selectedDate,
            todayDate = uiState.todayDate,
            onStepDate = onStepDate,
            onSelectDate = onSelectDate,
            allowFutureDates = true,
            prevButtonTag = "workout_prev_day",
            labelTag = "workout_date_label",
            nextButtonTag = "workout_next_day",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("workout_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uiState.activeSession != null) {
                item(key = "active_session_banner") {
                    ResumeSessionBanner(
                        session = uiState.activeSession,
                        onResume = { onResumeSession(uiState.activeSession.sessionClientUuid) }
                    )
                }
            }

            if (uiState.readinessNudge != null && !uiState.isNudgeDismissed) {
                item(key = "readiness_nudge") {
                    ReadinessNudgeBanner(
                        nudge = uiState.readinessNudge,
                        onDismiss = onDismissNudge
                    )
                }
            }

            item(key = "weekly_split_strip") {
                WeeklySplitStripCard(
                    weekDays = uiState.weekDays,
                    isEditSplitMode = uiState.isEditSplitMode,
                    onSelectDate = onSelectDate,
                    onToggleEditSplit = onToggleEditSplit
                )
            }

            if (uiState.isEditSplitMode) {
                item(key = "split_editor_card") {
                    SplitDayEditorCard(
                        selectedDate = uiState.selectedDate,
                        resolvedSchedule = uiState.resolvedSchedule,
                        plans = uiState.plans,
                        onAssignWeeklyPlan = onAssignWeeklyPlan,
                        onAssignDateOverride = onAssignDateOverride,
                        onClearDateOverride = onClearDateOverride
                    )
                }
            }

            item(key = "scheduled_workout_card") {
                ScheduledWorkoutCard(
                    uiState = uiState,
                    onStartScheduledWorkout = onStartScheduledWorkout,
                    onEditPlan = onEditPlan
                )
            }

            item(key = "quick_start_row") {
                WatchCard {
                    SectionHeader(title = stringResource(R.string.workout_quick_start_title))
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onStartQuickWorkout(WorkoutType.CARDIO, quickCardioTitle) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_quick_cardio")
                        ) {
                            Text(text = quickCardioTitle, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onStartQuickWorkout(WorkoutType.STRENGTH, quickLiftTitle) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_quick_lift")
                        ) {
                            Text(text = quickLiftTitle, maxLines = 1)
                        }
                    }
                }
            }

            item(key = "plans_and_exercises_card") {
                PlansAndExercisesCard(
                    exercisesCount = uiState.exercisesCount,
                    plans = uiState.plans,
                    onOpenExerciseManager = onOpenExerciseManager,
                    onCreatePlan = onCreatePlan,
                    onEditPlan = onEditPlan
                )
            }

            if (uiState.recentSessions.isNotEmpty()) {
                item(key = "recent_sessions_card") {
                    WatchCard {
                        SectionHeader(title = stringResource(R.string.workout_recent_sessions_title))
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            uiState.recentSessions.forEach { session ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = session.title.ifBlank { session.workoutType },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = session.localDate,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                    val mins = (session.activeDurationSec / 60).coerceAtLeast(1)
                                    Text(
                                        text = "${mins}m",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumeSessionBanner(session: ActiveSessionSummary, onResume: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(
        modifier = Modifier.testTag("banner_resume_session"),
        borderColor = colors.metricEnergy
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.workout_resume_banner),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.metricEnergy
                )
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(
                        R.string.workout_resume_progress,
                        session.completedCount,
                        session.totalCount
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy)
            ) {
                Text(text = stringResource(R.string.workout_resume_btn))
            }
        }
    }
}

@Composable
private fun ReadinessNudgeBanner(nudge: ReadinessNudge, onDismiss: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(
        modifier = Modifier.testTag("banner_readiness_nudge"),
        borderColor = colors.stressMedium
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.workout_readiness_title),
                style = MaterialTheme.typography.labelMedium,
                color = colors.stressMedium,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("btn_dismiss_nudge")
            ) {
                Text(text = stringResource(R.string.workout_readiness_dismiss))
            }
        }
        nudge.shortSleepMinutes?.let { mins ->
            Text(
                text = stringResource(R.string.workout_readiness_sleep, mins / 60, mins % 60),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        nudge.elevatedRhrBpm?.let { rhr ->
            val base = nudge.baselineRhrBpm?.roundToInt() ?: rhr.roundToInt()
            Text(
                text = stringResource(R.string.workout_readiness_rhr, rhr.roundToInt(), base),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun WeeklySplitStripCard(
    weekDays: List<WeekDayPreview>,
    isEditSplitMode: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onToggleEditSplit: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader(title = stringResource(R.string.nav_workout))
            TextButton(
                onClick = onToggleEditSplit,
                modifier = Modifier.testTag("btn_edit_split")
            ) {
                Text(
                    text = stringResource(
                        if (isEditSplitMode) R.string.workout_done_editing else R.string.workout_edit_split
                    )
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            weekDays.forEach { day ->
                val bgColor = when {
                    day.isSelected -> colors.metricEnergy.copy(alpha = 0.18f)
                    day.isToday -> colors.bgElevated
                    else -> colors.bgCanvas
                }
                val borderColor = when {
                    day.isSelected -> colors.metricEnergy
                    day.isDateOverride -> colors.stressMedium
                    else -> colors.borderSubtle
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectDate(day.date) }
                        .testTag("week_day_${day.dayOfWeek}"),
                    shape = RoundedCornerShape(12.dp),
                    color = bgColor,
                    border = BorderStroke(1.dp, borderColor)
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = day.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (day.isSelected) colors.metricEnergy else colors.textSecondary,
                            maxLines = 1
                        )
                        Text(
                            text = day.date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colors.textPrimary,
                            fontWeight = if (day.isToday) FontWeight.Bold else FontWeight.Medium
                        )
                        Text(
                            text = if (day.isRestDay) "Rest" else day.planName.orEmpty().take(5),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (day.isRestDay) colors.textMuted else colors.metricHrv,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitDayEditorCard(
    selectedDate: LocalDate,
    resolvedSchedule: com.watchcompanion.app.domain.ResolvedDaySchedule,
    plans: List<WorkoutPlanEntity>,
    onAssignWeeklyPlan: (Int, String?) -> Unit,
    onAssignDateOverride: (LocalDate, String?) -> Unit,
    onClearDateOverride: (LocalDate) -> Unit
) {
    val colors = WatchTheme.colors
    val dow = selectedDate.dayOfWeek.value - 1
    val dayLabel = selectedDate.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
    WatchCard(borderColor = colors.borderFocus) {
        Text(
            text = stringResource(R.string.workout_assign_day_title, dayLabel),
            style = MaterialTheme.typography.titleSmall,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.workout_split_editor_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val currentPlanUuid = resolvedSchedule.primaryPlan?.clientUuid
            FilterChip(
                selected = currentPlanUuid == null,
                onClick = { onAssignWeeklyPlan(dow, null) },
                label = { Text(text = stringResource(R.string.workout_assign_rest_day)) }
            )
            plans.forEach { plan ->
                FilterChip(
                    selected = currentPlanUuid == plan.clientUuid && !resolvedSchedule.isDateOverride,
                    onClick = { onAssignWeeklyPlan(dow, plan.clientUuid) },
                    label = { Text(text = plan.name) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (resolvedSchedule.isDateOverride) {
                OutlinedButton(onClick = { onClearDateOverride(selectedDate) }) {
                    Text(text = stringResource(R.string.workout_clear_override))
                }
            } else {
                OutlinedButton(onClick = { onAssignDateOverride(selectedDate, null) }) {
                    Text(text = stringResource(R.string.workout_set_override))
                }
            }
            plans.forEach { plan ->
                TextButton(onClick = { onAssignDateOverride(selectedDate, plan.clientUuid) }) {
                    Text(text = "${stringResource(R.string.workout_set_override)}: ${plan.name}")
                }
            }
        }
    }
}

@Composable
private fun ScheduledWorkoutCard(
    uiState: WorkoutHomeUiState,
    onStartScheduledWorkout: (String) -> Unit,
    onEditPlan: (String) -> Unit
) {
    val colors = WatchTheme.colors
    val resolved = uiState.resolvedSchedule
    val plan = resolved.primaryPlan

    WatchCard(modifier = Modifier.testTag("card_scheduled_workout")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = uiState.selectedDate.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.textSecondary
            )
            if (resolved.isDateOverride) {
                MetricPill(
                    label = stringResource(R.string.workout_date_override_badge),
                    accentColor = colors.stressMedium
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (plan == null || resolved.isRestDay) {
            Text(
                text = stringResource(R.string.workout_rest_day_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.workout_rest_day_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = plan.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onEditPlan(plan.clientUuid) }) {
                    Text(text = stringResource(R.string.workout_edit_plan))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricPill(label = plan.workoutType.uppercase(), accentColor = colors.metricEnergy)
                MetricPill(
                    label = stringResource(R.string.workout_goal_badge, plan.goal.replace('_', ' ')),
                    accentColor = colors.metricHrv
                )
            }
            if (plan.goalDescription.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = plan.goalDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            if (uiState.selectedPlanItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    uiState.selectedPlanItems.forEachIndexed { idx, preview ->
                        Text(
                            text = "${idx + 1}. ${preview.exerciseName}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { onStartScheduledWorkout(plan.clientUuid) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_start_scheduled"),
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy)
            ) {
                Text(text = stringResource(R.string.workout_start_scheduled, plan.name))
            }
        }
    }
}

@Composable
private fun PlansAndExercisesCard(
    exercisesCount: Int,
    plans: List<WorkoutPlanEntity>,
    onOpenExerciseManager: () -> Unit,
    onCreatePlan: () -> Unit,
    onEditPlan: (String) -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        SectionHeader(title = stringResource(R.string.workout_manage_title))
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onOpenExerciseManager,
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_manage_exercises")
            ) {
                Text(text = stringResource(R.string.workout_manage_exercises, exercisesCount), maxLines = 1)
            }
            Button(
                onClick = onCreatePlan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("btn_new_plan"),
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricHrv)
            ) {
                Text(text = stringResource(R.string.workout_manage_plans), maxLines = 1)
            }
        }
        if (plans.isEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.workout_no_plans_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                plans.forEach { plan ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditPlan(plan.clientUuid) },
                        shape = RoundedCornerShape(10.dp),
                        color = colors.bgElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = plan.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = plan.workoutType,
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
