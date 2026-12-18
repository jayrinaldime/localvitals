package com.watchcompanion.app.ui.logs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.data.local.entity.BodyMeasurementSessionEntity
import com.watchcompanion.app.data.local.entity.SyncState
import com.watchcompanion.app.domain.TapeUnit
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

private val DISPLAY_PART_PAIRS: List<Pair<String, String?>> = listOf(
    "neck" to "shoulder",
    "left_arm" to "right_arm",
    "chest" to "waist",
    "abdomen" to "hip",
    "left_thigh" to "right_thigh",
    "left_calf" to "right_calf",
    "custom_1" to "custom_2",
    "custom_3" to "custom_4",
    "custom_5" to "custom_6"
)

@Composable
fun BodyFabSpeedDial(
    onBodyMeasurementClick: () -> Unit,
    onWeightClick: () -> Unit,
    onHeightClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.testTag("body_fab_speed_dial"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedVisibility(visible = expanded) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SpeedDialItem(
                    label = stringResource(R.string.body_fab_height),
                    onClick = {
                        expanded = false
                        onHeightClick()
                    },
                    tag = "body_fab_height"
                )
                SpeedDialItem(
                    label = stringResource(R.string.body_fab_weight),
                    onClick = {
                        expanded = false
                        onWeightClick()
                    },
                    tag = "body_fab_weight"
                )
                SpeedDialItem(
                    label = stringResource(R.string.body_fab_body_measurement),
                    onClick = {
                        expanded = false
                        onBodyMeasurementClick()
                    },
                    tag = "body_fab_tape"
                )
            }
        }

        FloatingActionButton(
            onClick = { expanded = !expanded },
            shape = CircleShape,
            containerColor = colors.metricEnergy,
            contentColor = colors.bgCanvas,
            modifier = Modifier.testTag("body_fab_main")
        ) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.Close else Icons.Rounded.Add,
                contentDescription = stringResource(R.string.body_fab_body_measurement)
            )
        }
    }
}

