package com.watchcompanion.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.onboarding.ConnectionTestResultCard
import com.watchcompanion.app.ui.onboarding.RetentionChipRow
import com.watchcompanion.app.ui.onboarding.UnitSystemSelector
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectRetentionDays: (Int) -> Unit,
    onSwitchProfile: (UserProfileEntity) -> Unit,
    onUpdateProfileDetails: (String, String, String) -> Unit,
    onPickAvatar: (android.content.ContentResolver, android.net.Uri) -> Unit,
    onRemoveAvatar: () -> Unit,
    onTestServerConnection: (String, String, String) -> Unit,
    onClearServerTestResult: () -> Unit,
    onSaveServerConfig: (String, String, String, Boolean) -> Unit,
    onAddHomeWifiSsid: (String) -> Unit,
    onRemoveHomeWifiSsid: (String) -> Unit,
    onRefreshCurrentWifi: () -> Unit,
    onOpenLicensesClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showProfileSheet by remember { mutableStateOf(false) }
    var showServerSheet by remember { mutableStateOf(false) }
    var showWifiSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SectionHeader(title = stringResource(R.string.settings_section_profile)) }
        item {
            ProfileSummaryCard(
                profile = uiState.activeProfile,
                avatarFile = uiState.avatarFile,
                onClick = { showProfileSheet = true }
            )
        }
        item { SectionHeader(title = stringResource(R.string.settings_section_server)) }
        item {
            ServerSyncSectionCard(
                uiState = uiState,
                onEditServerClick = {
                    onClearServerTestResult()
                    showServerSheet = true
                }
            )
        }
        item { SectionHeader(title = stringResource(R.string.settings_section_wifi)) }
        item {
            HomeWifiSectionCard(
                homeWifiSsids = uiState.homeWifiSsids,
                handoffState = uiState.handoffState,
                onManageWifiClick = { showWifiSheet = true }
            )
        }
        item { SectionHeader(title = stringResource(R.string.settings_section_storage)) }
        item {
            OfflineStorageSectionCard(
                retentionDays = uiState.retentionDays,
                localDbSizeBytes = uiState.localDbSizeBytes,
                onSelectRetentionDays = onSelectRetentionDays
            )
        }
        item { SectionHeader(title = stringResource(R.string.settings_section_theme_about)) }
        item {
            ThemeAboutSectionCard(
                themeMode = uiState.themeMode,
                onSelectThemeMode = onSelectThemeMode,
                onOpenLicensesClick = onOpenLicensesClick
            )
        }
    }

    if (showProfileSheet) {
        ProfileEditorSheet(
            activeProfile = uiState.activeProfile,
            profiles = uiState.profiles,
            avatarFile = uiState.avatarFile,
            onDismiss = { showProfileSheet = false },
            onSwitchProfile = {
                onSwitchProfile(it)
                showProfileSheet = false
            },
            onSaveDetails = { name, units, tz ->
                onUpdateProfileDetails(name, units, tz)
                showProfileSheet = false
            },
            onPickAvatar = onPickAvatar,
            onRemoveAvatar = onRemoveAvatar
        )
    }

    if (showServerSheet) {
        ServerConfigSheet(
            initialLocalUrl = uiState.localServerUrl,
            initialRemoteUrl = uiState.remoteServerUrl,
            hasExistingToken = uiState.hasApiToken,
            isTesting = uiState.isTestingServer,
            testResult = uiState.serverTestResult,
            onTest = onTestServerConnection,
            onSave = { local, remote, token, clear ->
                onSaveServerConfig(local, remote, token, clear)
                showServerSheet = false
            },
            onDismiss = { showServerSheet = false }
        )
    }

    if (showWifiSheet) {
        ManageHomeWifiSheet(
            homeWifiSsids = uiState.homeWifiSsids,
            currentWifiSsid = uiState.currentWifiSsid,
            onAddSsid = onAddHomeWifiSsid,
            onRemoveSsid = onRemoveHomeWifiSsid,
            onRefreshCurrentWifi = onRefreshCurrentWifi,
            onDismiss = { showWifiSheet = false }
        )
    }
}

