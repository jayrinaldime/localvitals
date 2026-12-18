package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.BodyHeightEntity
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.domain.BmiCategory
import com.watchcompanion.app.domain.BodyMetricsCalculator
import com.watchcompanion.app.domain.HeightUnit
import com.watchcompanion.app.domain.OmronRating
import com.watchcompanion.app.domain.OmronRatings
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.domain.WeightTrendPoint
import com.watchcompanion.app.domain.WeightUnit
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val BodyNavClearance = 104.dp

private enum class BodyRangeOption(val key: String, val labelRes: Int) {
    ONE_DAY("1D", R.string.body_range_1d),
    THIRTY_DAYS("30D", R.string.body_range_30d),
    NINETY_DAYS("90D", R.string.body_range_90d),
    ONE_YEAR("1Y", R.string.body_range_1y),
    ALL("ALL", R.string.body_range_all)
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun BodyLogsContent(
    uiState: BodyLogsUiState,
    onSelectFilter: (BodyHistoryFilter) -> Unit,
    onSaveWeight: (
        existingClientUuid: String?,
        localDate: String,
        weightInputInUnit: Double?,
        bodyFatPct: Double?,
        notes: String
    ) -> BodyValidationError?,
    onDeleteWeight: (String) -> Unit,
    onSaveHeightMetric: (
        existingClientUuid: String?,
        localDate: String,
        heightCmInput: Double?,
        notes: String
    ) -> BodyValidationError?,
    onSaveHeightImperial: (
        existingClientUuid: String?,
        localDate: String,
        feet: Int?,
        inches: Double?,
        notes: String
    ) -> BodyValidationError?,
    onDeleteHeight: (String) -> Unit,
    modifier: Modifier = Modifier,
    onUpdateScaleNotes: (String, String) -> Unit = { _, _ -> },
    onOpenTapeCapture: (String?) -> Unit = {},
    onDeleteTapeSession: (String) -> Unit = {}
) {
    var showWeightSheet by remember { mutableStateOf(false) }
    var editingWeight by remember { mutableStateOf<BodyWeightEntity?>(null) }
    var inspectingScaleWeight by remember { mutableStateOf<BodyWeightEntity?>(null) }
    var showHeightSheet by remember { mutableStateOf(false) }
    var editingHeight by remember { mutableStateOf<BodyHeightEntity?>(null) }
    var selectedRange by remember { mutableStateOf(BodyRangeOption.THIRTY_DAYS) }
    var showScaleDetailSheet by remember { mutableStateOf<BodyWeightEntity?>(null) }
    var showTapeDetailSheet by remember { mutableStateOf(false) }
    var inspectingTapeSession by remember {
        mutableStateOf<com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity?>(null)
    }

    val anchorDate = remember(uiState.latestWeight?.localDate, uiState.todayDate) {
        uiState.latestWeight?.localDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: uiState.todayDate
    }
    val cutoffDate = remember(selectedRange, anchorDate) {
        when (selectedRange) {
            BodyRangeOption.ONE_DAY -> anchorDate.minusDays(1).toString()
            BodyRangeOption.THIRTY_DAYS -> anchorDate.minusDays(30).toString()
            BodyRangeOption.NINETY_DAYS -> anchorDate.minusDays(90).toString()
            BodyRangeOption.ONE_YEAR -> anchorDate.minusYears(1).toString()
            BodyRangeOption.ALL -> null
        }
    }
    val rangeWeightsDesc = remember(uiState.weightLogs, selectedRange, cutoffDate) {
        when {
            selectedRange == BodyRangeOption.ONE_DAY -> uiState.weightLogs.take(2)
            cutoffDate != null -> uiState.weightLogs.filter { it.localDate >= cutoffDate }
            else -> uiState.weightLogs
        }
    }
    val rangeScaleDesc = remember(uiState.weightLogs, selectedRange, cutoffDate) {
        val allScale = uiState.weightLogs.filter { it.source == "ble_scale" }
        when {
            selectedRange == BodyRangeOption.ONE_DAY -> allScale.take(2)
            cutoffDate != null -> allScale.filter { it.localDate >= cutoffDate }
            else -> allScale
        }
    }
    val latestScale = uiState.latestScaleEntry
        ?: remember(uiState.weightLogs) { uiState.weightLogs.firstOrNull { it.source == "ble_scale" } }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("body_content"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = BodyNavClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                BodyRangeSelectorBar(
                    selectedRange = selectedRange,
                    onSelectRange = { selectedRange = it }
                )
            }

            item {
                WeightSummaryCard(
                    uiState = uiState,
                    selectedRange = selectedRange,
                    rangeWeightsDesc = rangeWeightsDesc
                )
            }

            if (latestScale != null) {
                item {
                    val baselineScale = rangeScaleDesc.lastOrNull()?.takeIf { it.clientUuid != latestScale.clientUuid }
                    ScaleCompositionCard(
                        entry = latestScale,
                        baselineEntry = baselineScale,
                        isMixedMode = uiState.latestWeight != null && uiState.latestWeight.source != "ble_scale",
                        weightUnit = uiState.weightUnit,
                        onClickDetails = { showScaleDetailSheet = latestScale }
                    )
                }
            }

            item {
                BodyMeasurementsCard(
                    sessionsDesc = uiState.tapeSessions,
                    measurementsBySession = uiState.tapeMeasurementsBySession,
                    customParts = uiState.tapeCustomParts,
                    effectiveHeightCm = uiState.effectiveHeightCm,
                    tapeUnit = uiState.tapeUnit,
                    rangeKey = selectedRange.key,
                    onClickDetails = { showTapeDetailSheet = true }
                )
            }

            item {
                BodyRecentEntriesSection(
                    uiState = uiState,
                    onSelectFilter = onSelectFilter,
                    onInspectScaleWeight = { entry -> inspectingScaleWeight = entry },
                    onEditManualWeight = { entry ->
                        editingWeight = entry
                        showWeightSheet = true
                    },
                    onEditHeight = { entry ->
                        editingHeight = entry
                        showHeightSheet = true
                    },
                    onInspectTapeSession = { session -> inspectingTapeSession = session }
                )
            }
        }

