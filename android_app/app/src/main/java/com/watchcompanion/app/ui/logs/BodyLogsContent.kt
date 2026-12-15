package com.watchcompanion.app.ui.logs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.watchcompanion.app.domain.UnitFormatter
import com.watchcompanion.app.domain.UnitSystem
import com.watchcompanion.app.domain.WeightTrendPoint
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BodyNavClearance = 104.dp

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
    modifier: Modifier = Modifier
) {
    var showWeightSheet by remember { mutableStateOf(false) }
    var editingWeight by remember { mutableStateOf<BodyWeightEntity?>(null) }
    var showHeightSheet by remember { mutableStateOf(false) }
    var editingHeight by remember { mutableStateOf<BodyHeightEntity?>(null) }
    var selectedRange by remember { mutableStateOf("30D") }
    var showScaleDetailSheet by remember { mutableStateOf<BodyWeightEntity?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("body_content"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = BodyNavClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            BodySummaryCard(
                uiState = uiState,
                onAddWeightClick = {
                    editingWeight = null
                    showWeightSheet = true
                },
                onAddHeightClick = {
                    editingHeight = null
                    showHeightSheet = true
                }
            )
        }

        item {
            ScaleRangeAndStatsCard(
                weightLogs = uiState.weightLogs,
                unitSystem = uiState.unitSystem,
                selectedRange = selectedRange,
                onSelectRange = { selectedRange = it },
                todayDate = uiState.todayDate
            )
        }

        val latestScale = uiState.weightLogs.firstOrNull { it.source == "ble_scale" }
        if (latestScale != null) {
            item {
                ScaleCompositionCard(
                    entry = latestScale,
                    onClickDetails = { showScaleDetailSheet = latestScale }
                )
            }
        }

        item {
            BodyRecentEntriesSection(
                uiState = uiState,
                onSelectFilter = onSelectFilter,
                onEditWeight = { entry ->
                    editingWeight = entry
                    showWeightSheet = true
                },
                onEditHeight = { entry ->
                    editingHeight = entry
                    showHeightSheet = true
                }
            )
        }
    }

    if (showWeightSheet) {
        WeightEntrySheet(
            unitSystem = uiState.unitSystem,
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

    if (showHeightSheet) {
        HeightEntrySheet(
            unitSystem = uiState.unitSystem,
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

    showScaleDetailSheet?.let { detailEntry ->
        ScaleDetailModalSheet(
            entry = detailEntry,
            effectiveHeightCm = uiState.effectiveHeightCm,
            onDismiss = { showScaleDetailSheet = null }
        )
    }
}

@Composable
private fun BodySummaryCard(uiState: BodyLogsUiState, onAddWeightClick: () -> Unit, onAddHeightClick: () -> Unit) {
    val colors = WatchTheme.colors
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
                            UnitFormatter.formatHeight(heightCm, uiState.unitSystem)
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
                verticalAlignment = Alignment.Bottom
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.body_section_weight).uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textMuted
                    )
                    Text(
                        text = UnitFormatter.formatWeight(latestWeight.weightKg, uiState.unitSystem),
                        style = MaterialTheme.typography.headlineMedium.tabularNumerals(),
                        color = colors.textPrimary,
                        modifier = Modifier.testTag("body_latest_weight")
                    )
                }

                uiState.effectiveHeightCm?.let { heightCm ->
                    Text(
                        text = stringResource(
                            R.string.body_height_summary_format,
                            UnitFormatter.formatHeight(heightCm, uiState.unitSystem)
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            BodyMetricsSubtitleRow(uiState = uiState)

            if (uiState.sparklinePoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                BodyWeightSparkline(
                    points = uiState.sparklinePoints,
                    unitSystem = uiState.unitSystem
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onAddWeightClick,
                enabled = uiState.activeUserId != null,
                colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                modifier = Modifier
                    .weight(1f)
                    .testTag("body_add_weight_btn")
            ) {
                Text(
                    text = stringResource(R.string.body_log_weight_cta),
                    fontWeight = FontWeight.SemiBold
                )
            }
            OutlinedButton(
                onClick = onAddHeightClick,
                enabled = uiState.activeUserId != null,
                modifier = Modifier.testTag("body_add_height_btn")
            ) {
                Text(text = stringResource(R.string.body_log_height_cta))
            }
        }
    }
}

@Composable
private fun BodyMetricsSubtitleRow(uiState: BodyLogsUiState) {
    val colors = WatchTheme.colors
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

        uiState.weightDelta30dKg?.let { deltaKg ->
            val deltaText = UnitFormatter.formatWeightDelta(deltaKg, uiState.unitSystem)
            Text(
                text = stringResource(R.string.body_delta_30d_format, deltaText),
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary,
                modifier = Modifier.testTag("body_delta_30d")
            )
        }
    }
}

@Composable
private fun BodyWeightSparkline(points: List<WeightTrendPoint>, unitSystem: UnitSystem) {
    val colors = WatchTheme.colors
    val minKg = remember(points) { points.minOf { it.weightKg } }
    val maxKg = remember(points) { points.maxOf { it.weightKg } }
    val lineColor = colors.metricEnergy
    val guideColor = colors.borderSubtle

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = UnitFormatter.formatWeight(maxKg, unitSystem),
                style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                color = colors.textMuted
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

            val last = coords.last()
            drawCircle(color = lineColor, radius = 4.dp.toPx(), center = last)
        }

        Text(
            text = UnitFormatter.formatWeight(minKg, unitSystem),
            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
            color = colors.textMuted
        )
    }
}

