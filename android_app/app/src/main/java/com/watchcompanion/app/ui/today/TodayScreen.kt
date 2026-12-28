package com.watchcompanion.app.ui.today

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.domain.BmiCategory
import com.watchcompanion.app.domain.DaySummary
import com.watchcompanion.app.domain.RecoveryLabel
import com.watchcompanion.app.domain.SleepSummary
import com.watchcompanion.app.domain.StressZone
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.ui.components.EmptyMetricValue
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.components.WatchDateHeader
import com.watchcompanion.app.ui.detail.MetricChartBuilder
import com.watchcompanion.app.ui.detail.MetricType
import com.watchcompanion.app.ui.theme.WatchColors
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.LocalDate
import java.util.Locale

private val NavBarClearance = 104.dp
private const val ENERGY_SLOTS = 288
private const val ARC_SWEEP = 270f
private const val ARC_START = 135f

data class TodayActions(
    val onStepDate: (Long) -> Unit = {},
    val onSelectDate: (LocalDate) -> Unit = {},
    val onJumpToToday: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onOpenMetric: (MetricType, String) -> Unit = { _, _ -> },
    val onLogWeight: () -> Unit = {},
    val onOpenNotes: () -> Unit = {},
    val onPairWatch: () -> Unit = {},
    val onConnectServer: () -> Unit = {}
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(uiState: TodayUiState, actions: TodayActions, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize().testTag("screen_today")) {
        WatchDateHeader(
            selectedDate = uiState.selectedDate,
            todayDate = uiState.todayDate,
            onStepDate = actions.onStepDate,
            onSelectDate = actions.onSelectDate,
            allowFutureDates = false,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = actions.onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("today_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (uiState.showOfflineStrip) {
                    item { OfflineStrip(uiState.pendingChanges) }
                }
                if (uiState.loaded && uiState.isEmpty) {
                    emptyState(uiState, actions)
                } else {
                    populated(uiState, actions)
                }
            }
        }
    }
}