@Composable
private fun ServerSyncSectionCard(uiState: SettingsUiState, onEditServerClick: () -> Unit) {
    val colors = WatchTheme.colors
    val hasServer = uiState.localServerUrl.isNotBlank() || uiState.remoteServerUrl.isNotBlank()
    val connectionModeLabel = resolveConnectionModeLabel(hasServer, uiState.handoffState)
    val neverLabel = stringResource(R.string.sync_time_never)
    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ServerStatusRow(
                label = stringResource(R.string.settings_local_lan_label),
                value = uiState.localServerUrl.ifBlank { stringResource(R.string.settings_not_configured) },
                dotColor = if (uiState.handoffState is BleHandoffState.AtHome &&
                    uiState.localServerUrl.isNotBlank()
                ) {
                    colors.metricHrv
                } else {
                    colors.textMuted
                }
            )
            ServerStatusRow(
                label = stringResource(R.string.settings_remote_vpn_label),
                value = uiState.remoteServerUrl.ifBlank { stringResource(R.string.settings_not_configured) },
                dotColor = if (uiState.handoffState is BleHandoffState.AwayOnline) {
                    colors.metricEnergy
                } else {
                    colors.textMuted
                }
            )
            SettingsKeyValueRow(
                label = stringResource(R.string.settings_api_token_label),
                value = stringResource(
                    if (uiState.hasApiToken) R.string.settings_token_configured else R.string.settings_token_not_set
                )
            )
            SettingsKeyValueRow(
                label = stringResource(R.string.settings_connection_mode_label),
                value = connectionModeLabel
            )
            SettingsKeyValueRow(
                label = stringResource(R.string.settings_last_watch_sync_label),
                value = uiState.lastWatchSyncUtc?.let {
                    formatSettingsRelativeTime(uiState.nowEpochSeconds, it)
                } ?: neverLabel
            )
            SettingsKeyValueRow(
                label = stringResource(R.string.settings_last_server_sync_label),
                value = uiState.lastServerSyncUtc?.let {
                    formatSettingsRelativeTime(uiState.nowEpochSeconds, it)
                } ?: neverLabel
            )
            SettingsKeyValueRow(
                label = stringResource(R.string.settings_pending_label),
                value = if (uiState.pendingCount == 0) {
                    stringResource(R.string.sync_sheet_pending_zero)
                } else {
                    pluralStringResource(R.plurals.sync_sheet_pending_count, uiState.pendingCount, uiState.pendingCount)
                }
            )
            OutlinedButton(
                onClick = onEditServerClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_edit_server_btn"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_edit_server),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun resolveConnectionModeLabel(hasServer: Boolean, handoffState: BleHandoffState): String = stringResource(
    when {
        !hasServer -> R.string.sync_mode_local_only_default
        handoffState is BleHandoffState.AtHome -> R.string.sync_mode_home_lan
        handoffState is BleHandoffState.AwayOnline -> R.string.sync_mode_away_vpn
        else -> R.string.sync_mode_away_offline
    }
)

@Composable
private fun formatSettingsRelativeTime(nowEpochSeconds: Long, targetEpochSeconds: Long): String {
    val deltaSec = (nowEpochSeconds - targetEpochSeconds).coerceAtLeast(0L)
    val deltaMin = deltaSec / 60L
    return when {
        deltaMin < 1L -> stringResource(R.string.sync_time_just_now)
        deltaMin < 60L -> stringResource(R.string.sync_time_minutes_ago, deltaMin.toInt())
        deltaMin < 1440L -> stringResource(R.string.sync_time_hours_ago, (deltaMin / 60L).toInt())
        else -> stringResource(R.string.sync_time_days_ago, (deltaMin / 1440L).toInt())
    }
}

@Composable
private fun HomeWifiSectionCard(
    homeWifiSsids: Set<String>,
    handoffState: BleHandoffState,
    onManageWifiClick: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onManageWifiClick)
                    .testTag("settings_manage_wifi_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_home_ssids_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                    Text(
                        text = if (homeWifiSsids.isEmpty()) {
                            stringResource(R.string.settings_home_ssids_empty)
                        } else {
                            homeWifiSsids.sorted().joinToString(", ")
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.textPrimary
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.textMuted
                )
            }
            HorizontalDivider(color = colors.borderSubtle)
            SettingsKeyValueRow(
                label = stringResource(R.string.settings_handoff_status_label),
                value = stringResource(
                    when (handoffState) {
                        is BleHandoffState.AtHome -> R.string.settings_handoff_at_home
                        is BleHandoffState.AwayOnline -> R.string.settings_handoff_away_online
                        BleHandoffState.AwayOffline -> R.string.settings_handoff_away_offline
                        BleHandoffState.LocalOnly -> R.string.settings_handoff_local_only
                    }
                )
            )
        }
    }
}

