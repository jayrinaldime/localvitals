package com.watchcompanion.app.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watchcompanion.app.ui.theme.WatchColors
import com.watchcompanion.app.ui.theme.WatchTheme
import kotlin.math.max
import kotlin.math.min

fun ChartAccent.color(colors: WatchColors): Color = when (this) {
    ChartAccent.ENERGY, ChartAccent.WEIGHT, ChartAccent.BATTERY_CHARGING -> colors.metricEnergy
    ChartAccent.HR -> colors.metricHr
    ChartAccent.HRV, ChartAccent.BMI, ChartAccent.BATTERY -> colors.metricHrv
    ChartAccent.STEPS -> colors.metricSteps
    ChartAccent.SPO2 -> colors.metricSpo2
    ChartAccent.SPO2_DIP -> colors.metricSpo2Dip
    else -> stageColor(colors)
}

private fun ChartAccent.stageColor(colors: WatchColors): Color = when (this) {
    ChartAccent.STRESS_RELAXED -> colors.stressRelaxed
    ChartAccent.STRESS_NORMAL -> colors.stressNormal
    ChartAccent.STRESS_MEDIUM -> colors.stressMedium
    ChartAccent.STRESS_HIGH -> colors.stressHigh
    ChartAccent.SLEEP_DEEP -> colors.sleepDeep
    ChartAccent.SLEEP_REM -> colors.sleepRem
    ChartAccent.SLEEP_LIGHT -> colors.sleepLight
    ChartAccent.SLEEP_AWAKE -> colors.sleepAwake
    else -> colors.sleepNap
}

private val ChartHeight = 220.dp
private const val AXIS_LABEL_SP = 10
private const val AXIS_GUTTER_PX = 28f

/** Maps a touch x-coordinate to the nearest point index (pure — unit tested). */
fun scrubIndexForX(x: Float, width: Float, count: Int): Int {
    if (count <= 0 || width <= 0f) return 0
    return ((x / width) * count).toInt().coerceIn(0, count - 1)
}

/** Tracks a press/drag across the chart and reports the horizontal position as a 0..1 fraction. */
private fun Modifier.touchScrub(key: Any, onFraction: (Float?) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown()
        onFraction((down.position.x / size.width).coerceIn(0f, 1f))
        do {
            val event = awaitPointerEvent()
            event.changes.firstOrNull()?.let {
                onFraction((it.position.x / size.width).coerceIn(0f, 1f))
                it.consume()
            }
        } while (event.changes.any { it.pressed })
        onFraction(null)
    }
}

private fun Modifier.scrubGestures(spec: ChartSpec, onIndex: (Int?) -> Unit): Modifier = touchScrub(spec) { fraction ->
    onIndex(fraction?.let { scrubIndexForX(it * 1000f, 1000f, spec.points.size) })
}

private data class YRange(val min: Double, val max: Double)

private fun resolveYRange(spec: ChartSpec): YRange {
    val values = spec.points.flatMap { p ->
        listOfNotNull(
            p.value,
            p.low,
            p.high,
            p.secondary,
            p.stack?.sum()
        )
    } + listOfNotNull(spec.reference)
    val rawMin =
        spec.yMin
            ?: if (spec.style == ChartStyle.BARS || spec.style == ChartStyle.STACKED || spec.style == ChartStyle.AREA) {
                0.0
            } else {
                (values.minOrNull() ?: 0.0)
            }
    val rawMax = spec.yMax ?: (values.maxOrNull() ?: 1.0)
    val span = max(rawMax - rawMin, 1.0)
    val pad = if (spec.yMin == null && spec.style in listOf(ChartStyle.LINE, ChartStyle.RANGE)) span * 0.1 else 0.0
    val padTop = if (spec.yMax == null) span * 0.1 else 0.0
    return YRange(rawMin - pad, rawMin + span + padTop)
}

/**
 * Single Compose `Canvas` chart supporting line / area / bars / range / stacked styles, dashed
 * reference lines, gap-preserving null handling and touch scrubbing. Missing data is never drawn
 * as zero.
 */
