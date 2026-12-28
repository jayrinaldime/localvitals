package com.watchcompanion.app.ui.watch

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.BleSyncStatus
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.data.local.entity.BatteryReadingEntity
import com.watchcompanion.app.data.local.entity.DeviceAlarmEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.domain.HelioConfigField
import com.watchcompanion.app.domain.HelioConfigHelpers
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import kotlin.math.roundToInt

/**
 * Grouped callbacks for the Watch hardware, Sensor Settings, and Battery Alerts section
 * embedded inside [com.watchcompanion.app.ui.settings.SettingsScreen].
 */
data class WatchSectionCallbacks(
    val onOpenPairingSheet: () -> Unit = {},
    val onDismissPairingSheet: () -> Unit = {},
    val onStartBleScan: () -> Unit = {},
    val onStopBleScan: () -> Unit = {},
    val onBlePermissionDeny: () -> Unit = {},
    val onPairWatch: (ScannedWatch) -> Unit = {},
    val onPairHelioWatch: (ScannedWatch, String) -> Unit = { w, _ -> onPairWatch(w) },
    val onClearHelioAuthError: () -> Unit = {},
    val onOpenUpdateAuthKeySheet: () -> Unit = {},
    val onDismissUpdateAuthKeySheet: () -> Unit = {},
    val onSaveHelioAuthKey: (String) -> Unit = {},
    val onUpdateHelioConfig: (HelioConfigField, Any) -> Unit = { _, _ -> },
    val onSetSyncIntervalMinutes: (Int) -> Unit = {},
    val onOpenAlarmsSheet: () -> Unit = {},
    val onDismissAlarmsSheet: () -> Unit = {},
    val onAddAlarm: (Int, Int, String) -> Unit = { _, _, _ -> },
    val onToggleAlarm: (DeviceAlarmEntity, Boolean) -> Unit = { _, _ -> },
    val onDeleteAlarm: (DeviceAlarmEntity) -> Unit = {},
    val onFindWatch: () -> Unit = {},
    val onUpdateHrConfig: (enabled: Boolean, intervalMin: Int) -> Unit = { _, _ -> },
    val onUpdateSimpleConfig: (configKey: String, enabled: Boolean) -> Unit = { _, _ -> },
    val onDismissFeedback: () -> Unit = {},
    val onToggleLowBatteryAlert: (Boolean) -> Unit = {},
    val onSetLowBatteryThresholdPct: (Int) -> Unit = {},
    val onOpenBatteryHistory: () -> Unit = {}
)

/**
 * Emits the Watch hardware, Sensor Settings, and Battery Alerts items inside a [LazyColumn].
 */
fun LazyListScope.watchSettingsSectionItems(
    uiState: WatchUiState,
    callbacks: WatchSectionCallbacks,
    bleGate: (() -> Unit) -> Unit
) {
    val isBleBusy = uiState.isActionBusy ||
        uiState.bleSyncStatus is BleSyncStatus.Connecting ||
        uiState.bleSyncStatus is BleSyncStatus.Syncing

    uiState.feedback?.let { feedback ->
        item {
            WatchFeedbackBanner(feedback = feedback, onDismiss = callbacks.onDismissFeedback)
        }
    }

    if (!uiState.isWatchPaired) {
        item {
            WatchEmptyStateCard(onScanClick = callbacks.onOpenPairingSheet)
        }
        item {
            WatchNoWatchHintCard()
        }
    } else {
        val device = uiState.pairedWatch!!
        val watchLabel = device.name ?: device.deviceMac
        val syncEpoch = uiState.lastPhoneSyncUtc ?: device.lastServerWatchSyncUtc

        if (uiState.isHelioStrap && !uiState.hasHelioAuthKey) {
            item {
                HelioMissingAuthKeyBanner(onSetKey = callbacks.onOpenUpdateAuthKeySheet)
            }
        }
        item {
            WatchPairedCard(
                watchName = watchLabel,
                battery = uiState.latestBattery,
                lastSyncLabel = syncEpoch?.let { formatRelativeSyncAge(uiState.nowEpochSeconds, it) },
                isBusy = isBleBusy,
                isHelioStrap = uiState.isHelioStrap,
                syncIntervalMinutes = device.syncIntervalMinutes ?: 30,
                onFindWatch = { bleGate(callbacks.onFindWatch) },
                onOpenBatteryHistory = callbacks.onOpenBatteryHistory,
                onOpenAlarms = callbacks.onOpenAlarmsSheet,
                onUpdateAuthKey = callbacks.onOpenUpdateAuthKeySheet,
                onSelectSyncInterval = callbacks.onSetSyncIntervalMinutes
            )
        }
        item {
            SectionHeader(title = stringResource(R.string.watch_section_sensors))
        }
        item {
            if (uiState.isHelioStrap) {
                HelioSensorSettingsCard(
                    fields = uiState.helioFields,
                    onUpdateField = callbacks.onUpdateHelioConfig
                )
            } else {
                WatchSensorSettingsCard(
                    settings = uiState.sensorSettings,
                    onUpdateHr = callbacks.onUpdateHrConfig,
                    onUpdateSimple = callbacks.onUpdateSimpleConfig
                )
            }
        }
        item {
            SectionHeader(title = stringResource(R.string.watch_section_battery_alerts))
        }
        item {
            WatchBatteryAlertsCard(
                enabled = uiState.lowBatteryAlertEnabled,
                thresholdPct = uiState.lowBatteryThresholdPct,
                onToggleAlert = callbacks.onToggleLowBatteryAlert,
                onSelectThreshold = callbacks.onSetLowBatteryThresholdPct
            )
        }
    }
}

