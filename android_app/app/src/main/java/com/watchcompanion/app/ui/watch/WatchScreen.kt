package com.watchcompanion.app.ui.watch

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.BleSyncStatus
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import kotlin.math.roundToInt

private val NavBarClearance = 112.dp

/**
 * Watch & BLE control screen:
 * 1. Empty state — Scan & Pair `HK13_XXXX`
 * 2. Unified paired view — Battery, Find Watch, Sensor Settings, and Battery Alerts
 *    (always available regardless of Home/Away/Offline state).
 */
@Composable
fun WatchScreen(
    uiState: WatchUiState,
    onOpenPairingSheet: () -> Unit,
    onDismissPairingSheet: () -> Unit,
    onStartBleScan: () -> Unit,
    onStopBleScan: () -> Unit,
    onBlePermissionDeny: () -> Unit,
    onPairWatch: (ScannedWatch) -> Unit,
    onFindWatch: () -> Unit,
    onUpdateHrConfig: (enabled: Boolean, intervalMin: Int) -> Unit,
    onUpdateSimpleConfig: (configKey: String, enabled: Boolean) -> Unit,
    onDismissFeedback: () -> Unit,
    modifier: Modifier = Modifier,
    hasBlePermissionsOverride: Boolean? = null,
    onToggleLowBatteryAlert: (Boolean) -> Unit = {},
    onSetLowBatteryThresholdPct: (Int) -> Unit = {},
    onOpenBatteryHistory: () -> Unit = {}
) {
    val bleGate = rememberBlePermissionGate(
        onDeny = onBlePermissionDeny,
        hasPermissionsOverride = hasBlePermissionsOverride
    )
    val isBleBusy = uiState.isActionBusy ||
        uiState.bleSyncStatus is BleSyncStatus.Connecting ||
        uiState.bleSyncStatus is BleSyncStatus.Syncing

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen_watch"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = NavBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        uiState.feedback?.let { feedback ->
            item {
                WatchFeedbackBanner(feedback = feedback, onDismiss = onDismissFeedback)
            }
        }

        if (!uiState.isWatchPaired) {
            item {
                WatchEmptyStateCard(onScanClick = onOpenPairingSheet)
            }
            item {
                WatchNoWatchHintCard()
            }
        } else {
            val device = uiState.pairedWatch!!
            val watchLabel = device.name ?: device.deviceMac
            val syncEpoch = uiState.lastPhoneSyncUtc ?: device.lastServerWatchSyncUtc

            item {
                WatchPairedCard(
                    watchName = watchLabel,
                    battery = uiState.latestBattery,
                    lastSyncLabel = syncEpoch?.let { formatRelativeSyncAge(uiState.nowEpochSeconds, it) },
                    isBusy = isBleBusy,
                    onFindWatch = { bleGate(onFindWatch) },
                    onOpenBatteryHistory = onOpenBatteryHistory
                )
            }
            item {
                SectionHeader(title = stringResource(R.string.watch_section_sensors))
            }

            item {
                WatchSensorSettingsCard(
                    settings = uiState.sensorSettings,
                    onUpdateHr = onUpdateHrConfig,
                    onUpdateSimple = onUpdateSimpleConfig
                )
            }
            item {
                SectionHeader(title = stringResource(R.string.watch_section_battery_alerts))
            }
            item {
                WatchBatteryAlertsCard(
                    enabled = uiState.lowBatteryAlertEnabled,
                    thresholdPct = uiState.lowBatteryThresholdPct,
                    onToggleAlert = onToggleLowBatteryAlert,
                    onSelectThreshold = onSetLowBatteryThresholdPct
                )
            }
        }
    }

    if (uiState.showPairingSheet) {
        BlePairingSheet(
            isScanning = uiState.isScanning,
            scanResults = uiState.scanResults,
            scanError = uiState.scanError,
            permissionDenied = uiState.blePermissionDenied,
            onStartScan = onStartBleScan,
            onStopScan = onStopBleScan,
            onPermissionDeny = onBlePermissionDeny,
            onPairWatch = onPairWatch,
            onDismiss = onDismissPairingSheet,
            hasBlePermissionsOverride = hasBlePermissionsOverride
        )
    }
}

@Composable
private fun WatchEmptyStateCard(onScanClick: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("watch_empty_card")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(68.dp),
                shape = CircleShape,
                color = colors.bgElevated,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Watch,
                        contentDescription = null,
                        tint = colors.metricEnergy,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.watch_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.watch_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onScanClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("watch_scan_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bluetooth,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.watch_scan_cta),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
private fun WatchNoWatchHintCard() {
    val colors = WatchTheme.colors
    WatchCard(containerColor = colors.bgElevated) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.watch_no_watch_hint_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.watch_no_watch_hint_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun WatchPairedCard(
    watchName: String,
    battery: BatteryReadingEntity?,
    lastSyncLabel: String?,
    isBusy: Boolean,
    onFindWatch: () -> Unit,
    onOpenBatteryHistory: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("watch_paired_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WatchHeaderRow(
                watchName = watchName,
                battery = battery,
                onOpenBatteryHistory = onOpenBatteryHistory
            )
            Text(
                text = if (lastSyncLabel != null) {
                    stringResource(R.string.watch_last_sync_format, lastSyncLabel)
                } else {
                    stringResource(R.string.watch_last_sync_never)
                },
                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                color = colors.textSecondary
            )
            OutlinedButton(
                onClick = onFindWatch,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .testTag("watch_find_btn"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = colors.metricSteps,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.watch_find_watch_cta))
            }
        }
    }
}

