package com.watchcompanion.app.ui.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.components.WatchDateHeader
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import com.watchcompanion.app.ui.watch.rememberBlePermissionGate
import java.time.LocalDate

private val NavBarClearance = 104.dp

@StringRes
fun MetricType.titleRes(): Int = when (this) {
    MetricType.ENERGY -> R.string.metric_energy
    MetricType.SLEEP -> R.string.metric_sleep
    MetricType.HEART_RATE -> R.string.metric_heart_rate
    MetricType.STEPS -> R.string.metric_steps
    MetricType.STRESS_HRV -> R.string.today_hrv_stress
    MetricType.SPO2 -> R.string.metric_spo2
    MetricType.BODY_WEIGHT -> R.string.metric_weight
    MetricType.BATTERY -> R.string.metric_battery
    MetricType.SKIN_TEMP -> R.string.helio_metric_skin_temp
    MetricType.RESPIRATORY_RATE -> R.string.helio_metric_resp_rate
}

@StringRes
private fun PanelTitle.res(): Int = when (this) {
    PanelTitle.ENERGY -> R.string.panel_energy
    PanelTitle.SLEEP -> R.string.panel_sleep
    PanelTitle.HEART_RATE -> R.string.panel_heart_rate
    PanelTitle.STEPS -> R.string.panel_steps
    PanelTitle.STRESS -> R.string.panel_stress
    PanelTitle.HRV -> R.string.panel_hrv
    PanelTitle.SPO2 -> R.string.panel_spo2
    PanelTitle.WEIGHT -> R.string.panel_weight
    PanelTitle.BMI -> R.string.panel_bmi
    PanelTitle.BATTERY -> R.string.panel_battery
    PanelTitle.SKIN_TEMP -> R.string.helio_metric_skin_temp
    PanelTitle.RESPIRATORY_RATE -> R.string.helio_metric_resp_rate
}

@StringRes
private fun SummaryKind.res(): Int = when (this) {
    SummaryKind.AVERAGE -> R.string.detail_summary_average
    SummaryKind.TOTAL -> R.string.detail_summary_total
    SummaryKind.LATEST -> R.string.detail_summary_latest
    SummaryKind.PEAK -> R.string.detail_summary_peak
}

@Suppress("CyclomaticComplexMethod")
@StringRes
private fun StatKey.res(): Int = when (this) {
    StatKey.CURRENT -> R.string.stat_current
    StatKey.PEAK -> R.string.stat_peak
    StatKey.AVERAGE -> R.string.stat_average
    StatKey.LOWEST -> R.string.stat_lowest
    StatKey.RESTING_HR -> R.string.stat_resting_hr
    StatKey.HR_MIN -> R.string.stat_hr_min
    StatKey.HR_MAX -> R.string.stat_hr_max
    StatKey.STEPS_TOTAL -> R.string.stat_steps_total
    StatKey.GOAL_PCT -> R.string.stat_goal_pct
    StatKey.DAILY_AVG -> R.string.stat_daily_avg
    StatKey.BEST_DAY -> R.string.stat_best_day
    StatKey.GOAL_DAYS -> R.string.stat_goal_days
    StatKey.STRESS_AVG -> R.string.stat_stress_avg
    StatKey.RELAXED_PCT -> R.string.stat_relaxed_pct
    StatKey.HRV_AVG -> R.string.stat_hrv_avg
    StatKey.SPO2_MIN -> R.string.stat_spo2_min
    StatKey.SPO2_MAX -> R.string.stat_spo2_max
    StatKey.SLEEP_TOTAL -> R.string.stat_sleep_total
    StatKey.SLEEP_DEEP -> R.string.stat_sleep_deep
    StatKey.SLEEP_REM -> R.string.stat_sleep_rem
    StatKey.SLEEP_LIGHT -> R.string.stat_sleep_light
    StatKey.SLEEP_AWAKE -> R.string.stat_sleep_awake
    StatKey.WEIGHT_LATEST -> R.string.stat_weight_latest
    StatKey.BMI -> R.string.stat_bmi
    StatKey.DELTA_30D -> R.string.stat_delta_30d
    StatKey.LAST_CHARGED -> R.string.stat_last_charged
}