        if (uiState.activeUserId != null) {
            BodyFabSpeedDial(
                onBodyMeasurementClick = { onOpenTapeCapture(null) },
                onWeightClick = {
                    editingWeight = null
                    showWeightSheet = true
                },
                onHeightClick = {
                    editingHeight = null
                    showHeightSheet = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = BodyNavClearance)
            )
        }
    }

    if (showWeightSheet) {
        WeightEntrySheet(
            unitSystem = uiState.unitSystem,
            weightUnit = uiState.weightUnit,
            defaultDate = uiState.todayDate,
            editingEntry = editingWeight,
            onSave = onSaveWeight,
            onDelete = onDeleteWeight,
            onDismiss = {
                showWeightSheet = false
                editingWeight = null
            }
        )
    }

    (inspectingScaleWeight ?: showScaleDetailSheet)?.let { detailEntry ->
        val baselineScale = rangeScaleDesc.lastOrNull()?.takeIf { it.clientUuid != detailEntry.clientUuid }
        ScaleDetailModalSheet(
            entry = detailEntry,
            scaleHistoryDesc = rangeScaleDesc,
            baselineEntry = baselineScale,
            effectiveHeightCm = uiState.effectiveHeightCm,
            weightUnit = uiState.weightUnit,
            onSaveNotes = onUpdateScaleNotes,
            onDelete = onDeleteWeight,
            onDismiss = {
                inspectingScaleWeight = null
                showScaleDetailSheet = null
            }
        )
    }

    if (showHeightSheet) {
        HeightEntrySheet(
            unitSystem = uiState.unitSystem,
            heightUnit = uiState.heightUnit,
            defaultDate = uiState.todayDate,
            editingEntry = editingHeight,
            onSaveMetric = onSaveHeightMetric,
            onSaveImperial = onSaveHeightImperial,
            onDelete = onDeleteHeight,
            onDismiss = {
                showHeightSheet = false
                editingHeight = null
            }
        )
    }

    if (showTapeDetailSheet) {
        TapeDetailModalSheet(
            sessionsDesc = uiState.tapeSessions,
            measurementsBySession = uiState.tapeMeasurementsBySession,
            customParts = uiState.tapeCustomParts,
            effectiveHeightCm = uiState.effectiveHeightCm,
            sex = uiState.sex,
            tapeUnit = uiState.tapeUnit,
            rangeKey = selectedRange.key,
            onDismiss = { showTapeDetailSheet = false }
        )
    }

    inspectingTapeSession?.let { session ->
        TapeSessionDetailSheet(
            session = session,
            partsCm = uiState.tapeMeasurementsBySession[session.clientUuid].orEmpty(),
            customParts = uiState.tapeCustomParts,
            tapeUnit = uiState.tapeUnit,
            onEditSession = { uuid -> onOpenTapeCapture(uuid) },
            onDeleteSession = onDeleteTapeSession,
            onDismiss = { inspectingTapeSession = null }
        )
    }
}