@Composable
private fun BodyRecentEntriesSection(
    uiState: BodyLogsUiState,
    onSelectFilter: (BodyHistoryFilter) -> Unit,
    onEditWeight: (BodyWeightEntity) -> Unit,
    onEditHeight: (BodyHeightEntity) -> Unit
) {
    val colors = WatchTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = stringResource(R.string.body_section_recent),
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = uiState.selectedFilter == BodyHistoryFilter.WEIGHT,
                        onClick = { onSelectFilter(BodyHistoryFilter.WEIGHT) },
                        label = { Text(text = stringResource(R.string.body_filter_weight)) },
                        modifier = Modifier.testTag("body_filter_weight")
                    )
                    FilterChip(
                        selected = uiState.selectedFilter == BodyHistoryFilter.HEIGHT,
                        onClick = { onSelectFilter(BodyHistoryFilter.HEIGHT) },
                        label = { Text(text = stringResource(R.string.body_filter_height)) },
                        modifier = Modifier.testTag("body_filter_height")
                    )
                }
            }
        )

        WatchCard(contentPadding = PaddingValues(0.dp)) {
            if (uiState.selectedFilter == BodyHistoryFilter.WEIGHT) {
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
                            unitSystem = uiState.unitSystem,
                            onClick = { onEditWeight(entry) }
                        )
                        if (index < uiState.weightLogs.lastIndex) {
                            HorizontalDivider(color = colors.borderSubtle)
                        }
                    }
                }
            } else {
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
                            unitSystem = uiState.unitSystem,
                            onClick = { onEditHeight(entry) }
                        )
                        if (index < uiState.heightLogs.lastIndex) {
                            HorizontalDivider(color = colors.borderSubtle)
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
private fun WeightLogRow(entry: BodyWeightEntity, unitSystem: UnitSystem, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    val dateLabel = remember(entry.localDate) { formatShortEntryDate(entry.localDate) }
    val primaryText = buildString {
        append(UnitFormatter.formatWeight(entry.weightKg, unitSystem))
        entry.bodyFatPct?.let { bf ->
            append(" · ")
            append(UnitFormatter.formatBodyFat(bf))
        }
    }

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
private fun HeightLogRow(entry: BodyHeightEntity, unitSystem: UnitSystem, onClick: () -> Unit) {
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
                text = UnitFormatter.formatHeight(entry.heightCm, unitSystem),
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

@Composable
private fun ScaleRangeAndStatsCard(
    weightLogs: List<BodyWeightEntity>,
    unitSystem: UnitSystem,
    selectedRange: String,
    onSelectRange: (String) -> Unit,
    todayDate: LocalDate
) {
    val colors = WatchTheme.colors
    val ranges = listOf("1D", "30D", "90D", "1Y")
    val cutoff = when (selectedRange) {
        "1D" -> todayDate.minusDays(1)
        "30D" -> todayDate.minusDays(30)
        "90D" -> todayDate.minusDays(90)
        else -> todayDate.minusYears(1)
    }.toString()
    val filtered = remember(weightLogs, selectedRange, cutoff) {
        if (selectedRange == "1D") weightLogs.take(2) else weightLogs.filter { it.localDate >= cutoff }
    }
    val weights = filtered.map { it.weightKg }.sorted()

    WatchCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ranges.forEach { r ->
                FilterChip(
                    selected = selectedRange == r,
                    onClick = { onSelectRange(r) },
                    label = { Text(r, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (weights.isNotEmpty()) {
            val minKg = weights.first()
            val maxKg = weights.last()
            val meanKg = weights.average()
            val medianKg = if (weights.size % 2 == 1) {
                weights[weights.size / 2]
            } else {
                (weights[weights.size / 2 - 1] + weights[weights.size / 2]) / 2.0
            }
            val deltaKg = if (filtered.size >= 2) {
                filtered.first().weightKg - filtered.last().weightKg
            } else {
                null
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatPill("Min", UnitFormatter.formatWeight(minKg, unitSystem))
                StatPill("Max", UnitFormatter.formatWeight(maxKg, unitSystem))
                StatPill("Mean", UnitFormatter.formatWeight(meanKg, unitSystem))
                StatPill("Med", UnitFormatter.formatWeight(medianKg, unitSystem))
            }
            if (deltaKg != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Period delta: ${UnitFormatter.formatWeightDelta(deltaKg, unitSystem)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.metricEnergy
                )
            }
        } else {
            Text(
                text = "No weight logs in $selectedRange window.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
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
private fun ScaleCompositionCard(entry: BodyWeightEntity, onClickDetails: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.clickable(onClick = onClickDetails)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Scale Body Composition",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            Text(
                text = "Tap for 9 derived →",
                style = MaterialTheme.typography.labelSmall,
                color = colors.metricEnergy
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatPill("Fat %", entry.bodyFatPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
            StatPill("Muscle %", entry.skeletalMusclePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—")
            StatPill("Visceral", entry.visceralFatLevel?.let { String.format(Locale.US, "%.1f", it) } ?: "—")
            StatPill("BMR", entry.bmrKcal?.let { "$it kcal" } ?: "—")
        }
    }
}

private fun formatScaleValue(value: Double?, suffix: String = ""): String =
    value?.let { String.format(Locale.US, "%.2f%s", it, suffix) } ?: "—"

private fun buildScaleDetailRows(entry: BodyWeightEntity, effectiveHeightCm: Double?): List<Pair<String, String>> {
    val fatMass = entry.bodyFatPct?.let { entry.weightKg * (it / 100.0) }
    val leanMass = fatMass?.let { entry.weightKg - it }
    val muscleMass = entry.skeletalMusclePct?.let { entry.weightKg * (it / 100.0) }
    val heightM = effectiveHeightCm?.takeIf { it > 0 }?.div(100.0)
    val heightSq = heightM?.let { it * it }
    val ffmi = if (leanMass != null && heightSq != null) leanMass / heightSq else null
    val fmi = if (fatMass != null && heightSq != null) fatMass / heightSq else null
    val ratio = if (muscleMass != null && fatMass != null && fatMass > 0) muscleMass / fatMass else null
    val bodyAge = entry.bodyAgeYears?.let { "$it yr" } ?: "—"
    return listOf(
        "Fat Mass" to formatScaleValue(fatMass, " kg"),
        "Lean Mass" to formatScaleValue(leanMass, " kg"),
        "Skeletal Muscle Mass" to formatScaleValue(muscleMass, " kg"),
        "FFMI" to formatScaleValue(ffmi),
        "FMI" to formatScaleValue(fmi),
        "Muscle-to-Fat Ratio" to formatScaleValue(ratio),
        "Body Age" to bodyAge
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScaleDetailModalSheet(entry: BodyWeightEntity, effectiveHeightCm: Double?, onDismiss: () -> Unit) {
    val colors = WatchTheme.colors
    val rows = remember(entry, effectiveHeightCm) { buildScaleDetailRows(entry, effectiveHeightCm) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bgSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Scale Details (${entry.localDate})",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            HorizontalDivider()
            rows.forEach { (label, value) ->
                Text("$label: $value")
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