@Composable
private fun WatchHeaderRow(watchName: String, battery: BatteryReadingEntity?, onOpenBatteryHistory: () -> Unit) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Watch,
                contentDescription = null,
                tint = colors.metricEnergy,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = watchName,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary
            )
        }
        Surface(
            onClick = onOpenBatteryHistory,
            shape = RoundedCornerShape(999.dp),
            color = colors.bgElevated,
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("watch_battery_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (battery?.isCharging == true) {
                        Icons.Rounded.BatteryChargingFull
                    } else {
                        Icons.Rounded.BatteryStd
                    },
                    contentDescription = stringResource(R.string.watch_battery_pill_cd),
                    tint = when {
                        battery == null -> colors.textMuted
                        battery.levelPct <= 15 -> colors.metricHr
                        else -> colors.metricHrv
                    },
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = when {
                        battery == null -> stringResource(R.string.watch_battery_unknown)
                        battery.isCharging -> stringResource(R.string.watch_battery_charging_format, battery.levelPct)
                        else -> stringResource(R.string.watch_battery_format, battery.levelPct)
                    },
                    style = MaterialTheme.typography.labelLarge.tabularNumerals(),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("watch_battery_text")
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun WatchFeedbackBanner(feedback: WatchFeedback, onDismiss: () -> Unit) {
    val colors = WatchTheme.colors
    val isError = feedback is WatchFeedback.Error
    val message = when (feedback) {
        is WatchFeedback.SyncCompleted -> if (feedback.updatedRows > 0) {
            stringResource(R.string.watch_sync_completed_format, feedback.updatedRows)
        } else {
            stringResource(R.string.watch_sync_completed_no_changes)
        }
        WatchFeedback.FindWatchSent -> stringResource(R.string.watch_find_watch_sent)
        WatchFeedback.ConfigQueuedHome -> stringResource(R.string.watch_config_queued_home)
        WatchFeedback.ConfigAppliedBle -> stringResource(R.string.watch_config_applied_ble)
        WatchFeedback.ConfigQueuedOffline -> stringResource(R.string.watch_config_queued_offline)
        is WatchFeedback.Error -> feedback.message
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("watch_feedback_banner"),
        shape = RoundedCornerShape(16.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, if (isError) colors.metricHr else colors.metricEnergy)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) colors.metricHr else colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
    }
}

@Composable
private fun WatchBatteryAlertsCard(
    enabled: Boolean,
    thresholdPct: Int,
    onToggleAlert: (Boolean) -> Unit,
    onSelectThreshold: (Int) -> Unit
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Permission outcome is non-blocking; WatchBatteryNotifier checks permission at notify time.
    }
    val stepMin = AppPreferences.MIN_LOW_BATTERY_THRESHOLD_PCT.toFloat()
    val stepMax = AppPreferences.MAX_LOW_BATTERY_THRESHOLD_PCT.toFloat()

    WatchCard(modifier = Modifier.testTag("watch_battery_alerts_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.watch_low_battery_toggle_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(R.string.watch_low_battery_toggle_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { nextEnabled ->
                        onToggleAlert(nextEnabled)
                        if (nextEnabled &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    modifier = Modifier.testTag("watch_low_battery_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.watch_low_battery_threshold_label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) colors.textPrimary else colors.textMuted
                )
                Text(
                    text = stringResource(R.string.watch_low_battery_threshold_format, thresholdPct),
                    style = MaterialTheme.typography.titleSmall.tabularNumerals(),
                    color = if (enabled) colors.metricEnergy else colors.textMuted,
                    modifier = Modifier.testTag("watch_low_battery_threshold_text")
                )
            }

            Slider(
                value = thresholdPct.toFloat().coerceIn(stepMin, stepMax),
                onValueChange = { raw ->
                    val snapped = ((raw / 5f).roundToInt() * 5)
                        .coerceIn(
                            AppPreferences.MIN_LOW_BATTERY_THRESHOLD_PCT,
                            AppPreferences.MAX_LOW_BATTERY_THRESHOLD_PCT
                        )
                    onSelectThreshold(snapped)
                },
                valueRange = stepMin..stepMax,
                steps = 8,
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = colors.metricEnergy,
                    activeTrackColor = colors.metricEnergy
                ),
                modifier = Modifier.testTag("watch_low_battery_slider")
            )
        }
    }
}

@Composable
private fun formatRelativeSyncAge(nowEpochSeconds: Long, targetEpochSeconds: Long): String {
    val deltaSec = (nowEpochSeconds - targetEpochSeconds).coerceAtLeast(0L)
    val deltaMin = deltaSec / 60L
    return when {
        deltaMin < 1L -> stringResource(R.string.sync_time_just_now)
        deltaMin < 60L -> stringResource(R.string.sync_time_minutes_ago, deltaMin.toInt())
        deltaMin < 1440L -> stringResource(R.string.sync_time_hours_ago, (deltaMin / 60L).toInt())
        else -> stringResource(R.string.sync_time_days_ago, (deltaMin / 1440L).toInt())
    }
}
