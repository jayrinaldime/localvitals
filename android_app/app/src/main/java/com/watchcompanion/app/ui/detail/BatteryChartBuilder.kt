package com.watchcompanion.app.ui.detail

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun buildBatteryDetail(range: DetailRange, i: DetailInputs): MetricDetailContent {
    val readings = i.batteryReadings.sortedBy { it.recordedTsUtc }
    if (readings.isEmpty()) {
        return MetricDetailContent(
            stats = listOf(
                StatItem(StatKey.CURRENT, null, ValueUnit.PERCENT),
                StatItem(StatKey.LOWEST, null, ValueUnit.PERCENT),
                StatItem(StatKey.PEAK, null, ValueUnit.PERCENT),
                StatItem(StatKey.LAST_CHARGED, null)
            )
        )
    }

    val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    val dateTimeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)
    val axisDateFmt = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
    val points = readings.map { sample ->
        val zoned = Instant.ofEpochSecond(sample.recordedTsUtc).atZone(i.zoneId)
        val tsLabel = if (range == DetailRange.D1) timeFmt.format(zoned) else dateTimeFmt.format(zoned)
        val status = if (sample.isCharging) "Charging" else "Discharging"
        ChartPoint(
            label = "$tsLabel · $status",
            value = sample.levelPct.toDouble(),
            accent = if (sample.isCharging) ChartAccent.BATTERY_CHARGING else ChartAccent.BATTERY,
            readout = sample.levelPct.toString()
        )
    }
    val tickCount = readings.size
    val tickIndices = when {
        tickCount <= 1 -> listOf(0)
        tickCount <= 4 -> (0 until tickCount).toList()
        else -> listOf(0, tickCount / 2, tickCount - 1).distinct()
    }
    val xTicks = tickIndices.map { idx ->
        val zoned = Instant.ofEpochSecond(readings[idx].recordedTsUtc).atZone(i.zoneId)
        val tickText = if (range == DetailRange.D1) timeFmt.format(zoned) else axisDateFmt.format(zoned)
        idx to tickText
    }

    val latest = readings.last()
    val lowest = readings.minOf { it.levelPct }
    val peak = readings.maxOf { it.levelPct }
    val lastCharged = readings.lastOrNull { it.isCharging }?.let { ch ->
        dateTimeFmt.format(Instant.ofEpochSecond(ch.recordedTsUtc).atZone(i.zoneId))
    }

    val spec = ChartSpec(
        title = PanelTitle.BATTERY,
        style = ChartStyle.AREA,
        accent = ChartAccent.BATTERY,
        points = points,
        unit = ValueUnit.PERCENT,
        reference = i.lowBatteryThresholdPct?.toDouble(),
        xTicks = xTicks,
        connectGaps = true,
        showMarkers = true,
        yMin = 0.0,
        yMax = 100.0,
        summaryKind = SummaryKind.LATEST,
        summaryReadout = latest.levelPct.toString()
    )
    return MetricDetailContent(
        panels = listOf(spec),
        stats = listOf(
            StatItem(StatKey.CURRENT, latest.levelPct.toString(), ValueUnit.PERCENT),
            StatItem(StatKey.LOWEST, lowest.toString(), ValueUnit.PERCENT),
            StatItem(StatKey.PEAK, peak.toString(), ValueUnit.PERCENT),
            StatItem(StatKey.LAST_CHARGED, lastCharged)
        )
    )
}