@Composable
fun WatchPairingSheetHost(
    uiState: WatchUiState,
    callbacks: WatchSectionCallbacks,
    hasBlePermissionsOverride: Boolean? = null
) {
    if (uiState.showPairingSheet) {
        BlePairingSheet(
            isScanning = uiState.isScanning,
            scanResults = uiState.scanResults,
            scanError = uiState.scanError,
            permissionDenied = uiState.blePermissionDenied,
            onStartScan = callbacks.onStartBleScan,
            onStopScan = callbacks.onStopBleScan,
            onPermissionDeny = callbacks.onBlePermissionDeny,
            onPairWatch = callbacks.onPairWatch,
            onDismiss = callbacks.onDismissPairingSheet,
            hasBlePermissionsOverride = hasBlePermissionsOverride,
            isVerifyingHelioAuth = uiState.isVerifyingHelioAuth,
            helioAuthError = uiState.helioAuthError,
            onPairHelioWatch = callbacks.onPairHelioWatch,
            onClearHelioAuthError = callbacks.onClearHelioAuthError
        )
    }
    if (uiState.showAlarmsSheet) {
        WatchAlarmsSheet(
            alarms = uiState.alarms,
            onDismiss = callbacks.onDismissAlarmsSheet,
            onAddAlarm = callbacks.onAddAlarm,
            onToggleAlarm = callbacks.onToggleAlarm,
            onDeleteAlarm = callbacks.onDeleteAlarm
        )
    }
    if (uiState.showUpdateAuthKeySheet && uiState.pairedWatch != null) {
        HelioUpdateAuthKeySheet(
            watchName = uiState.pairedWatch.name ?: uiState.pairedWatch.deviceMac,
            isVerifying = uiState.isVerifyingHelioAuth,
            externalError = uiState.helioAuthError,
            onDismiss = callbacks.onDismissUpdateAuthKeySheet,
            onVerifyAndSave = callbacks.onSaveHelioAuthKey
        )
    }
}