@Composable
fun InteractiveChart(spec: ChartSpec, onScrub: (ChartPoint?) -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors) { TextStyle(color = colors.textMuted, fontSize = AXIS_LABEL_SP.sp) }
    val state = remember(spec) { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    val cursor = state.value
    val y = remember(spec) { resolveYRange(spec) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .testTag("chart_${spec.title.name.lowercase()}")
            .scrubGestures(spec) { idx ->
                state.value = idx
                onScrub(idx?.let { spec.points.getOrNull(it) }?.takeIf { it.hasData })
            }
    ) {
        val plotBottom = size.height - AXIS_GUTTER_PX
        val plotHeight = plotBottom
        val n = spec.points.size
        if (n == 0) return@Canvas
        val slot = size.width / n
        fun xAt(i: Int) = (i + 0.5f) * slot
        fun yAt(v: Double) = (plotBottom - ((v - y.min) / (y.max - y.min)).toFloat() * plotHeight)

        // Grid baseline
        drawLine(colors.borderSubtle, Offset(0f, plotBottom), Offset(size.width, plotBottom), 1f)
        spec.xTicks.forEach { (idx, label) ->
            val result = measurer.measure(label, labelStyle)
            val x = (xAt(idx) - result.size.width / 2f).coerceIn(0f, size.width - result.size.width)
            drawText(result, topLeft = Offset(x, plotBottom + 6f))
        }

        val accentColor = spec.accent.color(colors)
        when (spec.style) {
            ChartStyle.LINE, ChartStyle.AREA -> drawLineOrArea(spec, colors, accentColor, ::xAt, ::yAt, plotBottom)
            ChartStyle.BARS -> drawBars(spec, colors, slot, ::xAt, ::yAt, plotBottom)
            ChartStyle.RANGE -> drawRanges(spec, accentColor, slot, ::xAt, ::yAt)
            ChartStyle.STACKED -> drawStacked(spec, colors, slot, ::xAt, ::yAt, plotBottom)
        }

        spec.reference?.let { ref ->
            val ry = yAt(ref)
            if (ry in 0f..plotBottom) {
                drawLine(
                    colors.textSecondary.copy(alpha = 0.7f),
                    Offset(0f, ry),
                    Offset(size.width, ry),
                    2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                )
            }
        }

        cursor?.let { idx ->
            drawLine(colors.textPrimary.copy(alpha = 0.6f), Offset(xAt(idx), 0f), Offset(xAt(idx), plotBottom), 2f)
        }
    }
}

private fun buildSegments(spec: ChartSpec, xAt: (Int) -> Float, yAt: (Double) -> Float): List<List<Pair<Int, Offset>>> {
    val segments = mutableListOf<List<Pair<Int, Offset>>>()
    var current = mutableListOf<Pair<Int, Offset>>()
    spec.points.forEachIndexed { i, p ->
        val v = p.value
        if (v != null) {
            current += i to Offset(xAt(i), yAt(v))
        } else if (!spec.connectGaps && current.isNotEmpty()) {
            segments += current
            current = mutableListOf()
        }
    }
    if (current.isNotEmpty()) segments += current
    return segments
}

private fun DrawScope.drawSegment(
    spec: ChartSpec,
    colors: WatchColors,
    pts: List<Pair<Int, Offset>>,
    color: Color,
    plotBottom: Float
) {
    val offsets = pts.map { it.second }
    if (offsets.size >= 2) {
        val path = Path().apply {
            moveTo(offsets.first().x, offsets.first().y)
            offsets.drop(1).forEach { lineTo(it.x, it.y) }
        }
        if (spec.style == ChartStyle.AREA) {
            val fill = Path().apply {
                addPath(path)
                lineTo(offsets.last().x, plotBottom)
                lineTo(offsets.first().x, plotBottom)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0f))))
        }
        drawPath(path, color, style = Stroke(width = 4f, cap = StrokeCap.Round))
    }
    if (offsets.size == 1 || spec.showMarkers) {
        pts.forEach { (idx, offset) ->
            val markerColor = spec.points[idx].accent?.color(colors) ?: color
            drawCircle(markerColor, radius = 6f, center = offset)
        }
    }
}

private fun DrawScope.drawLineOrArea(
    spec: ChartSpec,
    colors: WatchColors,
    color: Color,
    xAt: (Int) -> Float,
    yAt: (Double) -> Float,
    plotBottom: Float
) {
    buildSegments(spec, xAt, yAt).forEach { drawSegment(spec, colors, it, color, plotBottom) }
}

