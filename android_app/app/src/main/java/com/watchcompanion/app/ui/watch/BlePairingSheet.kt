package com.watchcompanion.app.ui.watch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.protocol.zepp.ZeppConstants
import com.watchcompanion.app.ble.transport.ScannedWatch
import com.watchcompanion.app.domain.HelioConfigHelpers
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

internal val BLE_PERMISSIONS = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN,
    Manifest.permission.BLUETOOTH_CONNECT
)

internal fun hasAllBlePermissions(context: Context): Boolean = BLE_PERMISSIONS.all { perm ->
    ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

/**
 * Returns a gate that runs a BLE action immediately when `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`
 * are granted, otherwise requests them first and runs the action only if granted.
 */
@Composable
internal fun rememberBlePermissionGate(
    onDeny: () -> Unit,
    hasPermissionsOverride: Boolean? = null
): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val currentOnDenied by rememberUpdatedState(onDeny)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val action = pending
        pending = null
        if (BLE_PERMISSIONS.all { grants[it] == true }) {
            action?.invoke()
        } else {
            currentOnDenied()
        }
    }
    return remember(context, hasPermissionsOverride, launcher) {
        { action ->
            if (hasPermissionsOverride ?: hasAllBlePermissions(context)) {
                action()
            } else {
                pending = action
                launcher.launch(BLE_PERMISSIONS)
            }
        }
    }
}

