package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.BodyWeightEntity
import com.watchcompanion.app.domain.OmronRating
import com.watchcompanion.app.domain.OmronRatings
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.domain.WeightUnit
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun OmronRatingBadge(rating: OmronRating, modifier: Modifier = Modifier, isPositiveHigh: Boolean = false) {
    val colors = WatchTheme.colors
    val label = stringResource(
        when (rating) {
            OmronRating.LOW -> R.string.body_rating_low
            OmronRating.NORMAL -> R.string.body_rating_normal
            OmronRating.HIGH -> R.string.body_rating_high
            OmronRating.VERY_HIGH -> R.string.body_rating_very_high
        }
    )
    val accent = when {
        isPositiveHigh -> when (rating) {
            OmronRating.LOW -> colors.metricSteps
            OmronRating.NORMAL -> colors.metricEnergy
            OmronRating.HIGH, OmronRating.VERY_HIGH -> colors.metricHrv
        }
        else -> when (rating) {
            OmronRating.LOW -> colors.metricEnergy
            OmronRating.NORMAL -> colors.metricHrv
            OmronRating.HIGH -> colors.metricSteps
            OmronRating.VERY_HIGH -> colors.stressHigh
        }
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScaleDetailModalSheet(
    entry: BodyWeightEntity,
    scaleHistoryDesc: List<BodyWeightEntity>,
    baselineEntry: BodyWeightEntity?,
    effectiveHeightCm: Double?,
    weightUnit: WeightUnit,
    onDismiss: () -> Unit,
    onSaveNotes: ((clientUuid: String, notes: String) -> Unit)? = null,
    onDelete: ((String) -> Unit)? = null
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var scrubbedTrendDate by remember(scaleHistoryDesc) { mutableStateOf<String?>(null) }
    var notesInput by remember(entry.clientUuid, entry.notes) { mutableStateOf(entry.notes) }
    val ratings = remember(entry.ratingsJson) { OmronRatings.fromJson(entry.ratingsJson) }
    val headerDate = scrubbedTrendDate ?: entry.localDate

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("scale_detail_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.body_scale_details_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    entry.scaleSlotIndex?.let { slot ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.metricEnergy.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = stringResource(R.string.body_scale_slot_format, slot),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.metricEnergy,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Text(
                    text = headerDate,
                    style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                    color = colors.textSecondary
                )
            }

            ScaleAllMetricsTabContent(
                entry = entry,
                ratings = ratings,
                effectiveHeightCm = effectiveHeightCm,
                weightUnit = weightUnit,
                baselineEntry = baselineEntry
            )

            Text(
                text = stringResource(R.string.body_scale_tab_trends),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.metricEnergy
            )

            ScaleTrendsTabContent(
                scaleHistoryDesc = scaleHistoryDesc,
                weightUnit = weightUnit,
                scrubbedDate = scrubbedTrendDate,
                onSelectDate = { scrubbedTrendDate = it }
            )

            if (onSaveNotes != null && onDelete != null) {
                Text(
                    text = stringResource(R.string.body_weigh_in_read_only_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted
                )

                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it },
                    label = { Text(text = stringResource(R.string.body_field_notes)) },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("weigh_in_notes_input")
                )

                Button(
                    onClick = {
                        onSaveNotes(entry.clientUuid, notesInput)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = stringResource(R.string.action_save), fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = {
                        onDelete(entry.clientUuid)
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, colors.stressHigh.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.body_action_delete),
                        color = colors.stressHigh
                    )
                }
            }
        }
    }
}