@Composable
private fun OfflineStorageSectionCard(
    retentionDays: Int,
    localDbSizeBytes: Long,
    onSelectRetentionDays: (Int) -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.settings_keep_history_label),
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary
            )
            RetentionChipRow(
                selectedDays = retentionDays,
                onSelectDays = onSelectRetentionDays
            )
            Text(
                text = stringResource(
                    R.string.settings_local_db_size,
                    formatByteSize(localDbSizeBytes),
                    retentionDays
                ),
                style = MaterialTheme.typography.bodySmall.tabularNumerals(),
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun ThemeAboutSectionCard(
    themeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onOpenLicensesClick: () -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(R.string.settings_theme_label),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    val labelRes = when (mode) {
                        ThemeMode.SYSTEM -> R.string.theme_mode_system
                        ThemeMode.LIGHT -> R.string.theme_mode_light
                        ThemeMode.DARK -> R.string.theme_mode_dark
                    }
                    SegmentedButton(
                        selected = themeMode == mode,
                        onClick = { onSelectThemeMode(mode) },
                        modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}"),
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = ThemeMode.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.metricEnergy.copy(alpha = 0.2f),
                            activeContentColor = colors.metricEnergy,
                            inactiveContainerColor = colors.bgElevated,
                            inactiveContentColor = colors.textSecondary,
                            activeBorderColor = colors.metricEnergy,
                            inactiveBorderColor = colors.borderSubtle
                        ),
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }
            HorizontalDivider(color = colors.borderSubtle)
            Text(
                text = stringResource(
                    R.string.settings_version_format,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE
                ),
                style = MaterialTheme.typography.bodyMedium.tabularNumerals(),
                color = colors.textSecondary
            )
            HorizontalDivider(color = colors.borderSubtle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenLicensesClick)
                    .testTag("settings_open_licenses_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_open_source_licenses),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.textPrimary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.textMuted
                )
            }
        }
    }
}

