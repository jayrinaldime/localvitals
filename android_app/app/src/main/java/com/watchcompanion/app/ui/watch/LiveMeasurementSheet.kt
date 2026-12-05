package com.watchcompanion.app.ui.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.LiveMeasurementState
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

/**
 * Live `0x69` / `0x6A` measurement bottom sheet. Guarantees `0x6A` stop via [DisposableEffect]
 * and [LifecycleEventEffect] (`ON_STOP`) whenever dismissed, navigated away, or backgrounded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveMeasurementBottomSheet(
    metricType: LiveMetricType,
    liveState: LiveMeasurementState?,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accentColor = metricAccentColor(metricType)
    val metricLabel = stringResource(metricLabelRes(metricType))
    val unitLabel = stringResource(metricUnitRes(metricType))

    val currentOnStop by rememberUpdatedState(onStop)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        currentOnDismiss()
    }

    DisposableEffect(metricType) {
        onDispose { currentOnStop() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier.testTag("live_measurement_sheet"),
        sheetState = sheetState,
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.live_sheet_title_format, metricLabel),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )

            LiveReadoutRow(
                liveState = liveState,
                unitLabel = unitLabel,
                accentColor = accentColor
            )

            val elapsedSec = extractElapsedSeconds(liveState)
            Text(
                text = stringResource(R.string.live_elapsed_format, elapsedSec / 60, elapsedSec % 60),
                style = MaterialTheme.typography.labelLarge.tabularNumerals(),
                color = colors.textMuted,
                modifier = Modifier.testTag("live_elapsed_timer")
            )

            LiveStatusBanner(liveState = liveState, accentColor = accentColor)

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("live_stop_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricHr,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = stringResource(R.string.live_stop_cta),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
private fun metricAccentColor(metricType: LiveMetricType): Color {
    val colors = WatchTheme.colors
    return when (metricType) {
        LiveMetricType.HR -> colors.metricHr
        LiveMetricType.SPO2 -> colors.metricSpo2
        LiveMetricType.STRESS -> colors.stressMedium
        LiveMetricType.HRV -> colors.metricHrv
    }
}

private fun metricLabelRes(metricType: LiveMetricType): Int = when (metricType) {
    LiveMetricType.HR -> R.string.watch_live_hr
    LiveMetricType.SPO2 -> R.string.watch_live_spo2
    LiveMetricType.STRESS -> R.string.metric_stress
    LiveMetricType.HRV -> R.string.watch_live_hrv
}

private fun metricUnitRes(metricType: LiveMetricType): Int = when (metricType) {
    LiveMetricType.HR -> R.string.unit_bpm
    LiveMetricType.SPO2 -> R.string.unit_percent
    LiveMetricType.STRESS -> R.string.unit_pts
    LiveMetricType.HRV -> R.string.unit_ms
}

private fun extractElapsedSeconds(liveState: LiveMeasurementState?): Int = when (liveState) {
    is LiveMeasurementState.Measuring -> liveState.elapsedSec
    is LiveMeasurementState.Reading -> liveState.elapsedSec
    is LiveMeasurementState.NotWorn -> liveState.elapsedSec
    is LiveMeasurementState.DeviceError -> liveState.elapsedSec
    else -> 0
}

@Composable
private fun LiveReadoutRow(liveState: LiveMeasurementState?, unitLabel: String, accentColor: Color) {
    val colors = WatchTheme.colors
    val valueText = (liveState as? LiveMeasurementState.Reading)?.value?.toString()
        ?: stringResource(R.string.empty_metric_placeholder)
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = valueText,
            style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold).tabularNumerals(),
            color = if (liveState is LiveMeasurementState.Reading) accentColor else colors.textMuted,
            modifier = Modifier.testTag("live_readout_value")
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = unitLabel,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textSecondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
}

@Composable
private fun LiveStatusBanner(liveState: LiveMeasurementState?, accentColor: Color) {
    val colors = WatchTheme.colors
    when (liveState) {
        is LiveMeasurementState.Error -> Text(
            text = liveState.message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.metricHr
        )
        is LiveMeasurementState.NotWorn -> Text(
            text = stringResource(R.string.live_status_not_worn),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.metricSteps
        )
        is LiveMeasurementState.DeviceError -> Text(
            text = stringResource(R.string.live_status_device_error),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.metricHr
        )
        is LiveMeasurementState.Reading -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = stringResource(R.string.live_status_streaming),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }
        else -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = accentColor
            )
            Text(
                text = stringResource(
                    if (liveState is LiveMeasurementState.Connecting) {
                        R.string.live_status_connecting
                    } else {
                        R.string.live_status_measuring
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        }
    }
}