@Composable
private fun ScaleTrendsTabContent(
    scaleHistoryDesc: List<BodyWeightEntity>,
    weightUnit: WeightUnit,
    scrubbedDate: String?,
    onSelectDate: (String?) -> Unit
) {
    val colors = WatchTheme.colors
    val asc = remember(scaleHistoryDesc) { scaleHistoryDesc.reversed() }

    val leanPoints = remember(asc) {
        asc.extractTrend { row -> row.bodyFatPct?.let { row.weightKg * (1.0 - it / 100.0) } }
    }
    val fatMassPoints = remember(asc) {
        asc.extractTrend { row -> row.bodyFatPct?.let { row.weightKg * (it / 100.0) } }
    }
    val fatPctPoints = remember(asc) { asc.extractTrend { it.bodyFatPct } }
    val musclePctPoints = remember(asc) { asc.extractTrend { it.skeletalMusclePct } }
    val visceralPoints = remember(asc) { asc.extractTrend { it.visceralFatLevel } }

    if (leanPoints.isEmpty() && fatPctPoints.isEmpty() && visceralPoints.isEmpty()) {
        Text(
            text = stringResource(R.string.body_empty_weight_entries),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted
        )
        return
    }

    val activeDate = scrubbedDate ?: asc.lastOrNull()?.localDate

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (leanPoints.isNotEmpty()) {
            TrendChartCard(
                title = stringResource(R.string.body_trend_lean_fat),
                primaryPoints = leanPoints,
                secondaryPoints = fatMassPoints,
                primaryLabel = stringResource(R.string.body_metric_lean_mass),
                secondaryLabel = stringResource(R.string.body_metric_fat_mass),
                line1Color = colors.metricEnergy,
                line2Color = colors.metricSteps,
                activeDate = activeDate,
                onSelectDate = onSelectDate,
                formatValue = { kg -> UnitFormatter.formatWeight(kg, weightUnit) }
            )
        }

        if (fatPctPoints.isNotEmpty()) {
            TrendChartCard(
                title = stringResource(R.string.body_trend_fat_muscle),
                primaryPoints = fatPctPoints,
                secondaryPoints = musclePctPoints,
                primaryLabel = stringResource(R.string.body_compact_fat_pct),
                secondaryLabel = stringResource(R.string.body_compact_muscle_pct),
                line1Color = colors.metricSteps,
                line2Color = colors.metricHrv,
                activeDate = activeDate,
                onSelectDate = onSelectDate,
                formatValue = { pct -> String.format(Locale.US, "%.1f%%", pct) }
            )
        }

        if (visceralPoints.isNotEmpty()) {
            TrendChartCard(
                title = stringResource(R.string.body_trend_visceral),
                primaryPoints = visceralPoints,
                secondaryPoints = emptyList(),
                primaryLabel = stringResource(R.string.body_metric_visceral),
                secondaryLabel = null,
                line1Color = colors.metricEnergy,
                line2Color = colors.metricEnergy,
                activeDate = activeDate,
                onSelectDate = onSelectDate,
                formatValue = { vf -> String.format(Locale.US, "%.1f", vf) }
            )
        }
    }
}

private inline fun List<BodyWeightEntity>.extractTrend(
    selector: (BodyWeightEntity) -> Double?
): List<Pair<String, Double>> = mapNotNull { row -> selector(row)?.let { row.localDate to it } }