private fun DrawScope.drawBars(
    spec: ChartSpec,
    colors: WatchColors,
    slot: Float,
    xAt: (Int) -> Float,
    yAt: (Double) -> Float,
    plotBottom: Float
) {
    val barWidth = max(2f, slot * 0.7f)
    spec.points.forEachIndexed { i, p ->
        val v = p.value ?: return@forEachIndexed
        val base = (p.accent ?: spec.accent).color(colors)
        val top = yAt(v)
        val hasSecondary = p.secondary != null
        drawRoundRect(
            base.copy(alpha = if (hasSecondary) 0.35f else 1f),
            topLeft = Offset(xAt(i) - barWidth / 2f, top),
            size = Size(barWidth, max(plotBottom - top, 1f)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(min(barWidth / 2f, 6f))
        )
        p.secondary?.let { s ->
            val sTop = yAt(s)
            val w = barWidth * 0.55f
            drawRoundRect(
                base,
                topLeft = Offset(xAt(i) - w / 2f, sTop),
                size = Size(w, max(plotBottom - sTop, 1f)),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(min(w / 2f, 6f))
            )
        }
    }
}

private fun DrawScope.drawRanges(
    spec: ChartSpec,
    color: Color,
    slot: Float,
    xAt: (Int) -> Float,
    yAt: (Double) -> Float
) {
    val width = max(3f, min(slot * 0.55f, 18f))
    spec.points.forEachIndexed { i, p ->
        val lo = p.low ?: return@forEachIndexed
        val hi = p.high ?: return@forEachIndexed
        val top = yAt(hi)
        val bottom = yAt(lo)
        drawRoundRect(
            color.copy(alpha = 0.45f),
            topLeft = Offset(xAt(i) - width / 2f, top),
            size = Size(width, max(bottom - top, width)),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(width / 2f)
        )
        p.value?.let { drawCircle(color, radius = width / 2f, center = Offset(xAt(i), yAt(it))) }
    }
}

private fun DrawScope.drawStacked(
    spec: ChartSpec,
    colors: WatchColors,
    slot: Float,
    xAt: (Int) -> Float,
    yAt: (Double) -> Float,
    plotBottom: Float
) {
    val barWidth = max(2f, slot * 0.7f)
    spec.points.forEachIndexed { i, p ->
        val stack = p.stack ?: return@forEachIndexed
        var acc = 0.0
        stack.forEachIndexed { s, part ->
            if (part <= 0.0) return@forEachIndexed
            val bottom = yAt(acc)
            acc += part
            val top = yAt(acc)
            drawRect(
                spec.stackAccents.getOrElse(s) { spec.accent }.color(colors),
                topLeft = Offset(xAt(i) - barWidth / 2f, top),
                size = Size(barWidth, max(bottom - top, 0f))
            )
        }
    }
    if (plotBottom < 0f) return
}

/** Sleep stage hypnogram (`Deep`/`REM`/`Light`/`Awake`/`Nap`) drawn as proportional time blocks. */
@Composable
fun HypnogramChart(spec: HypnogramSpec, onScrub: (HypBlock?) -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors) { TextStyle(color = colors.textMuted, fontSize = AXIS_LABEL_SP.sp) }
    val cursorState = remember(spec) { androidx.compose.runtime.mutableStateOf<Float?>(null) }
    val rows = listOf(HypStage.AWAKE, HypStage.REM, HypStage.LIGHT, HypStage.DEEP, HypStage.NAP)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .testTag("chart_hypnogram")
            .touchScrub(spec) { fraction ->
                cursorState.value = fraction
                onScrub(
                    fraction?.let { f ->
                        val minute = f * spec.totalSpanMin
                        spec.blocks.firstOrNull { minute >= it.startMin && minute < it.startMin + it.durationMin }
                    }
                )
            }
    ) {
        val plotBottom = size.height - AXIS_GUTTER_PX
        val rowHeight = plotBottom / rows.size
        spec.blocks.forEach { b ->
            val row = rows.indexOf(b.stage)
            val x = b.startMin.toFloat() / spec.totalSpanMin * size.width
            val w = max(b.durationMin.toFloat() / spec.totalSpanMin * size.width, 2f)
            val color = when (b.stage) {
                HypStage.DEEP -> colors.sleepDeep
                HypStage.REM -> colors.sleepRem
                HypStage.LIGHT -> colors.sleepLight
                HypStage.AWAKE -> colors.sleepAwake
                HypStage.NAP -> colors.sleepNap
            }
            drawRoundRect(
                color,
                topLeft = Offset(x, row * rowHeight + 4f),
                size = Size(w, rowHeight - 8f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f)
            )
        }
        val start = measurer.measure(spec.startLabel, labelStyle)
        val end = measurer.measure(spec.endLabel, labelStyle)
        drawText(start, topLeft = Offset(0f, plotBottom + 6f))
        drawText(end, topLeft = Offset(size.width - end.size.width, plotBottom + 6f))
        cursorState.value?.let { f ->
            val x = f * size.width
            drawLine(colors.textPrimary.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, plotBottom), 2f)
        }
    }
}
