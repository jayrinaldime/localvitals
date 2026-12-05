package com.watchcompanion.app.ui.watch

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.BleSyncStatus
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.ui.components.MetricPill
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

private val NavBarClearance = 112.dp

/**
 * Watch & BLE Handoff screen implementing all 3 states in `ui_design.md`:
 * 1. Empty state (`4.2`) — Scan & Pair `HK13_XXXX`
 * 2. At Home (`5.4A`) — `sync_server` active + `Force Phone BLE Sync` override + Server Sensor Settings
 * 3. Away (`5.4B`) — Phone BLE active + `Sync Watch Now` + `Find Watch` + Live `0x69`/`0x6A` + Direct BLE Settings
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
    onSyncWatchNow: () -> Unit,
    onForcePhoneBleSync: () -> Unit,
    onFindWatch: () -> Unit,
    onUpdateHrConfig: (enabled: Boolean, intervalMin: Int) -> Unit,
    onUpdateSimpleConfig: (configKey: String, enabled: Boolean) -> Unit,
    onStartLiveMeasurement: (LiveMetricType) -> Unit,
    onStopLiveMeasurement: () -> Unit,
    onDismissFeedback: () -> Unit,
    modifier: Modifier = Modifier,
    hasBlePermissionsOverride: Boolean? = null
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

            if (uiState.isAtHome) {
                item {
                    WatchHomeCard(
                        watchName = watchLabel,
                        battery = uiState.latestBattery,
                        currentWifiSsid = uiState.currentWifiSsid,
                        lastSyncLabel = syncEpoch?.let { formatRelativeSyncAge(uiState.nowEpochSeconds, it) },
                        isBusy = isBleBusy,
                        onForceBleSync = { bleGate(onForcePhoneBleSync) }
                    )
                }
                item {
                    SectionHeader(title = stringResource(R.string.watch_section_sensors_home))
                }
            } else {
                item {
                    WatchAwayCard(
                        watchName = watchLabel,
                        battery = uiState.latestBattery,
                        lastPhoneSyncLabel = uiState.lastPhoneSyncUtc?.let {
                            formatRelativeSyncAge(uiState.nowEpochSeconds, it)
                        },
                        isBusy = isBleBusy,
                        onSyncNow = { bleGate(onSyncWatchNow) },
                        onFindWatch = { bleGate(onFindWatch) }
                    )
                }
                item {
                    SectionHeader(title = stringResource(R.string.watch_section_live))
                }
                item {
                    LiveMeasurementGrid(onSelectMetric = { metric -> bleGate { onStartLiveMeasurement(metric) } })
                }
                item {
                    SectionHeader(title = stringResource(R.string.watch_section_sensors_away))
                }
            }

            item {
                WatchSensorSettingsCard(
                    settings = uiState.sensorSettings,
                    onUpdateHr = onUpdateHrConfig,
                    onUpdateSimple = onUpdateSimpleConfig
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

    val activeMetric = uiState.activeLiveMetric
    if (activeMetric != null) {
        LiveMeasurementBottomSheet(
            metricType = activeMetric,
            liveState = uiState.liveMeasurementState,
            onStop = onStopLiveMeasurement,
            onDismiss = onStopLiveMeasurement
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
private fun WatchHomeCard(
    watchName: String,
    battery: BatteryReadingEntity?,
    currentWifiSsid: String?,
    lastSyncLabel: String?,
    isBusy: Boolean,
    onForceBleSync: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("watch_home_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WatchHeaderRow(watchName = watchName, battery = battery)
            MetricPill(
                label = stringResource(R.string.watch_status_home_active),
                accentColor = colors.metricHrv,
                modifier = Modifier.testTag("watch_home_pill")
            )
            Text(
                text = if (lastSyncLabel != null) {
                    stringResource(R.string.watch_last_synced_home_format, lastSyncLabel)
                } else {
                    stringResource(R.string.watch_last_synced_home_unknown)
                },
                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                color = colors.textSecondary
            )
            Text(
                text = if (currentWifiSsid != null) {
                    stringResource(R.string.watch_home_paused_with_ssid, currentWifiSsid)
                } else {
                    stringResource(R.string.watch_home_paused_generic)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted
            )
            OutlinedButton(
                onClick = onForceBleSync,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("watch_force_sync_btn"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(stringResource(R.string.watch_force_phone_ble_sync))
            }
        }
    }
}

@Composable
private fun WatchAwayCard(
    watchName: String,
    battery: BatteryReadingEntity?,
    lastPhoneSyncLabel: String?,
    isBusy: Boolean,
    onSyncNow: () -> Unit,
    onFindWatch: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("watch_away_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WatchHeaderRow(watchName = watchName, battery = battery)
            MetricPill(
                label = stringResource(R.string.watch_status_phone_ble),
                accentColor = colors.metricEnergy,
                modifier = Modifier.testTag("watch_away_pill")
            )
            Text(
                text = stringResource(
                    R.string.watch_last_phone_sync_format,
                    lastPhoneSyncLabel ?: stringResource(R.string.sync_time_never)
                ),
                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                color = colors.textSecondary
            )
            Button(
                onClick = onSyncNow,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("watch_sync_now_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = if (colors.isDark) colors.bgCanvas else Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.watch_syncing_cta))
                } else {
                    Icon(imageVector = Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.watch_sync_now_cta),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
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
private fun WatchHeaderRow(watchName: String, battery: BatteryReadingEntity?) {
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (battery?.isCharging == true) {
                    Icons.Rounded.BatteryChargingFull
                } else {
                    Icons.Rounded.BatteryStd
                },
                contentDescription = null,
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
        }
    }
}

@Composable
private fun LiveMeasurementGrid(onSelectMetric: (LiveMetricType) -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("watch_live_grid")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiveActionTile(
                    label = stringResource(R.string.watch_live_hr),
                    icon = Icons.Rounded.Favorite,
                    accent = colors.metricHr,
                    testTag = "live_btn_hr",
                    onClick = { onSelectMetric(LiveMetricType.HR) },
                    modifier = Modifier.weight(1f)
                )
                LiveActionTile(
                    label = stringResource(R.string.watch_live_spo2),
                    icon = Icons.Rounded.WaterDrop,
                    accent = colors.metricSpo2,
                    testTag = "live_btn_spo2",
                    onClick = { onSelectMetric(LiveMetricType.SPO2) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiveActionTile(
                    label = stringResource(R.string.watch_live_stress),
                    icon = Icons.Rounded.Vibration,
                    accent = colors.stressMedium,
                    testTag = "live_btn_stress",
                    onClick = { onSelectMetric(LiveMetricType.STRESS) },
                    modifier = Modifier.weight(1f)
                )
                LiveActionTile(
                    label = stringResource(R.string.watch_live_hrv),
                    icon = Icons.Rounded.ShowChart,
                    accent = colors.metricHrv,
                    testTag = "live_btn_hrv",
                    onClick = { onSelectMetric(LiveMetricType.HRV) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LiveActionTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(54.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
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
        WatchFeedback.SyncSkippedAtHome -> stringResource(R.string.watch_sync_skipped_home)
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