@Composable
private fun OfflineStrip(pending: Int) {
    val colors = WatchTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.bgElevated)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("today_offline_strip")
    ) {
        Text(
            "✈ " + pluralStringResource(R.plurals.today_offline_strip, pending, pending),
            style = MaterialTheme.typography.labelLarge,
            color = colors.textSecondary
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Empty state
// ---------------------------------------------------------------------------------------------
private fun androidx.compose.foundation.lazy.LazyListScope.emptyState(uiState: TodayUiState, actions: TodayActions) {
    item {
        WatchCard(modifier = Modifier.testTag("today_empty_state")) {
            Text(
                uiState.profileName?.let { stringResource(R.string.today_hero_greeting, it) }
                    ?: stringResource(R.string.today_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = WatchTheme.colors.textPrimary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.today_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = WatchTheme.colors.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions.onLogWeight) { Text(stringResource(R.string.today_action_log_weight)) }
                OutlinedButton(onClick = actions.onOpenNotes) { Text(stringResource(R.string.today_action_note)) }
            }
        }
    }
    item { SectionHeader(stringResource(R.string.today_getting_started)) }
    if (!uiState.watchPaired) {
        item {
            GettingStartedCard(R.string.today_gs_pair_title, R.string.today_gs_pair_body, actions.onPairWatch)
        }
    }
    if (!uiState.serverConfigured) {
        item {
            GettingStartedCard(R.string.today_gs_server_title, R.string.today_gs_server_body, actions.onConnectServer)
        }
    }
    item { GettingStartedCard(R.string.today_gs_notes_title, R.string.today_gs_notes_body, actions.onOpenNotes) }
}

@Composable
private fun GettingStartedCard(@StringRes title: Int, @StringRes body: Int, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(onClick = onClick) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
    }
}

// ---------------------------------------------------------------------------------------------
// Populated dashboard
// ---------------------------------------------------------------------------------------------
private fun androidx.compose.foundation.lazy.LazyListScope.populated(uiState: TodayUiState, actions: TodayActions) {
    val s = uiState.summary
    val date = uiState.selectedDate.toString()
    item { EnergyHero(s) { actions.onOpenMetric(MetricType.ENERGY, date) } }
    item { SleepCard(s.sleep) { actions.onOpenMetric(MetricType.SLEEP, date) } }
    item { SectionHeader(stringResource(R.string.today_section_vitals)) }
    item {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VitalCard(
                label = R.string.metric_resting_hr,
                accent = WatchTheme.colors.metricHr,
                value = s.restingHr?.toString(),
                unit = stringResource(R.string.unit_bpm),
                tag = "vital_hr",
                onClick = { actions.onOpenMetric(MetricType.HEART_RATE, date) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            VitalCard(
                label = R.string.metric_steps,
                accent = WatchTheme.colors.metricSteps,
                value = s.steps?.let { String.format(Locale.US, "%,d", it) },
                unit = null,
                tag = "vital_steps",
                onClick = { actions.onOpenMetric(MetricType.STEPS, date) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                footnote = s.stepsGoalPct?.let { stringResource(R.string.today_steps_goal, it) }
            )
        }
    }
    item {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VitalCard(
                label = R.string.metric_spo2,
                accent = WatchTheme.colors.metricSpo2,
                value = s.spo2Avg?.toString(),
                unit = stringResource(R.string.unit_percent),
                tag = "vital_spo2",
                onClick = { actions.onOpenMetric(MetricType.SPO2, date) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            HrvStressCard(
                s = s,
                onClick = { actions.onOpenMetric(MetricType.STRESS_HRV, date) },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
    }
    helioReadinessItems(uiState, date, actions)
    item { BodyCard(uiState, actions) { actions.onOpenMetric(MetricType.BODY_WEIGHT, date) } }
    item { NoteCard(uiState, actions) }
}

@Suppress("LongMethod")
private fun androidx.compose.foundation.lazy.LazyListScope.helioReadinessItems(
    uiState: TodayUiState,
    date: String,
    actions: TodayActions
) {
    val helio = uiState.helioReadiness ?: return
    if (!helio.hasAnyMetric) return
    if (helio.biochargeScore != null || helio.paiScore != null || uiState.osaScore != null) {
        item {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                helio.biochargeScore?.let { bc ->
                    VitalCard(
                        label = R.string.helio_metric_biocharge,
                        accent = WatchTheme.colors.metricEnergy,
                        value = bc.toString(),
                        unit = stringResource(R.string.unit_pts),
                        tag = "helio_biocharge",
                        onClick = { actions.onOpenMetric(MetricType.ENERGY, date) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                helio.paiScore?.let { pai ->
                    VitalCard(
                        label = R.string.helio_metric_pai,
                        accent = WatchTheme.colors.metricHrv,
                        value = String.format(Locale.US, "%.0f", pai),
                        unit = stringResource(R.string.unit_pts),
                        tag = "helio_pai",
                        onClick = { actions.onOpenMetric(MetricType.HEART_RATE, date) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                uiState.osaScore?.let { osa ->
                    VitalCard(
                        label = R.string.helio_metric_osa,
                        accent = WatchTheme.colors.metricSpo2,
                        value = osa.toString(),
                        unit = null,
                        tag = "helio_osa",
                        onClick = { actions.onOpenMetric(MetricType.SPO2, date) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
    }
    if (helio.avgSkinTempC != null || helio.avgRespRateBpm != null) {
        item {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                helio.avgSkinTempC?.let { tempC ->
                    VitalCard(
                        label = R.string.helio_metric_skin_temp,
                        accent = WatchTheme.colors.metricSteps,
                        value = String.format(Locale.US, "%.2f", tempC),
                        unit = stringResource(R.string.helio_skin_temp_unit),
                        tag = "helio_skin_temp",
                        onClick = { actions.onOpenMetric(MetricType.SKIN_TEMP, date) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        footnote = helio.skinTempDeltaC?.let {
                            stringResource(R.string.helio_skin_temp_delta_format, it)
                        }
                    )
                }
                helio.avgRespRateBpm?.let { rr ->
                    VitalCard(
                        label = R.string.helio_metric_resp_rate,
                        accent = WatchTheme.colors.metricSpo2,
                        value = String.format(Locale.US, "%.1f", rr),
                        unit = stringResource(R.string.helio_resp_rate_unit),
                        tag = "helio_resp_rate",
                        onClick = { actions.onOpenMetric(MetricType.RESPIRATORY_RATE, date) },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun recoveryText(label: RecoveryLabel): String = stringResource(
    when (label) {
        RecoveryLabel.CHARGED -> R.string.recovery_charged
        RecoveryLabel.STEADY -> R.string.recovery_steady
        RecoveryLabel.LOW -> R.string.recovery_low
        RecoveryLabel.DEPLETED -> R.string.recovery_depleted
    }
)

@Composable
private fun EnergyHero(summary: DaySummary, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    val score = summary.energyCurrent
    WatchCard(onClick = onClick, modifier = Modifier.testTag("today_energy")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(140.dp)) {
                EnergyArc(score, colors)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (score == null) {
                        EmptyMetricValue(style = MaterialTheme.typography.displaySmall)
                    } else {
                        Text(
                            score.toString(),
                            style = MaterialTheme.typography.displaySmall.tabularNumerals(),
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                    }
                    Text(
                        stringResource(R.string.today_energy_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                }
            }
            Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                summary.recovery?.let {
                    Text(recoveryText(it), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                }
                summary.energyPeak?.let {
                    Spacer(Modifier.height(6.dp))
                    MetricPill(stringResource(R.string.today_energy_peak, it), accentColor = colors.metricEnergy)
                }
                Spacer(Modifier.height(10.dp))
                EnergySparkline(summary, colors)
            }
        }
    }
}

@Composable
private fun EnergyArc(score: Int?, colors: WatchColors) {
    Canvas(Modifier.fillMaxSize()) {
        val stroke = 14.dp.toPx()
        val inset = stroke / 2 + 6.dp.toPx()
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        drawCircle(
            Brush.radialGradient(
                listOf(colors.metricEnergy.copy(alpha = if (score == null) 0f else 0.22f), Color.Transparent)
            ),
            radius = size.minDimension / 2
        )
        drawArc(
            colors.borderSubtle,
            ARC_START,
            ARC_SWEEP,
            false,
            Offset(inset, inset),
            arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
        if (score != null) {
            drawArc(
                colors.metricEnergy,
                ARC_START,
                ARC_SWEEP * score.coerceIn(0, 100) / 100f,
                false,
                Offset(inset, inset),
                arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun EnergySparkline(summary: DaySummary, colors: WatchColors) {
    if (summary.energySeries.size < 2) return
    Canvas(Modifier.fillMaxWidth().height(36.dp).testTag("energy_sparkline")) {
        val path = Path()
        summary.energySeries.forEachIndexed { i, p ->
            val x = p.slotIndex.toFloat() / (ENERGY_SLOTS - 1) * size.width
            val y = size.height - p.score.coerceIn(0, 100) / 100f * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, colors.metricEnergy, style = Stroke(3f, cap = StrokeCap.Round))
    }
}

@Composable
private fun SleepCard(sleep: SleepSummary?, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(onClick = onClick, modifier = Modifier.testTag("today_sleep")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            MetricPill(stringResource(R.string.today_sleep_title), accentColor = colors.sleepDeep)
            if (sleep?.isGroundTruth == true) {
                Text(
                    sleep.quality?.let { stringResource(R.string.today_sleep_ground_truth, it.toString()) }
                        ?: stringResource(R.string.today_sleep_ground_truth_plain),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.stressMedium,
                    modifier = Modifier.testTag("sleep_ground_truth_badge")
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (sleep == null) {
            Text(
                stringResource(R.string.today_sleep_none),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted
            )
            return@WatchCard
        }
        Text(
            MetricChartBuilder.formatDuration(sleep.totalMin),
            style = MaterialTheme.typography.headlineMedium.tabularNumerals(),
            color = colors.textPrimary
        )
        if (sleep.bedtime != null && sleep.wakeTime != null) {
            Text(
                stringResource(R.string.today_sleep_timeline, sleep.bedtime, sleep.wakeTime),
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
        if (sleep.hasStages) {
            Spacer(Modifier.height(10.dp))
            SleepStageBar(sleep, colors)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                sleep.deepMin?.let { StageTotal(R.string.sleep_stage_deep, colors.sleepDeep, it) }
                sleep.remMin?.let { StageTotal(R.string.sleep_stage_rem, colors.sleepRem, it) }
            }
        }
    }
}

@Composable
private fun StageTotal(@StringRes label: Int, color: Color, minutes: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Text(
            " " + stringResource(label) + " " + MetricChartBuilder.formatDuration(minutes),
            style = MaterialTheme.typography.labelMedium.tabularNumerals(),
            color = WatchTheme.colors.textSecondary
        )
    }
}

@Composable
private fun SleepStageBar(sleep: SleepSummary, colors: WatchColors) {
    val parts = listOf(
        (sleep.deepMin ?: 0) to colors.sleepDeep,
        (sleep.remMin ?: 0) to colors.sleepRem,
        (sleep.lightMin ?: 0) to colors.sleepLight,
        (sleep.awakeMin ?: 0) to colors.sleepAwake
    )
    val total = parts.sumOf { it.first }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).testTag("sleep_stage_bar")) {
        var x = 0f
        parts.forEach { (min, color) ->
            val w = size.width * min / total
            if (w > 0f) drawRect(color, Offset(x, 0f), Size(w, size.height))
            x += w
        }
    }
}

@Composable
private fun VitalCard(
    @StringRes label: Int,
    accent: Color,
    value: String?,
    unit: String?,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    footnote: String? = null
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = modifier.heightIn(min = 128.dp).testTag(tag), onClick = onClick) {
        MetricPill(stringResource(label), accentColor = accent)
        Spacer(Modifier.height(10.dp))
        if (value == null) {
            EmptyMetricValue(unit = unit)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value,
                    style = MaterialTheme.typography.headlineMedium.tabularNumerals(),
                    color = colors.textPrimary
                )
                if (!unit.isNullOrBlank()) {
                    Text(
                        " $unit",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f, fill = true))
        Text(
            text = footnote.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun HrvStressCard(s: DaySummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    WatchCard(modifier = modifier.heightIn(min = 128.dp).testTag("vital_hrv_stress"), onClick = onClick) {
        MetricPill(stringResource(R.string.metric_hrv), accentColor = colors.metricHrv)
        Spacer(Modifier.height(10.dp))
        if (s.hrv == null) {
            EmptyMetricValue(unit = stringResource(R.string.unit_ms))
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    s.hrv.toString(),
                    style = MaterialTheme.typography.headlineMedium.tabularNumerals(),
                    color = colors.textPrimary
                )
                Text(
                    " " + stringResource(R.string.unit_ms),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }
        Spacer(Modifier.weight(1f, fill = true))
        val zone = s.stressZone
        if (zone != null) {
            val (label, color) = when (zone) {
                StressZone.RELAXED -> R.string.stress_zone_relaxed to colors.stressRelaxed
                StressZone.NORMAL -> R.string.stress_zone_normal to colors.stressNormal
                StressZone.MEDIUM -> R.string.stress_zone_medium to colors.stressMedium
                StressZone.HIGH -> R.string.stress_zone_high to colors.stressHigh
            }
            Text(
                stringResource(R.string.metric_stress) + " · " + stringResource(label),
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1
            )
        } else {
            Text(
                text = "",
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BodyCard(uiState: TodayUiState, actions: TodayActions, onOpen: () -> Unit) {
    val colors = WatchTheme.colors
    val body = uiState.body
    WatchCard(onClick = onOpen, modifier = Modifier.testTag("today_body")) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MetricPill(stringResource(R.string.today_body_title), accentColor = colors.metricSteps)
            TextButton(onClick = actions.onLogWeight) { Text(stringResource(R.string.today_body_log)) }
        }
        if (body == null) {
            Text(
                stringResource(R.string.today_body_none),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted
            )
            return@WatchCard
        }
        Text(
            UnitFormatter.formatWeight(body.weight.weightKg, body.unitSystem),
            style = MaterialTheme.typography.headlineMedium.tabularNumerals(),
            color = colors.textPrimary
        )
        val bmiText = body.bmi?.let {
            val cat = body.bmiCategory?.let { c ->
                stringResource(
                    when (c) {
                        BmiCategory.UNDERWEIGHT -> R.string.bmi_underweight
                        BmiCategory.NORMAL -> R.string.bmi_normal
                        BmiCategory.OVERWEIGHT -> R.string.bmi_overweight
                        BmiCategory.OBESE -> R.string.bmi_obese
                    }
                )
            }.orEmpty()
            stringResource(R.string.body_bmi_format, it, cat)
        }
        val delta = body.delta30dKg?.let {
            stringResource(R.string.body_delta_30d_format, UnitFormatter.formatWeightDelta(it, body.unitSystem))
        }
        listOfNotNull(bmiText, delta).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall.tabularNumerals(), color = colors.textSecondary)
        }
    }
}

@Composable
private fun NoteCard(uiState: TodayUiState, actions: TodayActions) {
    val colors = WatchTheme.colors
    val note = uiState.notePreview
    WatchCard(onClick = actions.onOpenNotes, modifier = Modifier.testTag("today_note")) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MetricPill(stringResource(R.string.today_note_title), accentColor = colors.metricHrv)
            TextButton(onClick = actions.onOpenNotes) { Text(stringResource(R.string.today_note_edit)) }
        }
        if (note == null) {
            Text(
                stringResource(R.string.today_note_none),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted
            )
        } else {
            if (note.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    note.tags.take(4).forEach { MetricPill(it, showDot = false) }
                }
            }
            if (note.snippet.isNotBlank()) {
                Text(
                    note.snippet,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 3
                )
            }
        }
    }
}