@Composable
private fun TrendLegendItem(color: Color, label: String, valueText: String) {
    val colors = WatchTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall.tabularNumerals().copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.textPrimary
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTrendSeries(
    points: List<Pair<String, Double>>,
    minV: Double,
    spanV: Double,
    color: Color,
    strokeWidthPx: Float,
    dotRadiusPx: Float,
    activeIdx: Int
) {
    if (points.isEmpty()) return
    val padX = 8.dp.toPx()
    val padY = 8.dp.toPx()
    val w = (size.width - padX * 2).coerceAtLeast(1f)
    val h = (size.height - padY * 2).coerceAtLeast(1f)
    val coords = points.mapIndexed { i, p ->
        val x = if (points.size == 1) padX + w / 2f else padX + (i.toFloat() / (points.size - 1)) * w
        val y = padY + h - (((p.second - minV) / spanV).toFloat() * h)
        Offset(x, y)
    }
    if (coords.size >= 2) {
        val path = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 1 until coords.size) lineTo(coords[i].x, coords[i].y)
        }
        drawPath(path, color, style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    coords.getOrNull(activeIdx)?.let { drawCircle(color, radius = dotRadiusPx, center = it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
private fun TrendChartCard(
    title: String,
    primaryPoints: List<Pair<String, Double>>,
    secondaryPoints: List<Pair<String, Double>>,
    primaryLabel: String,
    secondaryLabel: String?,
    line1Color: Color,
    line2Color: Color,
    activeDate: String?,
    onSelectDate: (String?) -> Unit,
    formatValue: (Double) -> String
) {
    val colors = WatchTheme.colors
    val activeIdx = remember(primaryPoints, activeDate) {
        val matched = activeDate?.let { d -> primaryPoints.indexOfLast { it.first == d } } ?: -1
        if (matched >= 0) matched else primaryPoints.lastIndex
    }.coerceIn(0, primaryPoints.lastIndex)
    val activePt = primaryPoints[activeIdx]
    val activeSec = secondaryPoints.getOrNull(activeIdx)

    val allVals = remember(primaryPoints, secondaryPoints) {
        primaryPoints.map { it.second } + secondaryPoints.map { it.second }
    }
    val minV = allVals.minOrNull() ?: 0.0
    val maxV = allVals.maxOrNull() ?: 1.0
    val spanV = (maxV - minV).takeIf { it > 0.01 } ?: 1.0

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TrendLegendItem(
                    color = line1Color,
                    label = primaryLabel,
                    valueText = formatValue(activePt.second)
                )
                if (secondaryLabel != null && secondaryPoints.isNotEmpty()) {
                    TrendLegendItem(
                        color = line2Color,
                        label = secondaryLabel,
                        valueText = activeSec?.let { formatValue(it.second) } ?: "—"
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .pointerInput(primaryPoints) {
                        detectTapGestures { offset ->
                            if (primaryPoints.size > 1) {
                                val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val idx = (ratio * (primaryPoints.size - 1)).roundToInt()
                                onSelectDate(primaryPoints[idx].first)
                            }
                        }
                    }
                    .pointerInput(primaryPoints) {
                        detectDragGestures(
                            onDragEnd = { onSelectDate(null) },
                            onDragCancel = { onSelectDate(null) }
                        ) { change, _ ->
                            if (primaryPoints.size > 1) {
                                val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val idx = (ratio * (primaryPoints.size - 1)).roundToInt()
                                onSelectDate(primaryPoints[idx].first)
                            }
                        }
                    }
            ) {
                drawTrendSeries(
                    points = primaryPoints,
                    minV = minV,
                    spanV = spanV,
                    color = line1Color,
                    strokeWidthPx = 2.5.dp.toPx(),
                    dotRadiusPx = 4.dp.toPx(),
                    activeIdx = activeIdx
                )
                drawTrendSeries(
                    points = secondaryPoints,
                    minV = minV,
                    spanV = spanV,
                    color = line2Color,
                    strokeWidthPx = 2.dp.toPx(),
                    dotRadiusPx = 3.5.dp.toPx(),
                    activeIdx = activeIdx
                )
            }
        }
    }
}

@Composable
private fun SegmentalZoneRow(
    zoneLabel: String,
    musclePct: Double?,
    muscleDelta: Double?,
    muscleRating: OmronRating?,
    fatPct: Double?,
    fatDelta: Double?,
    fatRating: OmronRating?
) {
    val colors = WatchTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = zoneLabel,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            SegmentalBarItem(
                label = stringResource(R.string.body_seg_muscle_header),
                pct = musclePct,
                delta = muscleDelta,
                rating = muscleRating,
                barColor = colors.metricHrv,
                isPositiveHigh = true
            )
            SegmentalBarItem(
                label = stringResource(R.string.body_seg_subcut_header),
                pct = fatPct,
                delta = fatDelta,
                rating = fatRating,
                barColor = colors.metricSteps,
                isPositiveHigh = false
            )
        }
    }
}

@Composable
private fun SegmentalBarItem(
    label: String,
    pct: Double?,
    delta: Double?,
    rating: OmronRating?,
    barColor: Color,
    isPositiveHigh: Boolean
) {
    val colors = WatchTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (delta != null) {
                    val sign = if (delta > 0) "+" else ""
                    Text(
                        text = String.format(Locale.US, "%s%.1f%%", sign, delta),
                        style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                        color = colors.textMuted
                    )
                }
                Text(
                    text = pct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                    style = MaterialTheme.typography.bodySmall.tabularNumerals().copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                rating?.let { OmronRatingBadge(rating = it, isPositiveHigh = isPositiveHigh) }
            }
        }
        val fraction = ((pct ?: 0.0) / 60.0).toFloat().coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.borderSubtle)
        ) {
            if (pct != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
private fun ScaleAllMetricsTabContent(
    entry: BodyWeightEntity,
    ratings: OmronRatings,
    effectiveHeightCm: Double?,
    weightUnit: WeightUnit,
    baselineEntry: BodyWeightEntity? = null
) {
    val colors = WatchTheme.colors
    val fatMassKg = entry.bodyFatPct?.let { entry.weightKg * (it / 100.0) }
    val leanMassKg = fatMassKg?.let { entry.weightKg - it }
    val muscleMassKg = entry.skeletalMusclePct?.let { entry.weightKg * (it / 100.0) }
    val subcutMassKg = entry.subcutaneousFatPct?.let { entry.weightKg * (it / 100.0) }
    val internalFatMassKg = if (fatMassKg != null && subcutMassKg != null) {
        (fatMassKg - subcutMassKg).coerceAtLeast(0.0)
    } else {
        null
    }
    val heightM = effectiveHeightCm?.takeIf { it > 0 }?.div(100.0)
    val heightSq = heightM?.let { it * it }
    val ffmi = if (leanMassKg != null && heightSq != null) leanMassKg / heightSq else null
    val fmi = if (fatMassKg != null && heightSq != null) fatMassKg / heightSq else null
    val ratio = if (muscleMassKg != null && fatMassKg != null && fatMassKg > 0) muscleMassKg / fatMassKg else null

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CompositionDonutCard(
            weightKg = entry.weightKg,
            muscleMassKg = muscleMassKg,
            leanMassKg = leanMassKg,
            subcutMassKg = subcutMassKg,
            fatMassKg = fatMassKg,
            internalFatMassKg = internalFatMassKg,
            weightUnit = weightUnit
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HighlightMetricCard(
                label = stringResource(R.string.body_compact_fat_pct),
                primary = fmtPct(entry.bodyFatPct),
                secondary = fatMassKg?.let { UnitFormatter.formatWeight(it, weightUnit) },
                rating = ratings.bodyFat,
                isPositiveHigh = false,
                accentColor = colors.metricSteps,
                modifier = Modifier.weight(1f)
            )
            HighlightMetricCard(
                label = stringResource(R.string.body_compact_muscle_pct),
                primary = fmtPct(entry.skeletalMusclePct),
                secondary = muscleMassKg?.let { UnitFormatter.formatWeight(it, weightUnit) },
                rating = ratings.skeletalMuscle,
                isPositiveHigh = true,
                accentColor = colors.metricHrv,
                modifier = Modifier.weight(1f)
            )
        }

        entry.bmi?.let { bmi ->
            SpectrumGaugeCard(
                label = stringResource(R.string.body_metric_bmi),
                valueText = String.format(Locale.US, "%.1f", bmi),
                rating = ratings.bmi,
                value = bmi.toFloat(),
                minRange = 14f,
                maxRange = 36f,
                stops = listOf(
                    Triple(18.5f, colors.metricEnergy, stringResource(R.string.body_gauge_bmi_under)),
                    Triple(25.0f, colors.metricHrv, stringResource(R.string.body_gauge_bmi_normal)),
                    Triple(30.0f, colors.metricSteps, stringResource(R.string.body_gauge_bmi_over)),
                    Triple(36.0f, colors.stressHigh, stringResource(R.string.body_gauge_bmi_obese))
                )
            )
        }

        entry.visceralFatLevel?.let { vf ->
            SpectrumGaugeCard(
                label = stringResource(R.string.body_metric_visceral),
                valueText = String.format(Locale.US, "%.1f", vf),
                rating = ratings.visceralFat,
                value = vf.toFloat(),
                minRange = 1f,
                maxRange = 20f,
                stops = listOf(
                    Triple(9.5f, colors.metricHrv, stringResource(R.string.body_gauge_vf_normal)),
                    Triple(14.5f, colors.metricSteps, stringResource(R.string.body_gauge_vf_high)),
                    Triple(20.0f, colors.stressHigh, stringResource(R.string.body_gauge_vf_very_high))
                )
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HighlightMetricCard(
                label = stringResource(R.string.body_metric_bmr),
                primary = entry.bmrKcal?.let { stringResource(R.string.body_metric_bmr_kcal_format, it) } ?: "—",
                secondary = null,
                accentColor = colors.metricEnergy,
                modifier = Modifier.weight(1f)
            )
            HighlightMetricCard(
                label = stringResource(R.string.body_metric_body_age),
                primary = entry.bodyAgeYears?.let { stringResource(R.string.body_metric_body_age_format, it) } ?: "—",
                secondary = null,
                accentColor = colors.metricSpo2,
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = stringResource(R.string.body_all_segmental_header),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.metricEnergy
        )
        SegmentalZoneRow(
            zoneLabel = stringResource(R.string.body_seg_arms),
            musclePct = entry.skeletalMuscleArmsPct,
            muscleDelta = deltaOpt(entry.skeletalMuscleArmsPct, baselineEntry?.skeletalMuscleArmsPct),
            muscleRating = ratings.skeletalMuscleArms,
            fatPct = entry.subcutaneousFatArmsPct,
            fatDelta = deltaOpt(entry.subcutaneousFatArmsPct, baselineEntry?.subcutaneousFatArmsPct),
            fatRating = ratings.subcutaneousFatArms
        )
        SegmentalZoneRow(
            zoneLabel = stringResource(R.string.body_seg_trunk),
            musclePct = entry.skeletalMuscleTrunkPct,
            muscleDelta = deltaOpt(entry.skeletalMuscleTrunkPct, baselineEntry?.skeletalMuscleTrunkPct),
            muscleRating = ratings.skeletalMuscleTrunk,
            fatPct = entry.subcutaneousFatTrunkPct,
            fatDelta = deltaOpt(entry.subcutaneousFatTrunkPct, baselineEntry?.subcutaneousFatTrunkPct),
            fatRating = ratings.subcutaneousFatTrunk
        )
        SegmentalZoneRow(
            zoneLabel = stringResource(R.string.body_seg_legs),
            musclePct = entry.skeletalMuscleLegsPct,
            muscleDelta = deltaOpt(entry.skeletalMuscleLegsPct, baselineEntry?.skeletalMuscleLegsPct),
            muscleRating = ratings.skeletalMuscleLegs,
            fatPct = entry.subcutaneousFatLegsPct,
            fatDelta = deltaOpt(entry.subcutaneousFatLegsPct, baselineEntry?.subcutaneousFatLegsPct),
            fatRating = ratings.subcutaneousFatLegs
        )

        Text(
            text = stringResource(R.string.body_all_ratios_header),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.metricEnergy
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RatioGridCard(
                label = stringResource(R.string.body_metric_ffmi),
                value = ffmi?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                modifier = Modifier.weight(1f)
            )
            RatioGridCard(
                label = stringResource(R.string.body_metric_fmi),
                value = fmi?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                modifier = Modifier.weight(1f)
            )
            RatioGridCard(
                label = stringResource(R.string.body_compact_muscle_fat_ratio),
                value = ratio?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun CompositionDonutCard(
    weightKg: Double,
    muscleMassKg: Double?,
    leanMassKg: Double?,
    subcutMassKg: Double?,
    fatMassKg: Double?,
    internalFatMassKg: Double?,
    weightUnit: WeightUnit
) {
    val colors = WatchTheme.colors
    val muscleVal = muscleMassKg ?: 0.0
    val otherLeanVal = if (leanMassKg != null) (leanMassKg - muscleVal).coerceAtLeast(0.0) else 0.0
    val segments = if (subcutMassKg != null) {
        listOf(
            Triple(stringResource(R.string.body_compact_muscle), muscleVal, colors.metricHrv),
            Triple(stringResource(R.string.body_compact_other_lean), otherLeanVal, colors.metricEnergy),
            Triple(stringResource(R.string.body_compact_subcut_fat), subcutMassKg, colors.metricSteps),
            Triple(stringResource(R.string.body_compact_internal_fat), internalFatMassKg ?: 0.0, colors.stressHigh)
        )
    } else {
        listOf(
            Triple(stringResource(R.string.body_compact_muscle), muscleVal, colors.metricHrv),
            Triple(stringResource(R.string.body_compact_other_lean), otherLeanVal, colors.metricEnergy),
            Triple(stringResource(R.string.body_compact_fat_pct), fatMassKg ?: 0.0, colors.metricSteps)
        )
    }.filter { it.second > 0.05 }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier.size(96.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(96.dp)) {
                    val strokeW = 12.dp.toPx()
                    val arcSize = Size(size.width - strokeW, size.height - strokeW)
                    val topLeft = Offset(strokeW / 2f, strokeW / 2f)
                    if (segments.isEmpty()) {
                        drawArc(
                            color = colors.borderSubtle,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    } else {
                        val total = segments.sumOf { it.second }.coerceAtLeast(0.1)
                        var startAngle = -90f
                        segments.forEach { (_, value, segColor) ->
                            val sweep = ((value / total) * 360.0).toFloat()
                            drawArc(
                                color = segColor,
                                startAngle = startAngle,
                                sweepAngle = (sweep - 3f).coerceAtLeast(2f),
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            startAngle += sweep
                        }
                    }
                }
                Text(
                    text = UnitFormatter.formatWeight(weightKg, weightUnit),
                    style = MaterialTheme.typography.labelMedium.tabularNumerals().copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                segments.forEach { (label, valKg, segColor) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(segColor)
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = UnitFormatter.formatWeight(valKg, weightUnit),
                            style = MaterialTheme.typography.labelSmall.tabularNumerals().copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpectrumGaugeCard(
    label: String,
    valueText: String,
    rating: OmronRating?,
    value: Float,
    minRange: Float,
    maxRange: Float,
    stops: List<Triple<Float, Color, String>>
) {
    val colors = WatchTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.titleSmall.tabularNumerals().copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.textPrimary
                    )
                    rating?.let { OmronRatingBadge(rating = it) }
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
            ) {
                val barH = 6.dp.toPx()
                val cy = size.height / 2f
                val totalSpan = (maxRange - minRange).coerceAtLeast(1f)
                var prev = minRange
                stops.forEach { (endVal, segColor, _) ->
                    val startX = ((prev - minRange) / totalSpan).coerceIn(0f, 1f) * size.width
                    val endX = ((endVal - minRange) / totalSpan).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = segColor.copy(alpha = 0.7f),
                        start = Offset(startX, cy),
                        end = Offset(endX, cy),
                        strokeWidth = barH,
                        cap = StrokeCap.Butt
                    )
                    prev = endVal
                }
                val markerX = ((value - minRange) / totalSpan).coerceIn(0.02f, 0.98f) * size.width
                drawCircle(color = colors.bgSurface, radius = 6.5.dp.toPx(), center = Offset(markerX, cy))
                drawCircle(color = colors.textPrimary, radius = 4.5.dp.toPx(), center = Offset(markerX, cy))
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                stops.forEach { (_, segColor, zoneText) ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(segColor)
                        )
                        Text(
                            text = zoneText,
                            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                            color = colors.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HighlightMetricCard(
    label: String,
    primary: String,
    secondary: String?,
    accentColor: Color,
    modifier: Modifier = Modifier,
    rating: OmronRating? = null,
    isPositiveHigh: Boolean = false
) {
    val colors = WatchTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                rating?.let { OmronRatingBadge(rating = it, isPositiveHigh = isPositiveHigh) }
            }
            Text(
                text = primary,
                style = MaterialTheme.typography.titleMedium.tabularNumerals().copy(
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor
            )
            if (secondary != null) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                    color = colors.textMuted
                )
            }
        }
    }
}

@Composable
private fun RatioGridCard(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.tabularNumerals().copy(
                    fontWeight = FontWeight.Bold
                ),
                color = colors.textPrimary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun fmtPct(v: Double?): String = v?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"

private fun deltaOpt(curr: Double?, prev: Double?): Double? = if (curr != null && prev != null) curr - prev else null