@Composable
private fun BodyRangeSelectorBar(selectedRange: BodyRangeOption, onSelectRange: (BodyRangeOption) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("body_range_bar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BodyRangeOption.entries.forEach { option ->
            FilterChip(
                selected = selectedRange == option,
                onClick = { onSelectRange(option) },
                label = {
                    Text(
                        text = stringResource(option.labelRes),
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                modifier = Modifier.testTag("body_range_${option.key.lowercase(Locale.US)}")
            )
        }
    }
}

@Composable
private fun WeightSummaryCard(
    uiState: BodyLogsUiState,
    selectedRange: BodyRangeOption,
    rangeWeightsDesc: List<BodyWeightEntity>
) {
    val colors = WatchTheme.colors
    val trendPoints = remember(rangeWeightsDesc) { BodyMetricsCalculator.buildWeightTrend(rangeWeightsDesc) }

    WatchCard(modifier = Modifier.testTag("body_summary_card")) {
        val latestWeight = uiState.latestWeight
        if (latestWeight == null) {
            Column(
                modifier = Modifier.testTag("body_empty_state"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.body_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.body_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                uiState.effectiveHeightCm?.let { heightCm ->
                    Text(
                        text = stringResource(
                            R.string.body_height_summary_format,
                            UnitFormatter.formatHeight(heightCm, uiState.heightUnit)
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.textMuted
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.body_section_weight).uppercase(),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textMuted
                        )
                        SourceTagPill(
                            label = stringResource(
                                if (latestWeight.source == "ble_scale") {
                                    R.string.body_source_omron_scale
                                } else {
                                    R.string.body_source_manual
                                }
                            ),
                            isScale = latestWeight.source == "ble_scale"
                        )
                    }
                    Text(
                        text = UnitFormatter.formatWeight(latestWeight.weightKg, uiState.weightUnit),
                        style = MaterialTheme.typography.headlineMedium.tabularNumerals(),
                        color = colors.textPrimary,
                        modifier = Modifier.testTag("body_latest_weight")
                    )
                }

                uiState.effectiveHeightCm?.let { heightCm ->
                    Text(
                        text = stringResource(
                            R.string.body_height_summary_format,
                            UnitFormatter.formatHeight(heightCm, uiState.heightUnit)
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            BodyMetricsSubtitleRow(
                uiState = uiState,
                rangeWeightsDesc = rangeWeightsDesc,
                selectedRange = selectedRange
            )

            if (trendPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                BodyWeightSparkline(
                    points = trendPoints,
                    weightUnit = uiState.weightUnit
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            WeightRangeStatsFooter(
                selectedRange = selectedRange,
                rangeWeightsDesc = rangeWeightsDesc,
                weightUnit = uiState.weightUnit
            )
        }
    }
}

@Composable
private fun SourceTagPill(label: String, isScale: Boolean) {
    val colors = WatchTheme.colors
    val tint = if (isScale) colors.metricEnergy else colors.textSecondary
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun BodyMetricsSubtitleRow(
    uiState: BodyLogsUiState,
    rangeWeightsDesc: List<BodyWeightEntity>,
    selectedRange: BodyRangeOption
) {
    val colors = WatchTheme.colors
    val deltaKg = remember(rangeWeightsDesc, selectedRange, uiState.weightDelta30dKg) {
        if (rangeWeightsDesc.size >= 2) {
            rangeWeightsDesc.first().weightKg - rangeWeightsDesc.last().weightKg
        } else {
            uiState.weightDelta30dKg
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val bmi = uiState.bmi
        val category = uiState.bmiCategory
        if (bmi != null && category != null) {
            val categoryLabel = stringResource(category.labelRes())
            Text(
                text = stringResource(R.string.body_bmi_format, bmi, categoryLabel),
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = category.accentColor(),
                modifier = Modifier.testTag("body_bmi_readout")
            )
        }

        deltaKg?.let { dKg ->
            val deltaText = UnitFormatter.formatWeightDelta(dKg, uiState.weightUnit)
            Text(
                text = stringResource(R.string.body_period_delta_format, deltaText),
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary,
                modifier = Modifier.testTag("body_delta_30d")
            )
        }
    }
}

@Composable
private fun WeightRangeStatsFooter(
    selectedRange: BodyRangeOption,
    rangeWeightsDesc: List<BodyWeightEntity>,
    weightUnit: WeightUnit
) {
    val colors = WatchTheme.colors
    if (rangeWeightsDesc.isEmpty()) {
        Text(
            text = stringResource(R.string.body_no_logs_in_range, stringResource(selectedRange.labelRes)),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted
        )
    } else if (selectedRange == BodyRangeOption.ONE_DAY) {
        if (rangeWeightsDesc.size >= 2) {
            val delta = rangeWeightsDesc[0].weightKg - rangeWeightsDesc[1].weightKg
            val deltaStr = UnitFormatter.formatWeightDelta(delta, weightUnit)
            Text(
                text = stringResource(R.string.body_prev_weigh_in_format, deltaStr, rangeWeightsDesc[1].localDate),
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
    } else {
        val sorted = remember(rangeWeightsDesc) { rangeWeightsDesc.map { it.weightKg }.sorted() }
        val minKg = sorted.first()
        val maxKg = sorted.last()
        val meanKg = sorted.average()
        val medKg = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatPill(stringResource(R.string.body_stat_min), UnitFormatter.formatWeight(minKg, weightUnit))
            StatPill(stringResource(R.string.body_stat_max), UnitFormatter.formatWeight(maxKg, weightUnit))
            StatPill(stringResource(R.string.body_stat_mean), UnitFormatter.formatWeight(meanKg, weightUnit))
            StatPill(stringResource(R.string.body_stat_med), UnitFormatter.formatWeight(medKg, weightUnit))
        }
    }
}

@Composable
private fun BodyWeightSparkline(points: List<WeightTrendPoint>, weightUnit: WeightUnit) {
    val colors = WatchTheme.colors
    val minKg = remember(points) { points.minOf { it.weightKg } }
    val maxKg = remember(points) { points.maxOf { it.weightKg } }
    val lineColor = colors.metricEnergy
    val guideColor = colors.borderSubtle
    var scrubbedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val activeIdx = scrubbedIndex?.coerceIn(0, points.lastIndex)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val topText = activeIdx?.let { idx ->
                val pt = points[idx]
                "${pt.localDate} · ${UnitFormatter.formatWeight(pt.weightKg, weightUnit)}"
            } ?: UnitFormatter.formatWeight(maxKg, weightUnit)
            Text(
                text = topText,
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = if (activeIdx != null) colors.textPrimary else colors.textMuted
            )
            Text(
                text = stringResource(R.string.body_sparkline_min_max_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        if (points.size > 1) {
                            val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            scrubbedIndex = (ratio * (points.size - 1)).roundToInt()
                        }
                    }
                }
                .pointerInput(points) {
                    detectDragGestures(
                        onDragEnd = { scrubbedIndex = null },
                        onDragCancel = { scrubbedIndex = null }
                    ) { change, _ ->
                        if (points.size > 1) {
                            val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            scrubbedIndex = (ratio * (points.size - 1)).roundToInt()
                        }
                    }
                }
                .testTag("body_weight_sparkline")
        ) {
            val padX = 8.dp.toPx()
            val padY = 8.dp.toPx()
            val chartW = (size.width - padX * 2).coerceAtLeast(1f)
            val chartH = (size.height - padY * 2).coerceAtLeast(1f)
            val spanKg = (maxKg - minKg).takeIf { it > 0.01 } ?: 1.0

            val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
            drawLine(
                color = guideColor,
                start = Offset(padX, padY + chartH),
                end = Offset(padX + chartW, padY + chartH),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dash
            )

            val coords = points.mapIndexed { idx, pt ->
                val x = if (points.size == 1) {
                    padX + chartW / 2f
                } else {
                    padX + (idx.toFloat() / (points.size - 1)) * chartW
                }
                val normY = if (maxKg == minKg) 0.5 else (pt.weightKg - minKg) / spanKg
                val y = padY + chartH - (normY.toFloat() * chartH)
                Offset(x, y)
            }

            if (coords.size >= 2) {
                val strokePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        lineTo(coords[i].x, coords[i].y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(strokePath)
                    lineTo(coords.last().x, padY + chartH)
                    lineTo(coords.first().x, padY + chartH)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.24f), Color.Transparent),
                        startY = padY,
                        endY = padY + chartH
                    )
                )
                drawPath(
                    path = strokePath,
                    color = lineColor,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            val focusCoord = coords[activeIdx ?: coords.lastIndex]
            drawCircle(color = lineColor, radius = 4.dp.toPx(), center = focusCoord)
        }

        Text(
            text = UnitFormatter.formatWeight(minKg, weightUnit),
            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
            color = colors.textMuted
        )
    }
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun ScaleCompositionCard(
    entry: BodyWeightEntity,
    baselineEntry: BodyWeightEntity?,
    isMixedMode: Boolean,
    weightUnit: WeightUnit,
    onClickDetails: () -> Unit
) {
    val colors = WatchTheme.colors
    val ratings = remember(entry.ratingsJson) { OmronRatings.fromJson(entry.ratingsJson) }
    val fatMassKg = entry.bodyFatPct?.let { entry.weightKg * (it / 100.0) }
    val leanMassKg = fatMassKg?.let { entry.weightKg - it }

    WatchCard(
        modifier = Modifier
            .clickable(onClick = onClickDetails)
            .testTag("scale_composition_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.body_scale_comp_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                if (isMixedMode) {
                    Text(
                        text = stringResource(R.string.body_scale_comp_latest_date, entry.localDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                }
            }
            Text(
                text = stringResource(R.string.body_scale_comp_details_cta),
                style = MaterialTheme.typography.labelSmall,
                color = colors.metricEnergy
            )
        }

        if (leanMassKg != null && fatMassKg != null && entry.weightKg > 0.0) {
            Spacer(modifier = Modifier.height(10.dp))
            val leanFraction = (leanMassKg / entry.weightKg).toFloat().coerceIn(0.05f, 0.95f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.metricSteps.copy(alpha = 0.85f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(leanFraction)
                        .fillMaxHeight()
                        .background(colors.metricHrv)
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.body_lean_vs_fat_label,
                    UnitFormatter.formatWeight(leanMassKg, weightUnit),
                    UnitFormatter.formatWeight(fatMassKg, weightUnit)
                ),
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textMuted
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CompTile(
                    label = stringResource(R.string.body_metric_fat_pct),
                    value = entry.bodyFatPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                    rating = ratings.bodyFat,
                    isPositiveHigh = false,
                    modifier = Modifier.weight(1f)
                )
                CompTile(
                    label = stringResource(R.string.body_metric_muscle_pct),
                    value = entry.skeletalMusclePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                    rating = ratings.skeletalMuscle,
                    isPositiveHigh = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CompTile(
                    label = stringResource(R.string.body_metric_visceral),
                    value = entry.visceralFatLevel?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    rating = ratings.visceralFat,
                    isPositiveHigh = false,
                    modifier = Modifier.weight(1f)
                )
                CompTile(
                    label = stringResource(R.string.body_metric_bmr),
                    value = entry.bmrKcal?.let { stringResource(R.string.body_metric_bmr_kcal_format, it) } ?: "—",
                    rating = null,
                    isPositiveHigh = false,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val leanDelta = if (leanMassKg != null && baselineEntry?.bodyFatPct != null) {
                    val baseLean = baselineEntry.weightKg * (1.0 - baselineEntry.bodyFatPct / 100.0)
                    UnitFormatter.formatWeightDelta(leanMassKg - baseLean, weightUnit)
                } else {
                    null
                }
                CompTile(
                    label = stringResource(R.string.body_metric_lean_mass),
                    value = leanMassKg?.let { UnitFormatter.formatWeight(it, weightUnit) } ?: "—",
                    subLabel = leanDelta,
                    modifier = Modifier.weight(1f)
                )
                CompTile(
                    label = stringResource(R.string.body_metric_fat_mass),
                    value = fatMassKg?.let { UnitFormatter.formatWeight(it, weightUnit) } ?: "—",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CompTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    rating: OmronRating? = null,
    isPositiveHigh: Boolean = false,
    subLabel: String? = null
) {
    val colors = WatchTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.tabularNumerals().copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            rating?.let { OmronRatingBadge(rating = it, isPositiveHigh = isPositiveHigh) }
        }
        if (subLabel != null) {
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun BodyRecentEntriesSection(
    uiState: BodyLogsUiState,
    onSelectFilter: (BodyHistoryFilter) -> Unit,
    onInspectScaleWeight: (BodyWeightEntity) -> Unit,
    onEditManualWeight: (BodyWeightEntity) -> Unit,
    onEditHeight: (BodyHeightEntity) -> Unit,
    onInspectTapeSession: (com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity) -> Unit = {}
) {
    val colors = WatchTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(title = stringResource(R.string.body_section_recent))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = uiState.selectedFilter == BodyHistoryFilter.WEIGHT,
                onClick = { onSelectFilter(BodyHistoryFilter.WEIGHT) },
                label = { Text(text = stringResource(R.string.body_filter_weight), maxLines = 1) },
                modifier = Modifier.testTag("body_filter_weight")
            )
            FilterChip(
                selected = uiState.selectedFilter == BodyHistoryFilter.TAPE,
                onClick = { onSelectFilter(BodyHistoryFilter.TAPE) },
                label = { Text(text = stringResource(R.string.body_filter_tape), maxLines = 1) },
                modifier = Modifier.testTag("body_filter_tape")
            )
            FilterChip(
                selected = uiState.selectedFilter == BodyHistoryFilter.HEIGHT,
                onClick = { onSelectFilter(BodyHistoryFilter.HEIGHT) },
                label = { Text(text = stringResource(R.string.body_filter_height), maxLines = 1) },
                modifier = Modifier.testTag("body_filter_height")
            )
        }

        WatchCard(contentPadding = PaddingValues(0.dp)) {
            when (uiState.selectedFilter) {
                BodyHistoryFilter.WEIGHT -> {
                    if (uiState.weightLogs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.body_empty_weight_entries),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        uiState.weightLogs.forEachIndexed { index, entry ->
                            WeightLogRow(
                                entry = entry,
                                weightUnit = uiState.weightUnit,
                                onClick = {
                                    if (entry.source == "ble_scale") {
                                        onInspectScaleWeight(entry)
                                    } else {
                                        onEditManualWeight(entry)
                                    }
                                }
                            )
                            if (index < uiState.weightLogs.lastIndex) {
                                HorizontalDivider(color = colors.borderSubtle)
                            }
                        }
                    }
                }
                BodyHistoryFilter.TAPE -> {
                    if (uiState.tapeSessions.isEmpty()) {
                        Text(
                            text = stringResource(R.string.body_measurements_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        uiState.tapeSessions.forEachIndexed { index, session ->
                            val parts = uiState.tapeMeasurementsBySession[session.clientUuid].orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onInspectTapeSession(session) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .testTag("body_tape_row_${session.clientUuid}"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = session.localDate,
                                        style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                                        color = colors.textPrimary,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "${parts.size} parts · ${session.source}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textMuted
                                    )
                                }
                                Text(
                                    text = if (session.syncState == SyncState.SYNCED) {
                                        stringResource(R.string.watch_config_badge_synced)
                                    } else {
                                        stringResource(R.string.watch_config_badge_pending)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (session.syncState == SyncState.SYNCED) {
                                        colors.metricHrv
                                    } else {
                                        colors.metricEnergy
                                    }
                                )
                            }
                            if (index < uiState.tapeSessions.lastIndex) {
                                HorizontalDivider(color = colors.borderSubtle)
                            }
                        }
                    }
                }
                BodyHistoryFilter.HEIGHT -> {
                    if (uiState.heightLogs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.body_empty_height_entries),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        uiState.heightLogs.forEachIndexed { index, entry ->
                            HeightLogRow(
                                entry = entry,
                                heightUnit = uiState.heightUnit,
                                onClick = { onEditHeight(entry) }
                            )
                            if (index < uiState.heightLogs.lastIndex) {
                                HorizontalDivider(color = colors.borderSubtle)
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.body_entries_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun WeightLogRow(entry: BodyWeightEntity, weightUnit: WeightUnit, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    val dateLabel = remember(entry.localDate) { formatShortEntryDate(entry.localDate) }
    val primaryText = buildString {
        append(UnitFormatter.formatWeight(entry.weightKg, weightUnit))
        if (entry.source == "ble_scale") {
            entry.bodyFatPct?.let { bf ->
                append(" · ")
                append(UnitFormatter.formatBodyFat(bf))
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("body_entry_${entry.clientUuid}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.labelMedium.tabularNumerals(),
            color = colors.textSecondary
        )
        SourceTagPill(
            label = stringResource(
                if (entry.source == "ble_scale") R.string.body_source_scale_short else R.string.body_source_manual
            ),
            isScale = entry.source == "ble_scale"
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = primaryText,
                style = MaterialTheme.typography.bodyMedium.tabularNumerals().copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )
            if (entry.notes.isNotBlank()) {
                Text(
                    text = entry.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 2
                )
            }
        }
        EntrySyncBadge(clientUuid = entry.clientUuid, syncState = entry.syncState)
    }
}

@Composable
private fun HeightLogRow(entry: BodyHeightEntity, heightUnit: HeightUnit, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    val dateLabel = remember(entry.localDate) { formatShortEntryDate(entry.localDate) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("body_entry_${entry.clientUuid}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.labelMedium.tabularNumerals(),
            color = colors.textSecondary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = UnitFormatter.formatHeight(entry.heightCm, heightUnit),
                style = MaterialTheme.typography.bodyMedium.tabularNumerals().copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )
            if (entry.notes.isNotBlank()) {
                Text(
                    text = entry.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 2
                )
            }
        }
        EntrySyncBadge(clientUuid = entry.clientUuid, syncState = entry.syncState)
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    val colors = WatchTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.tabularNumerals(),
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
    }
}

@Composable
private fun EntrySyncBadge(clientUuid: String, syncState: String) {
    val colors = WatchTheme.colors
    if (syncState == SyncState.PENDING_PUSH) {
        val cd = stringResource(R.string.body_badge_pending_cd)
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(colors.metricSteps)
                .semantics { contentDescription = cd }
                .testTag("badge_pending_$clientUuid")
        )
    } else {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = stringResource(R.string.body_badge_synced_cd),
            tint = colors.metricHrv,
            modifier = Modifier
                .size(16.dp)
                .testTag("badge_synced_$clientUuid")
        )
    }
}

private fun formatShortEntryDate(localDate: String): String = runCatching {
    LocalDate.parse(localDate).format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
}.getOrDefault(localDate)

private fun BmiCategory.labelRes(): Int = when (this) {
    BmiCategory.UNDERWEIGHT -> R.string.bmi_underweight
    BmiCategory.NORMAL -> R.string.bmi_normal
    BmiCategory.OVERWEIGHT -> R.string.bmi_overweight
    BmiCategory.OBESE -> R.string.bmi_obese
}

@Composable
private fun BmiCategory.accentColor(): Color {
    val colors = WatchTheme.colors
    return when (this) {
        BmiCategory.UNDERWEIGHT -> colors.metricEnergy
        BmiCategory.NORMAL -> colors.metricHrv
        BmiCategory.OVERWEIGHT -> colors.metricSteps
        BmiCategory.OBESE -> colors.stressHigh
    }
}