@Composable
private fun SpeedDialItem(label: String, onClick: () -> Unit, tag: String) {
    val colors = WatchTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = colors.bgSurface,
            shape = RoundedCornerShape(10.dp),
            tonalElevation = 4.dp,
            modifier = Modifier.clickable(onClick = onClick)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        SmallFloatingActionButton(
            onClick = onClick,
            shape = CircleShape,
            containerColor = colors.metricEnergy,
            contentColor = colors.bgCanvas,
            modifier = Modifier.testTag(tag)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = label,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun BodyMeasurementsCard(
    sessionsDesc: List<BodyMeasurementSessionEntity>,
    measurementsBySession: Map<String, Map<String, Double>>,
    customParts: Map<String, String>,
    effectiveHeightCm: Double?,
    tapeUnit: TapeUnit,
    rangeKey: String,
    onClickDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val unitLabel = if (tapeUnit == TapeUnit.IN) "in" else "cm"
    val latestByPart = remember(sessionsDesc, measurementsBySession) {
        computeLatestAndDeltaByPart(sessionsDesc, measurementsBySession, rangeKey)
    }

    WatchCard(modifier = modifier.testTag("body_measurements_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.body_measurements_card_title_format, unitLabel),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                if (latestByPart.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.body_scale_comp_details_cta),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.metricEnergy,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(onClick = onClickDetails)
                            .testTag("body_measurements_details_btn")
                    )
                }
            }

            if (latestByPart.isEmpty()) {
                Text(
                    text = stringResource(R.string.body_measurements_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted
                )
            } else {
                DISPLAY_PART_PAIRS.forEach { (leftKey, rightKey) ->
                    val leftInfo = latestByPart[leftKey]
                    val rightInfo = rightKey?.let { latestByPart[it] }
                    if (leftInfo != null || rightInfo != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (leftInfo != null) {
                                    TapePartMiniCell(
                                        label = resolveTapePartLabel(leftKey, customParts),
                                        latestCm = leftInfo.latestCm,
                                        deltaCm = leftInfo.deltaCm,
                                        tapeUnit = tapeUnit
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                if (rightKey != null && rightInfo != null) {
                                    TapePartMiniCell(
                                        label = resolveTapePartLabel(rightKey, customParts),
                                        latestCm = rightInfo.latestCm,
                                        deltaCm = rightInfo.deltaCm,
                                        tapeUnit = tapeUnit
                                    )
                                }
                            }
                        }
                    }
                }

                val waistCm = latestByPart["waist"]?.latestCm
                val hipCm = latestByPart["hip"]?.latestCm
                val whtr = if (waistCm != null && effectiveHeightCm != null && effectiveHeightCm > 0.0) {
                    String.format(Locale.US, "%.2f", waistCm / effectiveHeightCm)
                } else {
                    null
                }
                val whr = if (waistCm != null && hipCm != null && hipCm > 0.0) {
                    String.format(Locale.US, "%.2f", waistCm / hipCm)
                } else {
                    null
                }
                if (whtr != null || whr != null) {
                    HorizontalDivider(color = colors.borderSubtle)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (whtr != null) {
                            Text(
                                text = stringResource(R.string.body_measurements_whtr_label, whtr),
                                style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                                color = colors.textSecondary
                            )
                        }
                        if (whr != null) {
                            Text(
                                text = stringResource(R.string.body_measurements_whr_label, whr),
                                style = MaterialTheme.typography.labelMedium.tabularNumerals(),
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
private fun TapePartMiniCell(label: String, latestCm: Double, deltaCm: Double?, tapeUnit: TapeUnit) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f)
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatTapeValue(latestCm, tapeUnit),
                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            if (deltaCm != null && kotlin.math.abs(deltaCm) >= 0.05) {
                Text(
                    text = formatTapeDelta(deltaCm, tapeUnit),
                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                    color = if (deltaCm < 0.0) colors.metricHrv else colors.metricEnergy
                )
            }
        }
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod", "ComplexCondition")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TapeDetailModalSheet(
    sessionsDesc: List<BodyMeasurementSessionEntity>,
    measurementsBySession: Map<String, Map<String, Double>>,
    customParts: Map<String, String>,
    effectiveHeightCm: Double?,
    tapeUnit: TapeUnit,
    onDismiss: () -> Unit,
    sex: String? = null,
    rangeKey: String = "30D"
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var scrubbedDate by remember(sessionsDesc) { mutableStateOf<String?>(null) }
    val latestDate = sessionsDesc.firstOrNull()?.localDate ?: ""
    val headerDate = scrubbedDate ?: latestDate
    val unitLabel = if (tapeUnit == TapeUnit.IN) "in" else "cm"

    val latestMap = remember(sessionsDesc, measurementsBySession, rangeKey) {
        computeLatestAndDeltaByPart(sessionsDesc, measurementsBySession, rangeKey)
    }
    val sessionsAsc = remember(sessionsDesc, rangeKey) {
        val anchorDate = sessionsDesc.firstOrNull()?.localDate?.let { LocalDate.parse(it) }
        val cutoff = if (anchorDate != null) {
            when (rangeKey) {
                "1D" -> anchorDate.minusDays(1).toString()
                "30D" -> anchorDate.minusDays(29).toString()
                "90D" -> anchorDate.minusDays(89).toString()
                "1Y" -> anchorDate.minusDays(364).toString()
                else -> null
            }
        } else {
            null
        }
        sessionsDesc.filter { cutoff == null || it.localDate >= cutoff }.reversed()
    }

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
                .testTag("tape_detail_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.body_measurements_card_title_format, unitLabel),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                if (headerDate.isNotEmpty()) {
                    Text(
                        text = headerDate,
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.textSecondary
                    )
                }
            }

            // Ratios & Derived Summary Card
            TapeRatiosAndSymmetryCard(
                latestMap = latestMap,
                effectiveHeightCm = effectiveHeightCm,
                sex = sex,
                tapeUnit = tapeUnit
            )

            // 2-Column All Logged Parts Snapshot
            if (latestMap.isNotEmpty()) {
                WatchCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DISPLAY_PART_PAIRS.forEach { (leftKey, rightKey) ->
                            val leftInfo = latestMap[leftKey]
                            val rightInfo = rightKey?.let { latestMap[it] }
                            if (leftInfo != null || rightInfo != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (leftInfo != null) {
                                            TapePartMiniCell(
                                                label = resolveTapePartLabel(leftKey, customParts),
                                                latestCm = leftInfo.latestCm,
                                                deltaCm = leftInfo.deltaCm,
                                                tapeUnit = tapeUnit
                                            )
                                        }
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (rightKey != null && rightInfo != null) {
                                            TapePartMiniCell(
                                                label = resolveTapePartLabel(rightKey, customParts),
                                                latestCm = rightInfo.latestCm,
                                                deltaCm = rightInfo.deltaCm,
                                                tapeUnit = tapeUnit
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Stacked At-a-Glance Charts: Core + Dedicated L vs R Symmetry Comparisons
            Text(
                text = stringResource(R.string.body_scale_tab_trends),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.metricEnergy
            )

            val coreKeys = listOf("waist", "abdomen", "hip", "chest").filter { pk ->
                sessionsAsc.any { measurementsBySession[it.clientUuid]?.containsKey(pk) == true }
            }
            val palette = listOf(
                colors.metricEnergy,
                colors.metricHrv,
                colors.metricSpo2,
                colors.stressHigh
            )
            if (coreKeys.isNotEmpty()) {
                TapeMultiSeriesTrendCard(
                    title = "Core",
                    partKeys = coreKeys,
                    sessionsAsc = sessionsAsc,
                    measurementsBySession = measurementsBySession,
                    customParts = customParts,
                    tapeUnit = tapeUnit,
                    palette = palette,
                    scrubbedDate = scrubbedDate,
                    onScrubDate = { scrubbedDate = it }
                )
            }

            // Dedicated Left vs Right Symmetry Cards (Biceps, Thighs, Calves)
            val lrPairs = listOf(
                Triple("Biceps Symmetry", "left_arm", "right_arm"),
                Triple("Thighs Symmetry", "left_thigh", "right_thigh"),
                Triple("Calves Symmetry", "left_calf", "right_calf")
            )
            lrPairs.forEach { (pairTitle, leftKey, rightKey) ->
                val hasData = sessionsAsc.any { s ->
                    val m = measurementsBySession[s.clientUuid].orEmpty()
                    m.containsKey(leftKey) || m.containsKey(rightKey)
                }
                if (hasData) {
                    TapeSymmetryTrendCard(
                        title = pairTitle,
                        leftKey = leftKey,
                        rightKey = rightKey,
                        sessionsAsc = sessionsAsc,
                        measurementsBySession = measurementsBySession,
                        customParts = customParts,
                        tapeUnit = tapeUnit,
                        leftColor = colors.metricEnergy,
                        rightColor = colors.metricHrv,
                        scrubbedDate = scrubbedDate,
                        onScrubDate = { scrubbedDate = it }
                    )
                }
            }
        }
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
private fun TapeSymmetryTrendCard(
    title: String,
    leftKey: String,
    rightKey: String,
    sessionsAsc: List<BodyMeasurementSessionEntity>,
    measurementsBySession: Map<String, Map<String, Double>>,
    customParts: Map<String, String>,
    tapeUnit: TapeUnit,
    leftColor: androidx.compose.ui.graphics.Color,
    rightColor: androidx.compose.ui.graphics.Color,
    scrubbedDate: String?,
    onScrubDate: (String?) -> Unit
) {
    val colors = WatchTheme.colors
    val unitLabel = if (tapeUnit == TapeUnit.IN) "in" else "cm"
    val dates = remember(sessionsAsc) { sessionsAsc.map { it.localDate } }
    val activeIdx = scrubbedDate?.let { d -> dates.indexOf(d).takeIf { it >= 0 } }
        ?: sessionsAsc.lastIndex
    val activeSess = sessionsAsc.getOrNull(activeIdx)
    val leftCm = activeSess?.let { measurementsBySession[it.clientUuid]?.get(leftKey) }
    val rightCm = activeSess?.let { measurementsBySession[it.clientUuid]?.get(rightKey) }
    val diffCm = if (leftCm != null && rightCm != null) rightCm - leftCm else null

    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$title ($unitLabel)",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                if (diffCm != null) {
                    val maxVal = maxOf(leftCm!!, rightCm!!)
                    val pctStr = if (maxVal > 0.0) {
                        val pct = (diffCm / maxVal) * 100.0
                        String.format(Locale.US, " (%+.1f%%)", pct)
                    } else {
                        ""
                    }
                    Text(
                        text = "R−L ${formatTapeDelta(diffCm, tapeUnit)}$pctStr",
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.metricEnergy,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resolveTapePartLabel(leftKey, customParts),
                        style = MaterialTheme.typography.labelSmall,
                        color = leftColor
                    )
                    Text(
                        text = leftCm?.let { formatTapeValue(it, tapeUnit) } ?: "—",
                        style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resolveTapePartLabel(rightKey, customParts),
                        style = MaterialTheme.typography.labelSmall,
                        color = rightColor
                    )
                    Text(
                        text = rightCm?.let { formatTapeValue(it, tapeUnit) } ?: "—",
                        style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (sessionsAsc.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .pointerInput(sessionsAsc) {
                            detectDragGestures(
                                onDragEnd = { onScrubDate(null) },
                                onDragCancel = { onScrubDate(null) }
                            ) { change, _ ->
                                if (sessionsAsc.size > 1) {
                                    val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val idx = (frac * (sessionsAsc.size - 1)).roundToInt()
                                        .coerceIn(0, sessionsAsc.lastIndex)
                                    onScrubDate(sessionsAsc[idx].localDate)
                                }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val allVals = listOf(leftKey, rightKey).flatMap { pk ->
                            sessionsAsc.mapNotNull { measurementsBySession[it.clientUuid]?.get(pk) }
                        }
                        if (allVals.isEmpty()) return@Canvas
                        val minV = allVals.min() - 0.5
                        val maxV = allVals.max() + 0.5
                        val span = (maxV - minV).coerceAtLeast(1.0)

                        listOf(leftKey to leftColor, rightKey to rightColor).forEach { (pk, color) ->
                            val pts = sessionsAsc.mapIndexedNotNull { sIdx, s ->
                                measurementsBySession[s.clientUuid]?.get(pk)?.let { sIdx to it }
                            }
                            if (pts.size >= 2 && sessionsAsc.size > 1) {
                                val path = Path()
                                pts.forEachIndexed { idx, (sIdx, v) ->
                                    val x = sIdx.toFloat() / sessionsAsc.lastIndex * size.width
                                    val y = size.height - ((v - minV) / span).toFloat() * size.height
                                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                }
                                drawPath(
                                    path = path,
                                    color = color,
                                    style = Stroke(
                                        width = 2.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            } else if (pts.size == 1) {
                                val (sIdx, v) = pts.first()
                                val x = if (sessionsAsc.size <= 1) {
                                    size.width / 2f
                                } else {
                                    sIdx.toFloat() / sessionsAsc.lastIndex * size.width
                                }
                                val y = size.height - ((v - minV) / span).toFloat() * size.height
                                drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(x, y))
                            }
                        }

                        if (scrubbedDate != null && sessionsAsc.size > 1) {
                            val x = activeIdx.toFloat() / sessionsAsc.lastIndex * size.width
                            drawLine(
                                color = colors.textMuted,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun TapeRatiosAndSymmetryCard(
    latestMap: Map<String, PartLatestAndDelta>,
    effectiveHeightCm: Double?,
    sex: String?,
    tapeUnit: TapeUnit
) {
    val colors = WatchTheme.colors
    val waist = latestMap["waist"]?.latestCm
    val hip = latestMap["hip"]?.latestCm
    val neck = latestMap["neck"]?.latestCm
    val chest = latestMap["chest"]?.latestCm

    val whtr = if (waist != null && effectiveHeightCm != null && effectiveHeightCm > 0) {
        waist / effectiveHeightCm
    } else {
        null
    }
    val whr = if (waist != null && hip != null && hip > 0) waist / hip else null
    val chestToWaist = if (chest != null && waist != null && waist > 0) chest / waist else null
    val navyBf = computeNavyBodyFatPct(effectiveHeightCm, neck, waist, hip, sex)

    val symPairs = listOf(
        Triple("Biceps", "left_arm", "right_arm"),
        Triple("Thighs", "left_thigh", "right_thigh"),
        Triple("Calves", "left_calf", "right_calf")
    ).mapNotNull { (label, lKey, rKey) ->
        val l = latestMap[lKey]?.latestCm
        val r = latestMap[rKey]?.latestCm
        if (l != null && r != null) Triple(label, l, r) else null
    }

    val hasAnyRatio = listOf(whtr, whr, chestToWaist, navyBf).any { it != null }
    if (!hasAnyRatio && symPairs.isEmpty()) {
        return
    }

    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (whtr != null) {
                    StatMini("WHtR", String.format(Locale.US, "%.2f", whtr))
                }
                if (whr != null) {
                    StatMini("WHR", String.format(Locale.US, "%.2f", whr))
                }
                if (chestToWaist != null) {
                    StatMini("Chest/Waist", String.format(Locale.US, "%.2f", chestToWaist))
                }
                if (navyBf != null) {
                    StatMini("Navy BF%", String.format(Locale.US, "%.1f%%", navyBf))
                }
            }
            if (symPairs.isNotEmpty()) {
                HorizontalDivider(color = colors.borderSubtle)
                Text(
                    text = stringResource(R.string.body_tape_symmetry_header),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted
                )
                symPairs.forEach { (label, lCm, rCm) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "$label (L ${formatTapeValue(lCm, tapeUnit)} · R ${formatTapeValue(rCm, tapeUnit)})",
                            style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                            color = colors.textSecondary
                        )
                        Text(
                            text = formatTapeDelta(rCm - lCm, tapeUnit),
                            style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
private fun TapeMultiSeriesTrendCard(
    title: String,
    partKeys: List<String>,
    sessionsAsc: List<BodyMeasurementSessionEntity>,
    measurementsBySession: Map<String, Map<String, Double>>,
    customParts: Map<String, String>,
    tapeUnit: TapeUnit,
    palette: List<androidx.compose.ui.graphics.Color>,
    scrubbedDate: String?,
    onScrubDate: (String?) -> Unit
) {
    val colors = WatchTheme.colors
    val unitLabel = if (tapeUnit == TapeUnit.IN) "in" else "cm"
    val dates = remember(sessionsAsc) { sessionsAsc.map { it.localDate } }
    val activeIdx = scrubbedDate?.let { d -> dates.indexOf(d).takeIf { it >= 0 } }
        ?: sessionsAsc.lastIndex

    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "$title ($unitLabel)",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )

            // Color-coded legend showing value at scrubbedDate (or latest)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                partKeys.forEachIndexed { idx, pk ->
                    val color = palette[idx % palette.size]
                    val targetSess = sessionsAsc.getOrNull(activeIdx)
                    val valCm = targetSess?.let { measurementsBySession[it.clientUuid]?.get(pk) }
                        ?: sessionsAsc.lastOrNull { measurementsBySession[it.clientUuid]?.containsKey(pk) == true }
                            ?.let { measurementsBySession[it.clientUuid]?.get(pk) }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = resolveTapePartLabel(pk, customParts),
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            maxLines = 1
                        )
                        Text(
                            text = valCm?.let { formatTapeValue(it, tapeUnit) } ?: "—",
                            style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (sessionsAsc.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .pointerInput(sessionsAsc) {
                            detectDragGestures(
                                onDragEnd = { onScrubDate(null) },
                                onDragCancel = { onScrubDate(null) }
                            ) { change, _ ->
                                if (sessionsAsc.size > 1) {
                                    val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val idx = (frac * (sessionsAsc.size - 1)).roundToInt()
                                        .coerceIn(0, sessionsAsc.lastIndex)
                                    onScrubDate(sessionsAsc[idx].localDate)
                                }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val allVals = partKeys.flatMap { pk ->
                            sessionsAsc.mapNotNull { measurementsBySession[it.clientUuid]?.get(pk) }
                        }
                        if (allVals.isEmpty()) return@Canvas
                        val minV = allVals.min() - 0.5
                        val maxV = allVals.max() + 0.5
                        val span = (maxV - minV).coerceAtLeast(1.0)

                        partKeys.forEachIndexed { pIdx, pk ->
                            val color = palette[pIdx % palette.size]
                            val pts = sessionsAsc.mapIndexedNotNull { sIdx, s ->
                                measurementsBySession[s.clientUuid]?.get(pk)?.let { sIdx to it }
                            }
                            if (pts.size >= 2 && sessionsAsc.size > 1) {
                                val path = Path()
                                pts.forEachIndexed { idx, (sIdx, v) ->
                                    val x = sIdx.toFloat() / sessionsAsc.lastIndex * size.width
                                    val y = size.height - ((v - minV) / span).toFloat() * size.height
                                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                }
                                drawPath(
                                    path = path,
                                    color = color,
                                    style = Stroke(
                                        width = 2.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            } else if (pts.size == 1) {
                                val (sIdx, v) = pts.first()
                                val x = if (sessionsAsc.size <=
                                    1
                                ) {
                                    size.width / 2f
                                } else {
                                    sIdx.toFloat() / sessionsAsc.lastIndex * size.width
                                }
                                val y = size.height - ((v - minV) / span).toFloat() * size.height
                                drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(x, y))
                            }
                        }

                        if (scrubbedDate != null && sessionsAsc.size > 1) {
                            val x = activeIdx.toFloat() / sessionsAsc.lastIndex * size.width
                            drawLine(
                                color = colors.textMuted,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Suppress("ComplexCondition", "ReturnCount")
private fun computeNavyBodyFatPct(
    heightCm: Double?,
    neckCm: Double?,
    waistCm: Double?,
    hipCm: Double?,
    sex: String?
): Double? {
    if (heightCm == null ||
        neckCm == null ||
        waistCm == null ||
        heightCm <= 0 ||
        neckCm <= 0 ||
        waistCm <= 0
    ) {
        return null
    }
    val normSex = sex?.trim()?.lowercase().orEmpty()
    val denom = if (normSex == "female") {
        if (hipCm == null || hipCm <= 0 || waistCm + hipCm <= neckCm) return null
        1.29579 - 0.35004 * kotlin.math.log10(waistCm + hipCm - neckCm) + 0.22100 * kotlin.math.log10(heightCm)
    } else {
        if (waistCm <= neckCm) return null
        1.0324 - 0.19077 * kotlin.math.log10(waistCm - neckCm) + 0.15456 * kotlin.math.log10(heightCm)
    }
    if (denom <= 0) return null
    val bf = (495.0 / denom) - 450.0
    return if (bf in 2.0..70.0) bf else null
}

@Composable
private fun StatMini(label: String, value: String) {
    val colors = WatchTheme.colors
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
            color = colors.textPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TapeSessionDetailSheet(
    session: BodyMeasurementSessionEntity,
    partsCm: Map<String, Double>,
    customParts: Map<String, String>,
    tapeUnit: TapeUnit,
    onEditSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    val unitLabel = if (tapeUnit == TapeUnit.IN) "in" else "cm"
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bgSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.body_tape_session_title, session.localDate),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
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

            partsCm.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEach { (pk, v) ->
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = resolveTapePartLabel(pk, customParts),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Text(
                                text = "${formatTapeValue(v, tapeUnit)} $unitLabel",
                                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (session.notes.isNotBlank()) {
                Text(
                    text = session.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onDeleteSession(session.clientUuid)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.body_tape_delete_session),
                        color = colors.stressHigh
                    )
                }
                Button(
                    onClick = {
                        onDismiss()
                        onEditSession(session.clientUuid)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.body_tape_edit_session))
                }
            }
        }
    }
}

private data class PartLatestAndDelta(val latestCm: Double, val deltaCm: Double?)

@Suppress("CyclomaticComplexMethod")
private fun computeLatestAndDeltaByPart(
    sessionsDesc: List<BodyMeasurementSessionEntity>,
    measurementsBySession: Map<String, Map<String, Double>>,
    rangeKey: String
): Map<String, PartLatestAndDelta> {
    if (sessionsDesc.isEmpty()) return emptyMap()
    val anchorDate = LocalDate.parse(sessionsDesc.first().localDate)
    val cutoff = when (rangeKey) {
        "1D" -> anchorDate.toString()
        "30D" -> anchorDate.minusDays(29).toString()
        "90D" -> anchorDate.minusDays(89).toString()
        "1Y" -> anchorDate.minusDays(364).toString()
        else -> null
    }
    val historyAsc = mutableMapOf<String, MutableList<Pair<String, Double>>>()
    sessionsDesc.reversed().forEach { s ->
        measurementsBySession[s.clientUuid]?.forEach { (pk, v) ->
            historyAsc.getOrPut(pk) { mutableListOf() }.add(s.localDate to v)
        }
    }
    return historyAsc.mapValues { (_, pts) ->
        val latest = pts.last().second
        val start = if (rangeKey == "1D") {
            if (pts.size >= 2) pts[pts.size - 2].second else null
        } else {
            val inWindow = pts.filter { cutoff == null || it.first >= cutoff }
            if (inWindow.size >=
                2
            ) {
                inWindow.first().second
            } else {
                pts.firstOrNull { cutoff != null && it.first < cutoff }?.second
            }
        }
        PartLatestAndDelta(
            latestCm = latest,
            deltaCm = start?.let { latest - it }
        )
    }
}