@Composable
fun ValueUnit.label(): String? = when (this) {
    ValueUnit.BPM -> stringResource(R.string.unit_bpm)
    ValueUnit.PERCENT -> stringResource(R.string.unit_percent)
    ValueUnit.MS -> stringResource(R.string.unit_ms)
    ValueUnit.STEPS -> stringResource(R.string.unit_steps)
    ValueUnit.POINTS -> stringResource(R.string.unit_pts)
    ValueUnit.KG -> stringResource(R.string.unit_kg)
    ValueUnit.LB -> stringResource(R.string.unit_lb)
    ValueUnit.BMI -> stringResource(R.string.unit_bmi)
    ValueUnit.CELSIUS -> stringResource(R.string.helio_skin_temp_unit)
    ValueUnit.BREATHS_PER_MIN -> stringResource(R.string.helio_resp_rate_unit)
    ValueUnit.MINUTES, ValueUnit.NONE -> null
}

private data class Readout(val value: String, val unit: String?, val caption: String)

@Suppress("CyclomaticComplexMethod")
@Composable
fun MetricDetailScreen(
    uiState: MetricDetailUiState,
    onBackClick: () -> Unit,
    onSelectRange: (DetailRange) -> Unit,
    modifier: Modifier = Modifier,
    onStepDate: (Long) -> Unit = {},
    onSelectDate: (LocalDate) -> Unit = {},
    isWatchPaired: Boolean = false,
    isBleBusy: Boolean = false,
    onStartLiveMeasurement: (LiveMetricType) -> Unit = {},
    onBlePermissionDeny: () -> Unit = {},
    hasBlePermissionsOverride: Boolean? = null
) {
    val colors = WatchTheme.colors
    var scrub by remember { mutableStateOf<Readout?>(null) }
    val bleGate = rememberBlePermissionGate(
        onDeny = onBlePermissionDeny,
        hasPermissionsOverride = hasBlePermissionsOverride
    )
    val first = uiState.content.panels.firstOrNull()
    val summaryUnit = first?.unit?.label()
    val summaryCaption = first?.summaryKind?.res()?.let { stringResource(it) }.orEmpty()
    val defaultReadout = first?.summaryReadout?.let { Readout(it, summaryUnit, summaryCaption) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("screen_metric_detail")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = colors.textPrimary
                )
            }
            Column {
                Text(
                    stringResource(uiState.metric.titleRes()),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    uiState.range.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        WatchDateHeader(
            selectedDate = uiState.endDate,
            todayDate = uiState.todayDate,
            onStepDate = { delta ->
                scrub = null
                onStepDate(delta)
            },
            onSelectDate = { picked ->
                scrub = null
                onSelectDate(picked)
            },
            allowFutureDates = false,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        ReadoutPill(scrub ?: defaultReadout)

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            uiState.metric.ranges.forEach { r ->
                FilterChip(
                    selected = r == uiState.range,
                    onClick = {
                        scrub = null
                        onSelectRange(r)
                    },
                    label = { Text(r.label) },
                    modifier = Modifier.testTag("range_${r.label}")
                )
            }
        }

        if (isWatchPaired) {
            MeasureLiveBar(
                metric = uiState.metric,
                enabled = !isBleBusy,
                onMeasure = { liveMetric -> bleGate { onStartLiveMeasurement(liveMetric) } }
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = NavBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uiState.loaded && uiState.content.isTotallyEmpty) EmptyRangeCard()
            uiState.content.hypnogram?.let { hyp -> HypnogramPanel(hyp) { scrub = it } }
            uiState.content.panels.forEach { panel ->
                if (!panel.hasData) return@forEach
                val unit = panel.unit.label()
                WatchCard {
                    SectionHeader(stringResource(panel.title.res()))
                    Spacer(Modifier.height(8.dp))
                    InteractiveChart(
                        spec = panel,
                        onScrub = { p ->
                            scrub = p?.let { Readout(it.readout ?: "—", unit, it.label) }
                        }
                    )
                    if (panel.reference != null) {
                        val refLabel = when (panel.title) {
                            PanelTitle.STEPS -> stringResource(R.string.detail_goal_line)
                            PanelTitle.BATTERY -> stringResource(R.string.detail_low_battery_line)
                            else -> stringResource(R.string.detail_dip_line)
                        }
                        Text(
                            "- - $refLabel ${panel.reference.toInt()}",
                            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                            color = colors.textMuted
                        )
                    }
                }
            }
            if (uiState.content.stats.any { it.value != null }) {
                StatsGrid(uiState.content.stats)
            }
        }
    }
}