/**
 * Modal BLE scanning & pairing sheet. Requests `BLUETOOTH_SCAN` & `BLUETOOTH_CONNECT`
 * only when opened, never on app launch (`Story 5.4`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlePairingSheet(
    isScanning: Boolean,
    scanResults: List<ScannedWatch>,
    scanError: String?,
    permissionDenied: Boolean,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onPermissionDeny: () -> Unit,
    onPairWatch: (ScannedWatch) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hasBlePermissionsOverride: Boolean? = null,
    isVerifyingHelioAuth: Boolean = false,
    helioAuthError: String? = null,
    onPairHelioWatch: (ScannedWatch, String) -> Unit = { w, _ -> onPairWatch(w) },
    onClearHelioAuthError: () -> Unit = {}
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentOnStartScan by rememberUpdatedState(onStartScan)
    val currentOnStopScan by rememberUpdatedState(onStopScan)
    var hasPermissions by remember {
        mutableStateOf(hasBlePermissionsOverride ?: hasAllBlePermissions(context))
    }
    var pendingHelioWatch by remember { mutableStateOf<ScannedWatch?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = BLE_PERMISSIONS.all { grants[it] == true }
        hasPermissions = allGranted
        if (allGranted) {
            currentOnStartScan()
        } else {
            onPermissionDeny()
        }
    }

    LaunchedEffect(hasPermissions) {
        if (hasPermissions) {
            currentOnStartScan()
        } else if (hasBlePermissionsOverride == null) {
            permissionLauncher.launch(BLE_PERMISSIONS)
        }
    }

    DisposableEffect(Unit) {
        onDispose { currentOnStopScan() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier.testTag("ble_pairing_sheet"),
        sheetState = sheetState,
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BluetoothSearching,
                    contentDescription = null,
                    tint = colors.metricEnergy,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = stringResource(R.string.ble_pair_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }
            Text(
                text = stringResource(R.string.ble_pair_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )

            when {
                pendingHelioWatch != null -> HelioAuthKeyStep(
                    watch = pendingHelioWatch!!,
                    isVerifying = isVerifyingHelioAuth,
                    externalError = helioAuthError,
                    onBack = {
                        onClearHelioAuthError()
                        pendingHelioWatch = null
                    },
                    onVerifyAndPair = { hex ->
                        onPairHelioWatch(pendingHelioWatch!!, hex)
                    }
                )
                permissionDenied || !hasPermissions -> BlePermissionNotice(
                    onRequestPermission = {
                        if (hasBlePermissionsOverride == null) {
                            permissionLauncher.launch(BLE_PERMISSIONS)
                        } else {
                            onPermissionDeny()
                        }
                    }
                )
                scanError != null -> Text(
                    text = scanError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.metricHr
                )
                else -> BleScanResultsSection(
                    isScanning = isScanning,
                    scanResults = scanResults,
                    onPairWatch = { watch ->
                        if (watch.driverId == ZeppConstants.DRIVER_ID_ZEPP_HELIO_STRAP) {
                            onStopScan()
                            onClearHelioAuthError()
                            pendingHelioWatch = watch
                        } else {
                            onPairWatch(watch)
                        }
                    },
                    onRescan = onStartScan
                )
            }
        }
    }
}

@Composable
private fun BlePermissionNotice(onRequestPermission: () -> Unit) {
    val colors = WatchTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ble_permission_notice"),
        shape = RoundedCornerShape(18.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.ble_pair_permission_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            Text(
                text = stringResource(R.string.ble_pair_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
            Button(
                onClick = onRequestPermission,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(stringResource(R.string.ble_pair_grant_permission))
            }
        }
    }
}

@Composable
private fun BleScanResultsSection(
    isScanning: Boolean,
    scanResults: List<ScannedWatch>,
    onPairWatch: (ScannedWatch) -> Unit,
    onRescan: () -> Unit
) {
    val colors = WatchTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isScanning) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.metricEnergy
                )
                Text(
                    text = stringResource(R.string.ble_pair_scanning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
        }

        if (scanResults.isEmpty()) {
            Text(
                text = stringResource(R.string.ble_pair_empty_results),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(scanResults, key = { it.deviceMac }) { watch ->
                    ScannedWatchRow(watch = watch, onPair = { onPairWatch(watch) })
                }
            }
        }

        if (!isScanning) {
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onRescan,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.ble_pair_rescan))
            }
        }
    }
}

@Composable
private fun ScannedWatchRow(watch: ScannedWatch, onPair: () -> Unit) {
    val colors = WatchTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scanned_watch_${watch.deviceMac}"),
        shape = RoundedCornerShape(18.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, if (watch.isLikelyWatch) colors.borderFocus else colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Watch,
                contentDescription = null,
                tint = if (watch.isLikelyWatch) colors.metricEnergy else colors.textSecondary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = watch.name ?: watch.deviceMac,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                    val isHelio = watch.driverId == ZeppConstants.DRIVER_ID_ZEPP_HELIO_STRAP
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isHelio) {
                            colors.metricEnergy.copy(alpha = 0.16f)
                        } else {
                            colors.bgElevated
                        }
                    ) {
                        Text(
                            text = stringResource(
                                if (isHelio) R.string.helio_badge_label else R.string.hk13_badge_label
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isHelio) colors.metricEnergy else colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = "${watch.deviceMac} · ${stringResource(R.string.ble_pair_rssi_format, watch.rssi)}",
                    style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                    color = colors.textSecondary
                )
            }
            Button(
                onClick = onPair,
                modifier = Modifier.testTag("pair_watch_btn_${watch.deviceMac}"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(stringResource(R.string.ble_pair_button))
            }
        }
    }
}

@Composable
internal fun HelioAuthKeyStep(
    watch: ScannedWatch,
    isVerifying: Boolean,
    externalError: String?,
    onBack: () -> Unit,
    onVerifyAndPair: (String) -> Unit
) {
    val colors = WatchTheme.colors
    var authKeyHex by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    val invalidKeyMsg = stringResource(R.string.helio_auth_key_error)
    val errorText = localError ?: externalError

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("helio_auth_key_step"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = colors.metricEnergy,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.helio_auth_key_step_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
        }
        Text(
            text = stringResource(R.string.helio_auth_key_step_subtitle, watch.name ?: watch.deviceMac),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        OutlinedTextField(
            value = authKeyHex,
            onValueChange = {
                authKeyHex = it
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
                        contentDescription = stringResource(
                            if (showKey) R.string.helio_auth_key_hide_cd else R.string.helio_auth_key_show_cd
                        )
                    )
                }
            },
            isError = errorText != null,
            supportingText = errorText?.let { msg -> { Text(msg, color = colors.metricHr) } },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("helio_auth_key_input")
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                enabled = !isVerifying,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.helio_auth_key_back))
            }
            Button(
                onClick = {
                    if (HelioConfigHelpers.parseAuthKeyHex(authKeyHex) == null) {
                        localError = invalidKeyMsg
                    } else {
                        localError = null
                        onVerifyAndPair(authKeyHex)
                    }
                },
                enabled = !isVerifying,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("helio_verify_pair_btn"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(stringResource(R.string.helio_auth_key_verify_pair))
            }
        }
    }
}