@Composable
private fun ProfileSummaryCard(profile: UserProfileEntity?, avatarFile: File?, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_profile_card"),
        shape = RoundedCornerShape(20.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ProfileAvatarCircle(
                displayName = profile?.displayName.orEmpty(),
                avatarFile = avatarFile,
                sizeDp = 48
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = profile?.displayName ?: stringResource(R.string.settings_profile_none),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = if (profile?.avatarSyncState == AvatarSyncState.PENDING_UPLOAD) {
                        stringResource(R.string.settings_profile_avatar_pending)
                    } else {
                        stringResource(R.string.settings_profile_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textMuted
            )
        }
    }
}

@Composable
internal fun ProfileAvatarCircle(displayName: String, avatarFile: File?, sizeDp: Int, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(colors.bgElevated),
        contentAlignment = Alignment.Center
    ) {
        if (avatarFile != null && avatarFile.exists()) {
            AsyncImage(
                model = avatarFile,
                contentDescription = displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = displayName.trim().take(2).uppercase().ifEmpty { "?" },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.metricEnergy
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileEditorSheet(
    activeProfile: UserProfileEntity?,
    profiles: List<UserProfileEntity>,
    avatarFile: File?,
    onDismiss: () -> Unit,
    onSwitchProfile: (UserProfileEntity) -> Unit,
    onSaveDetails: (String, String, String) -> Unit,
    onPickAvatar: (android.content.ContentResolver, android.net.Uri) -> Unit,
    onRemoveAvatar: () -> Unit
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    var displayName by remember(activeProfile) { mutableStateOf(activeProfile?.displayName.orEmpty()) }
    var unitSystem by remember(activeProfile) { mutableStateOf(activeProfile?.unitSystem ?: "metric") }
    var timezone by remember(activeProfile) { mutableStateOf(activeProfile?.timezone ?: "UTC") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickAvatar(context.contentResolver, uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_profile_modal_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ProfileAvatarCircle(
                    displayName = displayName,
                    avatarFile = avatarFile,
                    sizeDp = 56
                )
                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_profile_pick_photo))
                }
                if (avatarFile != null) {
                    TextButton(onClick = onRemoveAvatar) {
                        Text(
                            text = stringResource(R.string.settings_profile_remove_photo),
                            color = colors.metricHr
                        )
                    }
                }
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.profile_display_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            UnitSystemSelector(selectedUnitSystem = unitSystem, onSelect = { unitSystem = it })
            OutlinedTextField(
                value = timezone,
                onValueChange = { timezone = it },
                label = { Text(stringResource(R.string.profile_timezone_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onSaveDetails(displayName, unitSystem, timezone) },
                enabled = displayName.isNotBlank() && activeProfile != null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }

            if (profiles.size > 1) {
                HorizontalDivider(color = colors.borderSubtle)
                Text(
                    text = stringResource(R.string.settings_profile_switch_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary
                )
                profiles.forEach { profile ->
                    Surface(
                        onClick = { onSwitchProfile(profile) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (profile.userId == activeProfile?.userId) {
                            colors.metricEnergy.copy(alpha = 0.16f)
                        } else {
                            colors.bgSurface
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = profile.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerConfigSheet(
    initialLocalUrl: String,
    initialRemoteUrl: String,
    hasExistingToken: Boolean,
    isTesting: Boolean,
    testResult: com.watchcompanion.app.data.remote.ConnectionTestResult?,
    onTest: (String, String, String) -> Unit,
    onSave: (String, String, String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    var localUrl by remember { mutableStateOf(initialLocalUrl) }
    var remoteUrl by remember { mutableStateOf(initialRemoteUrl) }
    var tokenInput by remember { mutableStateOf("") }
    var clearToken by remember { mutableStateOf(false) }
    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onTest(localUrl, remoteUrl, tokenInput)
    }

    fun requestLocalNetworkAndTest() {
        val needsLocalNetPerm = Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_LOCAL_NETWORK
            ) != PackageManager.PERMISSION_GRANTED
        if (needsLocalNetPerm) {
            localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            onTest(localUrl, remoteUrl, tokenInput)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_edit_server),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            OutlinedTextField(
                value = localUrl,
                onValueChange = { localUrl = it },
                label = { Text(stringResource(R.string.server_local_url_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = remoteUrl,
                onValueChange = { remoteUrl = it },
                label = { Text(stringResource(R.string.server_remote_url_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = tokenInput,
                onValueChange = {
                    tokenInput = it
                    if (it.isNotBlank()) clearToken = false
                },
                label = { Text(stringResource(R.string.server_api_token_label)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (hasExistingToken && !clearToken) {
                TextButton(onClick = {
                    clearToken = true
                    tokenInput = ""
                }) {
                    Text(
                        text = stringResource(R.string.settings_clear_token),
                        color = colors.metricHr
                    )
                }
            }
            OutlinedButton(
                onClick = ::requestLocalNetworkAndTest,
                enabled = !isTesting && (localUrl.isNotBlank() || remoteUrl.isNotBlank()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(
                        if (isTesting) R.string.server_testing_connection else R.string.server_test_connection
                    )
                )
            }
            testResult?.let { ConnectionTestResultCard(result = it) }
            Button(
                onClick = { onSave(localUrl, remoteUrl, tokenInput, clearToken) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManageHomeWifiSheet(
    homeWifiSsids: Set<String>,
    currentWifiSsid: String?,
    onAddSsid: (String) -> Unit,
    onRemoveSsid: (String) -> Unit,
    onRefreshCurrentWifi: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    var manualSsid by remember { mutableStateOf("") }
    var hasUserEditedSsid by remember { mutableStateOf(false) }
    var detectFeedbackResId by remember { mutableStateOf<Int?>(null) }

    AutoDetectWifiEffect(
        currentWifiSsid = currentWifiSsid,
        onRefreshCurrentWifi = onRefreshCurrentWifi,
        onFeedbackChange = { detectFeedbackResId = it }
    )

    val isCurrentAdded = currentWifiSsid != null &&
        homeWifiSsids.any { it.equals(currentWifiSsid, ignoreCase = true) }

    LaunchedEffect(currentWifiSsid, isCurrentAdded) {
        if (currentWifiSsid != null && !isCurrentAdded && manualSsid.isEmpty()) {
            if (!hasUserEditedSsid) {
                manualSsid = currentWifiSsid
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_wifi_manage_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            if (currentWifiSsid != null && isCurrentAdded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = colors.metricEnergy,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_wifi_current_added, currentWifiSsid),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = manualSsid,
                    onValueChange = {
                        manualSsid = it
                        hasUserEditedSsid = true
                    },
                    label = { Text(stringResource(R.string.settings_wifi_add_manual_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onAddSsid(manualSsid)
                        manualSsid = ""
                        hasUserEditedSsid = false
                    },
                    enabled = manualSsid.isNotBlank()
                ) {
                    Text(stringResource(R.string.settings_wifi_add_button))
                }
            }
            if (currentWifiSsid == null) {
                detectFeedbackResId?.let { feedbackRes ->
                    Text(
                        text = stringResource(feedbackRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            homeWifiSsids.sorted().forEach { ssid ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ssid,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary
                    )
                    IconButton(onClick = { onRemoveSsid(ssid) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.settings_wifi_remove_cd),
                            tint = colors.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerStatusRow(label: String, value: String, dotColor: Color) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsKeyValueRow(label: String, value: String) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).tabularNumerals(),
            color = colors.textPrimary
        )
    }
}

private fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

internal fun hasFineLocationPermission(context: Context): Boolean = ContextCompat.checkSelfPermission(
    context,
    Manifest.permission.ACCESS_FINE_LOCATION
) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun AutoDetectWifiEffect(
    currentWifiSsid: String?,
    onRefreshCurrentWifi: () -> Unit,
    onFeedbackChange: (Int?) -> Unit
) {
    val context = LocalContext.current
    var hasRequestedPermission by remember { mutableStateOf(false) }
    val latestRefreshWifi by rememberUpdatedState(onRefreshCurrentWifi)
    val latestFeedbackChange by rememberUpdatedState(onFeedbackChange)

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            latestRefreshWifi()
            latestFeedbackChange(unavailableWifiReasonResId(context))
        } else {
            latestFeedbackChange(R.string.settings_wifi_permission_denied)
        }
    }

    LaunchedEffect(Unit) {
        if (hasFineLocationPermission(context)) {
            latestRefreshWifi()
            if (currentWifiSsid == null) {
                latestFeedbackChange(unavailableWifiReasonResId(context))
            }
        } else if (!hasRequestedPermission && currentWifiSsid == null) {
            hasRequestedPermission = true
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    LaunchedEffect(currentWifiSsid) {
        if (currentWifiSsid != null) {
            latestFeedbackChange(null)
        }
    }
}

internal fun unavailableWifiReasonResId(context: Context): Int? {
    val locationManager = context.getSystemService(LocationManager::class.java)
    if (locationManager?.isLocationEnabled != true) {
        return R.string.settings_wifi_location_disabled
    }
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = connectivityManager?.getNetworkCapabilities(connectivityManager.activeNetwork)
    val hasWifiOrVpn = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
        capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    return if (!hasWifiOrVpn) R.string.settings_wifi_not_connected else null
}