@Composable
private fun ReadoutPill(readout: Readout?) {
    val colors = WatchTheme.colors
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.bgElevated)
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) {}
                .testTag("scrub_readout"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                readout?.value ?: stringResource(R.string.empty_metric_placeholder),
                style = MaterialTheme.typography.headlineSmall.tabularNumerals(),
                color = if (readout == null) colors.textMuted else colors.textPrimary
            )
            readout?.unit?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary) }
            if (readout != null && readout.caption.isNotEmpty()) {
                Box(Modifier.size(4.dp).clip(CircleShape).background(colors.textMuted))
                Text(
                    readout.caption,
                    style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun StatsGrid(stats: List<StatItem>) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("detail_stats")) {
        stats.chunked(2).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                row.forEach { stat ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(stat.key.res()),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textMuted
                        )
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                stat.value ?: stringResource(R.string.empty_metric_placeholder),
                                style = MaterialTheme.typography.titleLarge.tabularNumerals(),
                                color = if (stat.value == null) colors.textMuted else colors.textPrimary
                            )
                            if (stat.value != null) {
                                stat.unit.label()?.let {
                                    Text(
                                        " $it",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HypnogramPanel(hyp: HypnogramSpec, onReadout: (Readout?) -> Unit) {
    val labels = mapOf(
        HypStage.DEEP to stringResource(R.string.sleep_stage_deep),
        HypStage.REM to stringResource(R.string.sleep_stage_rem),
        HypStage.LIGHT to stringResource(R.string.sleep_stage_light),
        HypStage.AWAKE to stringResource(R.string.sleep_stage_awake),
        HypStage.NAP to stringResource(R.string.sleep_stage_nap)
    )
    WatchCard {
        SectionHeader(stringResource(R.string.panel_sleep))
        Spacer(Modifier.height(8.dp))
        HypnogramChart(
            spec = hyp,
            onScrub = { b ->
                onReadout(
                    b?.let {
                        Readout(MetricChartBuilder.formatDuration(it.durationMin), null, labels.getValue(it.stage))
                    }
                )
            }
        )
    }
}

private val MetricDetailContent.isTotallyEmpty: Boolean
    get() = !hasData && stats.all { it.value == null }

@Composable
private fun MeasureLiveBar(metric: MetricType, enabled: Boolean, onMeasure: (LiveMetricType) -> Unit) {
    val actions = when (metric) {
        MetricType.HEART_RATE -> listOf(
            LiveMetricType.HR to (R.string.detail_measure_live to "detail_measure_live_hr")
        )
        MetricType.SPO2 -> listOf(
            LiveMetricType.SPO2 to (R.string.detail_measure_live to "detail_measure_live_spo2")
        )
        MetricType.STRESS_HRV -> listOf(
            LiveMetricType.HRV to (R.string.detail_measure_hrv to "detail_measure_live_hrv"),
            LiveMetricType.STRESS to (R.string.detail_measure_stress to "detail_measure_live_stress")
        )
        else -> emptyList()
    }
    if (actions.isEmpty()) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        actions.forEach { (liveMetric, labelAndTag) ->
            OutlinedButton(
                onClick = { onMeasure(liveMetric) },
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag(labelAndTag.second)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sensors,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(text = stringResource(labelAndTag.first))
            }
        }
    }
}

@Composable
private fun EmptyRangeCard() {
    WatchCard {
        Text(
            stringResource(R.string.detail_empty_range),
            style = MaterialTheme.typography.bodyMedium,
            color = WatchTheme.colors.textSecondary,
            modifier = Modifier.testTag("detail_empty")
        )
    }
}