@Composable
internal fun HelioMissingAuthKeyBanner(onSetKey: () -> Unit) {
    val colors = WatchTheme.colors
    WatchCard(
        modifier = Modifier.testTag("helio_missing_auth_key_banner"),
        containerColor = colors.bgElevated
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.Key,
                    contentDescription = null,
                    tint = colors.metricHr,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.helio_auth_key_missing_banner),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.metricHr
                )
            }
            Text(
                text = stringResource(R.string.helio_auth_key_missing_desc),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            Button(
                onClick = onSetKey,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(stringResource(R.string.helio_auth_key_set_btn))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HelioUpdateAuthKeySheet(
    watchName: String,
    isVerifying: Boolean,
    externalError: String?,
    onDismiss: () -> Unit,
    onVerifyAndSave: (String) -> Unit
) {
    val colors = WatchTheme.colors
    var keyText by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    val invalidMsg = stringResource(R.string.helio_auth_key_error)
    val errText = localError ?: externalError

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.bgElevated) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.helio_auth_key_update_btn),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            Text(
                text = stringResource(R.string.helio_auth_key_step_subtitle, watchName),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            OutlinedTextField(
                value = keyText,
                onValueChange = {
                    keyText = it
                    localError = null
                },
                enabled = !isVerifying,
                label = { Text(stringResource(R.string.helio_auth_key_label)) },
                placeholder = { Text(stringResource(R.string.helio_auth_key_hint)) },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null
                        )
                    }
                },
                isError = errText != null,
                supportingText = errText?.let { msg -> { Text(msg, color = colors.metricHr) } },
                modifier = Modifier.fillMaxWidth()
            )
            if (isVerifying) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.helio_auth_key_verifying),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            Button(
                onClick = {
                    if (HelioConfigHelpers.parseAuthKeyHex(keyText) == null) {
                        localError = invalidMsg
                    } else {
                        localError = null
                        onVerifyAndSave(keyText)
                    }
                },
                enabled = !isVerifying,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.helio_auth_key_save_btn))
            }
        }
    }
}

@Composable
internal fun WatchEmptyStateCard(onScanClick: () -> Unit) {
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
internal fun WatchNoWatchHintCard() {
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
internal fun WatchPairedCard(
    watchName: String,
    battery: BatteryReadingEntity?,
    lastSyncLabel: String?,
    isBusy: Boolean,
    onFindWatch: () -> Unit,
    onOpenBatteryHistory: () -> Unit,
    isHelioStrap: Boolean = false,
    syncIntervalMinutes: Int = 30,
    onOpenAlarms: () -> Unit = {},
    onUpdateAuthKey: () -> Unit = {},
    onSelectSyncInterval: (Int) -> Unit = {}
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onFindWatch,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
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
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.watch_find_watch_cta))
                }
                if (isHelioStrap) {
                    OutlinedButton(
                        onClick = onOpenAlarms,
                        enabled = !isBusy,
                        modifier = Modifier
                            .height(46.dp)
                            .testTag("helio_alarms_btn"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, colors.borderSubtle)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Alarm,
                            contentDescription = null,
                            tint = colors.metricEnergy,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.helio_alarms_manage_cta))
                    }
                }
            }
            if (isHelioStrap) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.helio_sync_interval_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HelioConfigHelpers.ALLOWED_SYNC_INTERVALS_MIN.forEach { mins ->
                            FilterChip(
                                selected = syncIntervalMinutes == mins,
                                onClick = { onSelectSyncInterval(mins) },
                                modifier = Modifier.testTag("helio_sync_interval_$mins"),
                                label = {
                                    Text(
                                        text = HelioConfigHelpers.formatSyncIntervalLabel(mins),
                                        style = MaterialTheme.typography.labelMedium.tabularNumerals()
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.metricEnergy.copy(alpha = 0.20f),
                                    selectedLabelColor = colors.metricEnergy
                                )
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onUpdateAuthKey,
                    modifier = Modifier.align(Alignment.End).testTag("helio_update_auth_key_btn")
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.helio_auth_key_update_btn))
                }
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
internal fun WatchFeedbackBanner(feedback: WatchFeedback, onDismiss: () -> Unit) {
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
        WatchFeedback.HelioAuthKeySaved -> stringResource(R.string.helio_auth_key_saved)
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
internal fun WatchBatteryAlertsCard(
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
internal fun formatRelativeSyncAge(nowEpochSeconds: Long, targetEpochSeconds: Long): String {
    val deltaSec = (nowEpochSeconds - targetEpochSeconds).coerceAtLeast(0L)
    val deltaMin = deltaSec / 60L
    return when {
        deltaMin < 1L -> stringResource(R.string.sync_time_just_now)
        deltaMin < 60L -> stringResource(R.string.sync_time_minutes_ago, deltaMin.toInt())
        deltaMin < 1440L -> stringResource(R.string.sync_time_hours_ago, (deltaMin / 60L).toInt())
        else -> stringResource(R.string.sync_time_days_ago, (deltaMin / 1440L).toInt())
    }
}
